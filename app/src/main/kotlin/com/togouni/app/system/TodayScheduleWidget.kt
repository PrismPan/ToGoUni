package com.togouni.app.system

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.togouni.app.MainActivity
import com.togouni.app.ToGoUniApplication
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CourseSession
import com.togouni.core.model.stripCampusName
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val WIDGET_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

internal enum class TodayWidgetCourseStatus {
  ONGOING,
  NEXT,
  UPCOMING,
}

internal data class TodayWidgetCourseEntry(
  val key: String,
  val startPeriod: Int,
  val startTime: String,
  val endTime: String,
  val courseName: String,
  val location: String,
  val status: TodayWidgetCourseStatus,
)

internal data class TodayWidgetSnapshot(
  val week: Int,
  val weekdayLabel: String,
  val dateLabel: String,
  val totalTodayCount: Int,
  val entries: List<TodayWidgetCourseEntry>,
  val loadError: Boolean = false,
)

internal fun resolveTodayWidgetSnapshot(
  allCourses: List<CourseSession>,
  bells: Map<Int, BellSlot>,
  week: Int,
  now: LocalDateTime,
): TodayWidgetSnapshot {
  val today = now.toLocalDate()
  val nowTime = now.toLocalTime()
  val todayDow = today.dayOfWeek.value
  val todayCourses = allCourses
    .filter { it.isActiveInWeek(week) && it.dayOfWeek == todayDow }
    .sortedBy { it.startPeriod }

  val remaining = todayCourses.filter { c ->
    val endText = bells[c.endPeriod]?.endTime ?: return@filter true
    val endTime = runCatching { LocalTime.parse(endText) }.getOrNull() ?: return@filter true
    !nowTime.isAfter(endTime)
  }

  var assignedHighlight = false
  val entries = remaining.map { c ->
    val startText = bells[c.startPeriod]?.startTime ?: "第${c.startPeriod}节"
    val endText = bells[c.endPeriod]?.endTime.orEmpty()
    val startTime = runCatching { LocalTime.parse(startText) }.getOrNull()
    val endTime = runCatching { LocalTime.parse(endText) }.getOrNull()
    val isOngoing = startTime != null && endTime != null &&
      !nowTime.isBefore(startTime) && !nowTime.isAfter(endTime)
    val status = when {
      isOngoing -> {
        assignedHighlight = true
        TodayWidgetCourseStatus.ONGOING
      }
      !assignedHighlight -> {
        assignedHighlight = true
        TodayWidgetCourseStatus.NEXT
      }
      else -> TodayWidgetCourseStatus.UPCOMING
    }
    TodayWidgetCourseEntry(
      key = "${c.startPeriod}-${c.endPeriod}-${c.courseName}",
      startPeriod = c.startPeriod,
      startTime = startText,
      endTime = endText,
      courseName = c.courseName,
      location = stripCampusName(c.locationDisplay),
      status = status,
    )
  }

  return TodayWidgetSnapshot(
    week = week,
    weekdayLabel = widgetWeekdayLabel(todayDow),
    dateLabel = "${today.monthValue}月${today.dayOfMonth}日",
    totalTodayCount = todayCourses.size,
    entries = entries,
  )
}

internal fun computeTodayWidgetFingerprint(
  todayIso: String,
  snapshot: TodayWidgetSnapshot,
): String = buildString {
  append(todayIso)
    .append('|')
    .append(snapshot.week)
    .append('|')
    .append(snapshot.totalTodayCount)
  snapshot.entries.forEach { e ->
    append('|')
      .append(e.startPeriod)
      .append(':')
      .append(e.startTime)
      .append(':')
      .append(e.endTime)
      .append(':')
      .append(e.status.ordinal)
      .append(':')
      .append(e.courseName)
      .append(':')
      .append(e.location)
  }
}

private fun widgetWeekdayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
  1 -> "周一"
  2 -> "周二"
  3 -> "周三"
  4 -> "周四"
  5 -> "周五"
  6 -> "周六"
  else -> "周日"
}

class TodayScheduleWidget : GlanceAppWidget() {
  override val sizeMode: SizeMode = SizeMode.Exact

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val snapshot = runSuspendCatching { loadSnapshot(context) }.getOrElse {
      clearSavedFingerprint(context)
      val today = LocalDate.now(WIDGET_CHINA_ZONE)
      TodayWidgetSnapshot(
        week = 1,
        weekdayLabel = widgetWeekdayLabel(today.dayOfWeek.value),
        dateLabel = "${today.monthValue}月${today.dayOfMonth}日",
        totalTodayCount = 0,
        entries = emptyList(),
        loadError = true,
      )
    }

    provideContent {
      GlanceTheme {
        TodayWidgetContent(snapshot = snapshot)
      }
    }
  }

  companion object {
    private const val PREFS_NAME = "tgu_widget_sync"
    private const val KEY_LAST_FINGERPRINT = "last_payload_fp"

    private suspend fun loadSnapshot(context: Context): TodayWidgetSnapshot {
      val app = context.applicationContext as? ToGoUniApplication
        ?: return TodayWidgetSnapshot(
          week = 1,
          weekdayLabel = "",
          dateLabel = "",
          totalTodayCount = 0,
          entries = emptyList(),
          loadError = true,
        )
      val container = app.container
      val prefs = container.preferencesStore.getCurrent()
      val now = LocalDateTime.now(WIDGET_CHINA_ZONE)
      val week = prefs.computeCurrentWeek(now.toLocalDate())
      val bells = container.repository.getBellSlotsOnce().associateBy { it.period }
      val allCourses = container.repository.getEffectiveCoursesOnce()
      return resolveTodayWidgetSnapshot(
        allCourses = allCourses,
        bells = bells,
        week = week,
        now = now,
      )
    }

    private fun clearSavedFingerprint(context: Context) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_LAST_FINGERPRINT)
        .apply()
    }

    /**
     * Updates placed desktop Glance widgets ONLY when rendered content actually changed,
     * preventing Android Launcher RemoteViews reload flashes on every app resume/sync.
     */
    suspend fun updateIfChanged(context: Context) {
      val appContext = context.applicationContext
      val ids = runSuspendCatching {
        GlanceAppWidgetManager(appContext).getGlanceIds(TodayScheduleWidget::class.java)
      }.getOrDefault(emptyList())
      if (ids.isEmpty()) return

      val todayIso = LocalDate.now(WIDGET_CHINA_ZONE).toString()
      val snapshot = runSuspendCatching { loadSnapshot(appContext) }.getOrNull() ?: return
      if (snapshot.loadError) return
      val fp = computeTodayWidgetFingerprint(todayIso, snapshot)
      val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      if (prefs.getString(KEY_LAST_FINGERPRINT, null) == fp) return

      runSuspendCatching { TodayScheduleWidget().updateAll(appContext) }.onSuccess {
        prefs.edit().putString(KEY_LAST_FINGERPRINT, fp).apply()
      }
    }
  }
}

@Composable
private fun TodayWidgetContent(
  snapshot: TodayWidgetSnapshot,
) {
  val widgetSize = LocalSize.current
  val compactHeight = widgetSize.height <= 140.dp
  val maxVisibleCourses = when {
    widgetSize.height <= 130.dp -> 2
    widgetSize.height <= 210.dp -> 3
    else -> 5
  }
  val visibleEntries = snapshot.entries.take(maxVisibleCourses)
  val hiddenCount = (snapshot.entries.size - visibleEntries.size).coerceAtLeast(0)

  val headerPillText = when {
    snapshot.loadError -> "待刷新"
    hiddenCount > 0 -> "余 ${snapshot.entries.size} 节"
    snapshot.entries.isNotEmpty() -> "余 ${snapshot.entries.size} 节"
    snapshot.totalTodayCount > 0 -> "已结束"
    else -> "无课"
  }
  val hasOngoing = snapshot.entries.any { it.status == TodayWidgetCourseStatus.ONGOING }

  Column(
    modifier = GlanceModifier
      .fillMaxSize()
      .cornerRadius(24.dp)
      .background(GlanceTheme.colors.widgetBackground)
      .clickable(actionStartActivity<MainActivity>())
      .padding(horizontal = 14.dp, vertical = 12.dp),
  ) {
    // Crisp Mochi-aligned header row: weekday/week on left, restrained status pill on right
    Row(
      modifier = GlanceModifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (snapshot.loadError) {
          "ToGoUni 课表"
        } else {
          "${snapshot.weekdayLabel} · 第 ${snapshot.week} 周"
        },
        style = TextStyle(
          fontWeight = FontWeight.Bold,
          fontSize = 13.sp,
          color = GlanceTheme.colors.onSurface,
        ),
        maxLines = 1,
      )
      Spacer(modifier = GlanceModifier.defaultWeight())
      Box(
        modifier = GlanceModifier
          .cornerRadius(99.dp)
          .background(
            if (hasOngoing) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.secondaryContainer,
          )
          .padding(horizontal = 8.dp, vertical = 2.dp),
      ) {
        Text(
          text = headerPillText,
          style = TextStyle(
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            color = if (hasOngoing) {
              GlanceTheme.colors.onPrimaryContainer
            } else {
              GlanceTheme.colors.onSecondaryContainer
            },
          ),
          maxLines = 1,
        )
      }
    }

    Spacer(modifier = GlanceModifier.height(if (compactHeight) 6.dp else 10.dp))

    when {
      snapshot.loadError -> {
        WidgetEmptyBlock(
          title = "点击打开应用刷新课表",
          subtitle = "同步后自动展示今日课程安排",
        )
      }
      visibleEntries.isEmpty() && snapshot.totalTodayCount > 0 -> {
        WidgetEmptyBlock(
          title = "今日课程已全部结束",
          subtitle = "${snapshot.dateLabel} 共完成 ${snapshot.totalTodayCount} 节课",
        )
      }
      visibleEntries.isEmpty() -> {
        WidgetEmptyBlock(
          title = "今日暂无课程",
          subtitle = "${snapshot.dateLabel} · 可自由安排时间",
        )
      }
      else -> {
        visibleEntries.forEachIndexed { index, entry ->
          if (index > 0) {
            Spacer(modifier = GlanceModifier.height(if (compactHeight) 4.dp else 6.dp))
          }
          TodayWidgetCourseRow(
            entry = entry,
            compact = compactHeight,
          )
        }
        if (hiddenCount > 0) {
          Spacer(modifier = GlanceModifier.height(4.dp))
          Text(
            text = "还有 $hiddenCount 节后续课程",
            style = TextStyle(
              fontSize = 11.sp,
              color = GlanceTheme.colors.onSurfaceVariant,
            ),
            maxLines = 1,
          )
        }
      }
    }
  }
}

@Composable
private fun TodayWidgetCourseRow(
  entry: TodayWidgetCourseEntry,
  compact: Boolean,
) {
  val isHighlighted = entry.status == TodayWidgetCourseStatus.ONGOING ||
    entry.status == TodayWidgetCourseStatus.NEXT
  val isOngoing = entry.status == TodayWidgetCourseStatus.ONGOING

  val rowModifier = if (isHighlighted) {
    GlanceModifier
      .fillMaxWidth()
      .cornerRadius(14.dp)
      .background(GlanceTheme.colors.primaryContainer)
      .padding(horizontal = 10.dp, vertical = if (compact) 5.dp else 7.dp)
  } else {
    GlanceModifier
      .fillMaxWidth()
      .padding(horizontal = 10.dp, vertical = if (compact) 3.dp else 5.dp)
  }

  val primaryTextColor = if (isHighlighted) {
    GlanceTheme.colors.onPrimaryContainer
  } else {
    GlanceTheme.colors.onSurface
  }
  val secondaryTextColor = if (isHighlighted) {
    GlanceTheme.colors.onPrimaryContainer
  } else {
    GlanceTheme.colors.onSurfaceVariant
  }
  val timeColor = if (isHighlighted) {
    GlanceTheme.colors.onPrimaryContainer
  } else {
    GlanceTheme.colors.primary
  }

  Row(
    modifier = rowModifier,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // Fixed-width left timeline column for clean vertical alignment across rows
    Column(modifier = GlanceModifier.width(46.dp)) {
      Text(
        text = entry.startTime,
        style = TextStyle(
          fontWeight = FontWeight.Bold,
          fontSize = 12.sp,
          color = timeColor,
        ),
        maxLines = 1,
      )
      if (!compact && (isOngoing || entry.endTime.isNotBlank())) {
        Text(
          text = if (isOngoing) "进行中" else entry.endTime,
          style = TextStyle(
            fontSize = 10.sp,
            color = secondaryTextColor,
          ),
          maxLines = 1,
        )
      }
    }

    Spacer(modifier = GlanceModifier.width(8.dp))

    Column(modifier = GlanceModifier.defaultWeight()) {
      Text(
        text = entry.courseName,
        style = TextStyle(
          fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
          fontSize = 13.sp,
          color = primaryTextColor,
        ),
        maxLines = 1,
      )
      if (entry.location.isNotBlank() && !compact) {
        Text(
          text = entry.location,
          style = TextStyle(
            fontSize = 11.sp,
            color = secondaryTextColor,
          ),
          maxLines = 1,
        )
      }
    }

    if (compact && entry.location.isNotBlank()) {
      Spacer(modifier = GlanceModifier.width(6.dp))
      Text(
        text = entry.location,
        style = TextStyle(
          fontSize = 11.sp,
          color = secondaryTextColor,
        ),
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun WidgetEmptyBlock(
  title: String,
  subtitle: String,
) {
  Column(
    modifier = GlanceModifier
      .fillMaxWidth()
      .padding(vertical = 8.dp),
  ) {
    Text(
      text = title,
      style = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        color = GlanceTheme.colors.onSurface,
      ),
      maxLines = 1,
    )
    Spacer(modifier = GlanceModifier.height(2.dp))
    Text(
      text = subtitle,
      style = TextStyle(
        fontSize = 11.sp,
        color = GlanceTheme.colors.onSurfaceVariant,
      ),
      maxLines = 1,
    )
  }
}

class TodayScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = TodayScheduleWidget()
}
