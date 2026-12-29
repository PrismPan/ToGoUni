package com.togouni.app.hub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiFilterTabBar
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.TguTabReselectHandler
import com.togouni.core.designsystem.components.resolveTguToneAccentColor
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiAnimatedText
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiBounce
import com.togouni.core.designsystem.motion.tguMochiPressDeform
import com.togouni.core.model.BellSlot
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.CourseSession
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.TodayDailyQuoteCatalog
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayQuickActionDefaults
import com.togouni.core.model.TodayQuickActionGroup
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetDefaults
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.stripCampusName
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiLabeledIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val TODAY_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val TODAY_HOUR_MIN_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private const val TWENTY_FOUR_HOURS_MS: Long = 24L * 60L * 60L * 1000L
private const val FORTY_EIGHT_HOURS_MS: Long = 48L * 60L * 60L * 1000L
private const val UJING_RECENT_EXPIRE_GRACE_MS: Long = 15L * 60L * 1000L

/**
 * Shared minute-aligned countdown label used by Today hero readout, NextClass peek sheet,
 * and unit tests so remaining time stays 100% consistent with the status-bar clock.
 */
internal fun formatCourseCountdown(
  now: LocalDateTime,
  startDateTime: LocalDateTime,
): String {
  val mins = Duration.between(
    now.truncatedTo(ChronoUnit.MINUTES),
    startDateTime.truncatedTo(ChronoUnit.MINUTES),
  ).toMinutes()
  return when {
    mins <= 0L -> "即将上课"
    mins < 60L -> "$mins 分钟后"
    mins % 60L == 0L -> "${mins / 60L} 小时后"
    else -> "${mins / 60L}h${mins % 60L}m 后"
  }
}

internal fun formatDeadlineUrgency(
  now: LocalDateTime,
  deadlineEpochMs: Long,
): String {
  val nowMs = now.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()
  val diffMin = ((deadlineEpochMs - nowMs) / 60_000L).coerceAtLeast(0L)
  val deadlineZoned = Instant.ofEpochMilli(deadlineEpochMs).atZone(TODAY_CHINA_ZONE)
  return when {
    diffMin < 60L -> "剩 ${diffMin.coerceAtLeast(1L)} 分钟"
    diffMin < 6L * 60L -> "剩 ${diffMin / 60L}h${diffMin % 60L}m"
    deadlineZoned.toLocalDate() == now.toLocalDate() -> "今日 ${deadlineZoned.format(TODAY_HOUR_MIN_FMT)}"
    else -> "明日 ${deadlineZoned.format(TODAY_HOUR_MIN_FMT)}"
  }
}

internal fun formatExamCountdown(
  now: LocalDateTime,
  examStartEpochMs: Long,
): String {
  val examZoned = Instant.ofEpochMilli(examStartEpochMs).atZone(TODAY_CHINA_ZONE)
  val examDate = examZoned.toLocalDate()
  val today = now.toLocalDate()
  val timeStr = examZoned.format(TODAY_HOUR_MIN_FMT)
  return when {
    examDate == today -> "今日 $timeStr"
    examDate == today.plusDays(1) -> "明日 $timeStr"
    else -> "${examDate.monthValue}月${examDate.dayOfMonth}日 $timeStr"
  }
}

internal data class TodayOngoingClassInfo(
  val session: CourseSession,
  val progress: Float,
  val startTimeText: String,
  val endTimeText: String,
  val remainingMinutes: Long,
)

internal fun resolveOngoingClassInfo(
  todaySessions: List<CourseSession>,
  bellByPeriod: Map<Int, BellSlot>,
  liveNow: LocalDateTime,
): TodayOngoingClassInfo? {
  val nowTime = liveNow.toLocalTime()
  return todaySessions.firstNotNullOfOrNull { session ->
    val startText = bellByPeriod[session.startPeriod]?.startTime ?: return@firstNotNullOfOrNull null
    val endText = bellByPeriod[session.endPeriod]?.endTime ?: return@firstNotNullOfOrNull null
    val startTime = runCatching { LocalTime.parse(startText) }.getOrNull() ?: return@firstNotNullOfOrNull null
    val endTime = runCatching { LocalTime.parse(endText) }.getOrNull() ?: return@firstNotNullOfOrNull null
    if (!nowTime.isBefore(startTime) && !nowTime.isAfter(endTime)) {
      val totalMin = Duration.between(startTime, endTime).toMinutes().coerceAtLeast(1L)
      val elapsedMin = Duration.between(startTime, nowTime).toMinutes().coerceIn(0L, totalMin)
      val remainMin = (totalMin - elapsedMin).coerceAtLeast(0L)
      TodayOngoingClassInfo(
        session = session,
        progress = elapsedMin.toFloat() / totalMin.toFloat(),
        startTimeText = startText,
        endTimeText = endText,
        remainingMinutes = remainMin,
      )
    } else {
      null
    }
  }
}

internal fun computeUjingSessionProgress(
  session: UjingActiveSession,
  nowEpochMs: Long,
): Float? {
  val totalMs = session.expectedEndEpochMs - session.startedAtEpochMs
  if (totalMs <= 0L) return null
  val elapsedMs = (nowEpochMs - session.startedAtEpochMs).coerceIn(0L, totalMs)
  return (elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
}

internal fun isUjingSessionActiveForToday(
  session: UjingActiveSession?,
  nowEpochMs: Long,
): Boolean {
  if (session == null) return false
  return (nowEpochMs - session.expectedEndEpochMs) <= UJING_RECENT_EXPIRE_GRACE_MS
}

internal enum class TodayHeroTarget {
  PEEK_NEXT_CLASS,
  PEEK_LAUNDRY,
  PEEK_CHAOXING,
  PEEK_PARCEL,
  OPEN_JWXS,
  OPEN_TIMETABLE,
}

internal data class TodayHeroModel(
  val eyebrow: String,
  val eyebrowTone: TguMochiTone,
  val headline: String,
  val subtitle: String,
  val meta: String,
  val progress: Float? = null,
  val target: TodayHeroTarget,
)

internal sealed interface TodayActionableItem {
  val key: String
  val title: String
  val subtitle: String?
  val iconName: String
  val tone: TguMochiTone
  val target: TodayHeroTarget

  data class StatusRow(
    override val key: String,
    override val title: String,
    override val subtitle: String?,
    override val iconName: String,
    override val tone: TguMochiTone,
    override val target: TodayHeroTarget,
    val statusText: String? = null,
    val valueText: String? = null,
  ) : TodayActionableItem

  data class ParcelCopyRow(
    override val key: String,
    override val title: String,
    override val subtitle: String?,
    override val iconName: String,
    override val tone: TguMochiTone,
    override val target: TodayHeroTarget,
    val pickupCode: String,
    val badgeText: String?,
  ) : TodayActionableItem
}

internal fun resolveTodayHeroModel(
  state: TguHubUiState,
  liveNow: LocalDateTime,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  ongoingClass: TodayOngoingClassInfo?,
  remainingTodayCount: Int,
  enabledWidgets: Set<TodayWidgetType>,
): TodayHeroModel {
  val today = liveNow.toLocalDate()
  val nowEpochMs = liveNow.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()
  val weekday = weekdayLabel(today.dayOfWeek.value)
  val dateLabel = "第 ${state.currentWeek} 周 · $weekday · ${today.monthValue}月${today.dayOfMonth}日"

  val activeUjing = state.activeUjingSession.takeIf {
    TodayWidgetType.LAUNDRY in enabledWidgets && isUjingSessionActiveForToday(it, nowEpochMs)
  }
  val isUpcomingToday = upcoming?.startDateTime?.toLocalDate() == today
  val pendingTodos = state.chaoxingTodos
    .filter { it.isPending }
    .sortedBy { it.deadlineEpochMs ?: Long.MAX_VALUE }
  val urgentTodo = if (TodayWidgetType.CHAOXING_TODO in enabledWidgets) {
    pendingTodos.firstOrNull { todo ->
      val dl = todo.deadlineEpochMs
      dl != null && dl in nowEpochMs..(nowEpochMs + TWENTY_FOUR_HOURS_MS)
    }
  } else {
    null
  }
  val urgentExam = state.savedJwxsExams
    .filter { exam ->
      val start = exam.startEpochMs
      start != null && start in nowEpochMs..(nowEpochMs + FORTY_EIGHT_HOURS_MS)
    }
    .minByOrNull { it.startEpochMs ?: Long.MAX_VALUE }
  val pendingParcels = if (TodayWidgetType.PARCEL_PICKUP in enabledWidgets) {
    state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
  } else {
    emptyList()
  }

  return when {
    ongoingClass != null -> {
      val room = stripCampusName(ongoingClass.session.locationDisplay).ifBlank { "地点待定" }
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.PRIMARY,
        headline = if (ongoingClass.remainingMinutes > 0L) {
          "上课中 · 剩 ${ongoingClass.remainingMinutes} 分"
        } else {
          "即将下课"
        },
        subtitle = "${ongoingClass.session.courseName} · $room",
        meta = "${ongoingClass.startTimeText}-${ongoingClass.endTimeText} · 今日剩余 $remainingTodayCount 节",
        progress = ongoingClass.progress,
        target = TodayHeroTarget.PEEK_NEXT_CLASS,
      )
    }
    activeUjing != null -> {
      val remainMin = activeUjing.remainingMinutesAt(nowEpochMs)
      val deviceTitle = listOf(
        activeUjing.deviceLabel.ifBlank { "U 净设备" },
        activeUjing.modeName,
      ).filter { it.isNotBlank() }.joinToString(" · ")
      val nextClassHint = if (upcoming != null && isUpcomingToday) {
        "下节课 ${upcoming.startTimeText} ${upcoming.session.courseName}"
      } else {
        "点击查看设备倒计时与常用洗衣房"
      }
      TodayHeroModel(
        eyebrow = "第 ${state.currentWeek} 周 · $weekday · U 净运行中",
        eyebrowTone = if (remainMin > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING,
        headline = if (remainMin > 0) "洗衣剩 $remainMin 分" else "洗衣已到时",
        subtitle = deviceTitle,
        meta = nextClassHint,
        progress = computeUjingSessionProgress(activeUjing, nowEpochMs),
        target = TodayHeroTarget.PEEK_LAUNDRY,
      )
    }
    upcoming != null && isUpcomingToday -> {
      val room = stripCampusName(upcoming.session.locationDisplay).ifBlank { "地点待定" }
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = formatCourseCountdown(liveNow, upcoming.startDateTime),
        subtitle = "${upcoming.session.courseName} · $room",
        meta = "${upcoming.startTimeText} 开始 · 今日剩余 $remainingTodayCount 节",
        target = TodayHeroTarget.PEEK_NEXT_CLASS,
      )
    }
    urgentTodo != null -> {
      val dl = urgentTodo.deadlineEpochMs!!
      val meta = listOf(
        urgentTodo.courseName,
        "24h 内截止 · 共 ${pendingTodos.size} 项待交",
      ).filter { it.isNotBlank() }.joinToString(" · ")
      TodayHeroModel(
        eyebrow = "第 ${state.currentWeek} 周 · $weekday · 临近截止",
        eyebrowTone = TguMochiTone.WARNING,
        headline = formatDeadlineUrgency(liveNow, dl),
        subtitle = urgentTodo.title,
        meta = meta,
        target = TodayHeroTarget.PEEK_CHAOXING,
      )
    }
    urgentExam != null -> {
      val place = stripCampusName(urgentExam.place).ifBlank { "考场待定" }
      TodayHeroModel(
        eyebrow = "第 ${state.currentWeek} 周 · $weekday · 近期考试",
        eyebrowTone = TguMochiTone.WARNING,
        headline = formatExamCountdown(liveNow, urgentExam.startEpochMs!!),
        subtitle = "${urgentExam.courseName} · $place",
        meta = urgentExam.timeText.ifBlank { "进入教务系统查看考务详情" },
        target = TodayHeroTarget.OPEN_JWXS,
      )
    }
    upcoming != null -> {
      val room = stripCampusName(upcoming.session.locationDisplay).ifBlank { "地点待定" }
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = "${weekdayLabel(upcoming.session.dayOfWeek)} ${upcoming.startTimeText}",
        subtitle = "${upcoming.session.courseName} · $room",
        meta = "今日课程已结束 · 下一节将在${weekdayLabel(upcoming.session.dayOfWeek)}开始",
        target = TodayHeroTarget.PEEK_NEXT_CLASS,
      )
    }
    pendingParcels.isNotEmpty() -> {
      val first = pendingParcels.first()
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.WARNING,
        headline = "${pendingParcels.size} 件待取快递",
        subtitle = "${first.stationName} · ${first.pickupCode}",
        meta = "点击速览取件码，支持一键复制",
        target = TodayHeroTarget.PEEK_PARCEL,
      )
    }
    pendingTodos.isNotEmpty() && TodayWidgetType.CHAOXING_TODO in enabledWidgets -> {
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = "${pendingTodos.size} 项待交任务",
        subtitle = pendingTodos.first().title,
        meta = "近期无待上课程 · 点击查看学习通截止任务",
        target = TodayHeroTarget.PEEK_CHAOXING,
      )
    }
    state.courses.isEmpty() -> {
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = "待同步课表",
        subtitle = "前往教务系统同步本学期课表",
        meta = "支持自动导入作息时间与考试安排",
        target = TodayHeroTarget.OPEN_JWXS,
      )
    }
    else -> {
      TodayHeroModel(
        eyebrow = dateLabel,
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = "今日无课",
        subtitle = "当前暂无临近课程与截止任务",
        meta = "可自由安排自习或查看校园生活服务",
        target = TodayHeroTarget.OPEN_TIMETABLE,
      )
    }
  }
}

internal fun resolveTodayActionableItems(
  state: TguHubUiState,
  liveNow: LocalDateTime,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  ongoingClass: TodayOngoingClassInfo?,
  remainingTodaySessions: List<CourseSession>,
  enabledWidgets: Set<TodayWidgetType>,
  heroTarget: TodayHeroTarget,
): List<TodayActionableItem> {
  val items = mutableListOf<TodayActionableItem>()
  val today = liveNow.toLocalDate()
  val nowEpochMs = liveNow.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli()

  // 1. Running Ujing session (only if not already shown as Hero)
  val activeUjing = state.activeUjingSession
  if (
    TodayWidgetType.LAUNDRY in enabledWidgets &&
    heroTarget != TodayHeroTarget.PEEK_LAUNDRY &&
    isUjingSessionActiveForToday(activeUjing, nowEpochMs) &&
    activeUjing != null
  ) {
    val remain = activeUjing.remainingMinutesAt(nowEpochMs)
    items += TodayActionableItem.StatusRow(
      key = "action_ujing_running",
      title = activeUjing.deviceLabel.ifBlank { "U 净设备运行中" },
      subtitle = activeUjing.modeName.ifBlank { "正在运行" },
      iconName = TguIconNames.UJING_WASHER,
      tone = if (remain > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING,
      target = TodayHeroTarget.PEEK_LAUNDRY,
      statusText = if (remain > 0) "剩 $remain 分" else "已到时",
    )
  }

  // 2. Pending parcels with 1-tap pickup code copy
  if (TodayWidgetType.PARCEL_PICKUP in enabledWidgets) {
    val pendingParcels = state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
    val first = pendingParcels.firstOrNull()
    if (first != null) {
      items += TodayActionableItem.ParcelCopyRow(
        key = "action_parcel_pending",
        title = "待取快递 · ${first.pickupCode}",
        subtitle = if (pendingParcels.size == 1) {
          first.stationName
        } else {
          "${first.stationName} 等共 ${pendingParcels.size} 件"
        },
        iconName = TguIconNames.PARCEL,
        tone = TguMochiTone.WARNING,
        target = TodayHeroTarget.PEEK_PARCEL,
        pickupCode = first.pickupCode,
        badgeText = if (pendingParcels.size > 1) "${pendingParcels.size} 件" else null,
      )
    }
  }

  // 3. Urgent Chaoxing DDL within 24h (avoid duplicating when Hero already spotlights it)
  if (TodayWidgetType.CHAOXING_TODO in enabledWidgets && heroTarget != TodayHeroTarget.PEEK_CHAOXING) {
    val urgentTodos = state.chaoxingTodos
      .filter { todo ->
        val dl = todo.deadlineEpochMs
        todo.isPending && dl != null && dl in nowEpochMs..(nowEpochMs + TWENTY_FOUR_HOURS_MS)
      }
      .sortedBy { it.deadlineEpochMs ?: Long.MAX_VALUE }
    val nearest = urgentTodos.firstOrNull()
    val nearestDeadline = nearest?.deadlineEpochMs
    if (nearest != null && nearestDeadline != null) {
      val subtitle = buildString {
        if (nearest.courseName.isNotBlank()) append(nearest.courseName)
        if (urgentTodos.size > 1) {
          if (isNotEmpty()) append(" · ")
          append("共 ${urgentTodos.size} 项 24h 内截止")
        }
      }.ifBlank { "24h 内截止" }
      items += TodayActionableItem.StatusRow(
        key = "action_chaoxing_urgent",
        title = nearest.title,
        subtitle = subtitle,
        iconName = TguIconNames.CHAOXING_TODO,
        tone = TguMochiTone.WARNING,
        target = TodayHeroTarget.PEEK_CHAOXING,
        statusText = formatDeadlineUrgency(liveNow, nearestDeadline),
      )
    }
  }

  // 4. Upcoming JWXS exam within 48h (avoid duplicating Hero)
  if (heroTarget != TodayHeroTarget.OPEN_JWXS) {
    val urgentExam = state.savedJwxsExams
      .filter { exam ->
        val start = exam.startEpochMs
        start != null && start in nowEpochMs..(nowEpochMs + FORTY_EIGHT_HOURS_MS)
      }
      .minByOrNull { it.startEpochMs ?: Long.MAX_VALUE }
    val urgentExamStart = urgentExam?.startEpochMs
    if (urgentExam != null && urgentExamStart != null) {
      val place = stripCampusName(urgentExam.place).ifBlank { "考场待定" }
      items += TodayActionableItem.StatusRow(
        key = "action_exam_urgent",
        title = "近期考试 · ${urgentExam.courseName}",
        subtitle = place,
        iconName = TguIconNames.EXAM,
        tone = TguMochiTone.WARNING,
        target = TodayHeroTarget.OPEN_JWXS,
        statusText = formatExamCountdown(liveNow, urgentExamStart),
      )
    }
  }

  // 5. Remaining today classes summary (skip duplicating when Hero is the sole remaining class)
  if (TodayWidgetType.NEXT_CLASS in enabledWidgets) {
    val isUpcomingToday = upcoming?.startDateTime?.toLocalDate() == today
    val summaryCourses: List<CourseSession> = when {
      ongoingClass != null -> remainingTodaySessions.filter { it.startPeriod > ongoingClass.session.startPeriod }
      heroTarget != TodayHeroTarget.PEEK_NEXT_CLASS -> remainingTodaySessions
      isUpcomingToday && remainingTodaySessions.size >= 2 -> remainingTodaySessions
      else -> emptyList()
    }
    if (summaryCourses.isNotEmpty()) {
      val namesPreview = summaryCourses.take(3).joinToString("、") { it.courseName }
      val prefix = if (ongoingClass != null) "今日后续课程" else "今日剩余课程"
      val countText = if (ongoingClass != null) "剩 ${summaryCourses.size} 节" else "共 ${summaryCourses.size} 节"
      items += TodayActionableItem.StatusRow(
        key = "action_remaining_classes",
        title = prefix,
        subtitle = namesPreview,
        iconName = TguIconNames.TIMETABLE,
        tone = TguMochiTone.PRIMARY,
        target = TodayHeroTarget.PEEK_NEXT_CLASS,
        valueText = countText,
      )
    }
  }

  return items
}

/**
 * Pure Mochi-native Today tab built as a 3-stage context-first flow:
 * 1. Frameless focal [TguMochiHeroStage] + centered quick-action cluster.
 * 2. Dynamic "此刻待办" section for real-time actionable campus events (auto-hidden when calm).
 * 3. Centered Daily Quote ("每日一言") + monochrome-symbol segmented campus summary list with 1-tap [TguMochiPayloadSheet] peeks.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodayTab(
  state: TguHubUiState,
  columns: Int,
  contentPadding: PaddingValues,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onOpenCampusCard: () -> Unit,
  onCycleCampusCardMode: () -> Unit,
  onOpenWidgetCustomizer: () -> Unit,
  onOpenQuickActionCustomizer: () -> Unit = onOpenWidgetCustomizer,
  onTriggerQuickAction: (TodayQuickAction) -> Unit = {},
  onOpenUjing: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenChaoxing: () -> Unit,
  onOpenParcel: () -> Unit = {},
  onOpenTimetable: () -> Unit,
  onOpenSecondaryService: (CampusConnectorId) -> Unit = {},
  onShowBanner: (String) -> Unit = {},
) {
  val context = LocalContext.current
  val haptic = LocalHapticFeedback.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val listState = rememberLazyListState()
  TguTabReselectHandler { listState.animateScrollToItem(0) }
  var liveNow by remember { mutableStateOf(LocalDateTime.now(TODAY_CHINA_ZONE)) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        liveNow = LocalDateTime.now(TODAY_CHINA_ZONE)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(Unit) {
    while (true) {
      val current = LocalDateTime.now(TODAY_CHINA_ZONE)
      liveNow = current
      val delayMs = ((60 - current.second) * 1000L - current.nano / 1_000_000L).coerceIn(500L, 60_000L)
      delay(delayMs)
    }
  }

  val liveMinute = remember(liveNow) { liveNow.truncatedTo(ChronoUnit.MINUTES) }
  val nowEpochMs = remember(liveMinute) { liveNow.atZone(TODAY_CHINA_ZONE).toInstant().toEpochMilli() }
  val peekController = remember { TodayPeekSheetController() }
  val openPeek: (TodayWidgetType) -> Unit = { type ->
    val freshNow = LocalDateTime.now(TODAY_CHINA_ZONE)
    if (freshNow.truncatedTo(ChronoUnit.MINUTES) != liveMinute) {
      liveNow = freshNow
    }
    peekController.open(type)
  }
  val dispatchTarget: (TodayHeroTarget) -> Unit = { target ->
    when (target) {
      TodayHeroTarget.PEEK_NEXT_CLASS -> openPeek(TodayWidgetType.NEXT_CLASS)
      TodayHeroTarget.PEEK_LAUNDRY -> openPeek(TodayWidgetType.LAUNDRY)
      TodayHeroTarget.PEEK_CHAOXING -> openPeek(TodayWidgetType.CHAOXING_TODO)
      TodayHeroTarget.PEEK_PARCEL -> openPeek(TodayWidgetType.PARCEL_PICKUP)
      TodayHeroTarget.OPEN_JWXS -> onOpenSecondaryService(CampusConnectorId.JWXS)
      TodayHeroTarget.OPEN_TIMETABLE -> onOpenTimetable()
    }
  }

  val upcoming = remember(state.courses, state.bellSlots, state.currentWeek, state.totalWeeks, liveMinute) {
    ClassReminderScheduler.findNextUpcomingSession(
      courses = state.courses,
      bellSlots = state.bellSlots,
      currentWeek = state.currentWeek,
      now = liveNow,
      totalWeeks = state.totalWeeks,
    )
  }

  val today = liveNow.toLocalDate()
  val todaySessions = remember(state.courses, state.currentWeek, today) {
    state.courses
      .filter { it.isActiveInWeek(state.currentWeek) && it.dayOfWeek == today.dayOfWeek.value }
      .sortedBy { it.startPeriod }
  }
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val remainingTodaySessions = remember(todaySessions, bellByPeriod, liveMinute) {
    val nowTime = liveNow.toLocalTime()
    todaySessions.filter { session ->
      val endText = bellByPeriod[session.endPeriod]?.endTime ?: return@filter true
      val endTime = runCatching { LocalTime.parse(endText) }.getOrNull() ?: return@filter true
      !nowTime.isAfter(endTime)
    }
  }
  val ongoingClassInfo = remember(todaySessions, bellByPeriod, liveMinute) {
    resolveOngoingClassInfo(todaySessions, bellByPeriod, liveNow)
  }

  val enabledWidgetTypes = remember(state.todayWidgets) {
    state.todayWidgets.filter { it.enabled }.mapTo(mutableSetOf()) { it.type } + TodayWidgetDefaults.FIXED_WIDGET_TYPES
  }
  val quickActions = remember(state.todayQuickActions) {
    TodayQuickActionDefaults.normalize(state.todayQuickActions)
  }
  val overviewWidgets = remember(state.todayWidgets) {
    state.todayWidgets.filter { it.enabled && it.type !in TodayWidgetDefaults.FIXED_WIDGET_TYPES }
  }
  var quoteOffset by remember(today) { mutableIntStateOf(0) }
  val dailyQuote = remember(today, quoteOffset) {
    TodayDailyQuoteCatalog.quoteForDay(today.toEpochDay(), quoteOffset)
  }

  val heroModel = remember(
    state.currentWeek,
    state.courses,
    state.activeUjingSession,
    state.chaoxingTodos,
    state.savedJwxsExams,
    state.parcelPickupItems,
    upcoming,
    ongoingClassInfo,
    remainingTodaySessions.size,
    enabledWidgetTypes,
    liveMinute,
  ) {
    resolveTodayHeroModel(
      state = state,
      liveNow = liveNow,
      upcoming = upcoming,
      ongoingClass = ongoingClassInfo,
      remainingTodayCount = remainingTodaySessions.size,
      enabledWidgets = enabledWidgetTypes,
    )
  }

  val actionableItems = remember(
    state.activeUjingSession,
    state.parcelPickupItems,
    state.chaoxingTodos,
    state.savedJwxsExams,
    upcoming,
    ongoingClassInfo,
    remainingTodaySessions,
    enabledWidgetTypes,
    heroModel.target,
    liveMinute,
  ) {
    resolveTodayActionableItems(
      state = state,
      liveNow = liveNow,
      upcoming = upcoming,
      ongoingClass = ongoingClassInfo,
      remainingTodaySessions = remainingTodaySessions,
      enabledWidgets = enabledWidgetTypes,
      heroTarget = heroModel.target,
    )
  }

  val assetWidgets = overviewWidgets

  val motionPolicy = rememberTguMotionPolicy()
  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(24.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // Stage 1A: Single unboxed focal hero stage directly on groupedBackground
    item(key = "hero_stage") {
      TguMochiHeroStage(
        eyebrow = heroModel.eyebrow,
        eyebrowTone = heroModel.eyebrowTone,
        headline = heroModel.headline,
        subtitle = heroModel.subtitle,
        meta = heroModel.meta,
        progress = heroModel.progress,
        onClick = { dispatchTarget(heroModel.target) },
      )
    }

    // Stage 1B: Customizable adaptive MochiLabeledIconButton quick-action cluster (2–4 actions)
    item(key = "quick_actions_stage") {
      val longPressInteraction = remember { MutableInteractionSource() }
      val clusterModifier = Modifier
        .fillMaxWidth()
        .combinedClickable(
          interactionSource = longPressInteraction,
          indication = null,
          onClick = {},
          onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onOpenQuickActionCustomizer()
          },
        )
      if (motionPolicy.enableTagMotion) {
        AnimatedContent(
          targetState = quickActions,
          transitionSpec = { TguMochiMotion.titleSwapTransition() },
          contentAlignment = Alignment.Center,
          label = "today_quick_actions_cluster",
          modifier = clusterModifier,
        ) { actions ->
          TodayQuickActionsCluster(
            actions = actions,
            onTriggerAction = onTriggerQuickAction,
          )
        }
      } else {
        Box(
          modifier = clusterModifier,
          contentAlignment = Alignment.Center,
        ) {
          TodayQuickActionsCluster(
            actions = quickActions,
            onTriggerAction = onTriggerQuickAction,
          )
        }
      }
    }

    // Stage 2: Dynamic "此刻待办" section (automatically omitted when nothing needs attention right now)
    if (actionableItems.isNotEmpty()) {
      item(key = "actionable_now_section") {
        TguMochiListSection(
          header = "此刻待办",
          modifier = if (motionPolicy.enableListPlacement) Modifier.animateItem() else Modifier,
        ) {
          actionableItems.forEach { item ->
            val leadingTint = resolveTguToneAccentColor(item.tone)
            when (item) {
              is TodayActionableItem.ParcelCopyRow -> {
                var copyPulse by remember(item.pickupCode) { mutableIntStateOf(0) }
                TguMochiListRow(
                  title = item.title,
                  subtitle = item.subtitle,
                  status = item.badgeText?.let { badge ->
                    { TguMochiStatusChip(text = badge, tone = item.tone) }
                  },
                  leadingStyle = MochiListLeadingStyle.Symbol,
                  leading = {
                    TguIcon(
                      name = item.iconName,
                      contentDescription = null,
                      size = 20.dp,
                      tint = leadingTint,
                    )
                  },
                  trailing = {
                    MochiIconButton(
                      onClick = {
                        copyPulse++
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("取件码", item.pickupCode))
                        onShowBanner("已复制取件码 ${item.pickupCode}")
                      },
                      style = MochiButtonStyle.Tonal,
                      size = MochiButtonDefaults.IconSizeSmall,
                      modifier = Modifier.semantics { contentDescription = "复制取件码 ${item.pickupCode}" },
                    ) {
                      TguIcon(
                        name = TguIconNames.COPY,
                        contentDescription = null,
                        size = 16.dp,
                        modifier = Modifier.tguMochiBounce(trigger = copyPulse.takeIf { it > 0 }),
                      )
                    }
                  },
                  onClick = { dispatchTarget(item.target) },
                )
              }
              is TodayActionableItem.StatusRow -> {
                TguMochiListRow(
                  title = item.title,
                  subtitle = item.subtitle,
                  value = if (item.statusText == null) item.valueText else null,
                  status = item.statusText?.let { chip ->
                    { TguMochiStatusChip(text = chip, tone = item.tone) }
                  },
                  chevron = true,
                  leadingStyle = MochiListLeadingStyle.Symbol,
                  leading = {
                    TguIcon(
                      name = item.iconName,
                      contentDescription = null,
                      size = 20.dp,
                      tint = leadingTint,
                    )
                  },
                  onClick = { dispatchTarget(item.target) },
                )
              }
            }
          }
        }
      }
    }

    // Stage 3: Centered Daily Quote ("每日一言") + monochrome-symbol segmented campus summary list
    item(key = "campus_assets_section") {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .then(if (motionPolicy.enableListPlacement) Modifier.animateItem() else Modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        val quoteInteraction = remember { MutableInteractionSource() }
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 2.dp)
            .clickable(
              interactionSource = quoteInteraction,
              indication = null,
              onClick = { quoteOffset++ },
            )
            .semantics { contentDescription = "每日一言：$dailyQuote，轻点切换下一句" },
          contentAlignment = Alignment.Center,
        ) {
          TguMochiAnimatedText(
            text = dailyQuote,
            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            softWrap = true,
            contentAlignment = Alignment.Center,
          )
        }

        if (assetWidgets.isEmpty()) {
          TguMochiEmptyState(
            title = "已隐藏全部主页摘要",
            message = "随时可以在「自定义主页」中重新开启并调整顺序。",
            iconName = TguIconNames.CAMPUS,
            actionLabel = "自定义主页",
            onAction = onOpenWidgetCustomizer,
          )
        } else {
          TguMochiListSection {
            assetWidgets.forEach { cfg ->
              val row = resolveOverviewRow(
                type = cfg.type,
                state = state,
                upcoming = upcoming,
                liveNow = liveNow,
                nowEpochMs = nowEpochMs,
                isOngoingClass = ongoingClassInfo != null,
              )
              val symbolTint = resolveTguToneAccentColor(row.iconTone)
              TguMochiListRow(
                title = row.title,
                subtitle = row.subtitle,
                value = if (row.statusTone == null) row.value else null,
                status = row.statusTone?.let { tone ->
                  { TguMochiStatusChip(text = row.value, tone = tone) }
                },
                chevron = true,
                leadingStyle = MochiListLeadingStyle.Symbol,
                leading = {
                  TguIcon(
                    name = row.iconName,
                    contentDescription = null,
                    size = 20.dp,
                    tint = symbolTint,
                  )
                },
                onClick = { openPeek(cfg.type) },
              )
            }
          }
        }
      }
    }
  }

  // Isolate peek sheet visibility/request reads from TodayTab's LazyColumn scope so tapping any
  // home summary card opens the Liquid Glass drawer without recomposing TodayTab on frame 0.
  TodayPeekSheetHost(
    controller = peekController,
    state = state,
    upcoming = upcoming,
    now = liveNow,
    onOpenPayCode = onOpenPayCode,
    onOpenAuthCode = onOpenAuthCode,
    onQuickScanUjing = onQuickScanUjing,
    onOpenTimetable = onOpenTimetable,
    onOpenSecondaryService = onOpenSecondaryService,
    onShowBanner = onShowBanner,
  )
}

@Stable
private class TodayPeekSheetController {
  var activeWidget by mutableStateOf<TodayWidgetType?>(null)
    private set
  var requestSeq by mutableIntStateOf(0)
    private set

  fun open(type: TodayWidgetType) {
    requestSeq++
    activeWidget = type
  }

  fun dismiss() {
    activeWidget = null
  }
}

@Composable
private fun TodayPeekSheetHost(
  controller: TodayPeekSheetController,
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenTimetable: () -> Unit,
  onOpenSecondaryService: (CampusConnectorId) -> Unit,
  onShowBanner: (String) -> Unit,
) {
  TguMochiPayloadSheet(
    value = controller.activeWidget,
    requestKey = controller.requestSeq,
    title = { peek ->
      when (peek) {
        TodayWidgetType.NEXT_CLASS -> "今日课程"
        TodayWidgetType.CAMPUS_CARD -> "校园一卡通"
        TodayWidgetType.GPA -> "学业与绩点"
        TodayWidgetType.LAUNDRY -> state.ujingPreferredStoreName.ifBlank { "U 净洗衣房" }
        TodayWidgetType.CHAOXING_TODO -> "学习通待办"
        TodayWidgetType.PARCEL_PICKUP -> "校园快递"
        TodayWidgetType.QUICK_ACTIONS -> ""
      }
    },
    onDismiss = controller::dismiss,
  ) { activePeek ->
    val activeHiddenSections = remember(activePeek, state.todayWidgets) {
      state.todayWidgets.firstOrNull { it.type == activePeek }?.hiddenPeekSections.orEmpty()
    }
    TodayWidgetPeekSheetContent(
      widgetType = activePeek,
      state = state,
      upcoming = upcoming,
      now = now,
      hiddenSections = activeHiddenSections,
      onDismiss = controller::dismiss,
      onOpenPayCode = onOpenPayCode,
      onOpenAuthCode = onOpenAuthCode,
      onQuickScanUjing = onQuickScanUjing,
      onOpenTimetable = onOpenTimetable,
      onOpenSecondaryService = onOpenSecondaryService,
      onShowBanner = onShowBanner,
    )
  }
}

private data class OverviewRowData(
  val title: String,
  val subtitle: String?,
  val value: String,
  val iconName: String,
  val iconTone: TguMochiTone = TguMochiTone.NEUTRAL,
  val statusTone: TguMochiTone? = null,
)

private fun resolveOverviewRow(
  type: TodayWidgetType,
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  liveNow: LocalDateTime,
  nowEpochMs: Long,
  isOngoingClass: Boolean = false,
): OverviewRowData = when (type) {
  TodayWidgetType.NEXT_CLASS -> {
    val subtitle = upcoming?.let {
      val room = stripCampusName(it.session.locationDisplay).ifBlank { "地点待定" }
      "${it.session.courseName} · $room"
    }
    val value = when {
      isOngoingClass -> "上课中"
      upcoming != null -> formatCourseCountdown(liveNow, upcoming.startDateTime)
      else -> "暂无课程"
    }
    OverviewRowData(
      title = "今日课程",
      subtitle = subtitle,
      value = value,
      iconName = TguIconNames.TIMETABLE,
      iconTone = TguMochiTone.NEUTRAL,
      statusTone = if (isOngoingClass) TguMochiTone.PRIMARY else null,
    )
  }
  TodayWidgetType.CAMPUS_CARD -> {
    val balance = state.wallet?.totalAssets?.formatYuan()
    val elec = state.savedElectricity?.summaryValue?.let(::formatElectricityKwh)
    val value = when (state.campusCardWidgetMode) {
      CampusCardWidgetMode.ELECTRICITY -> elec ?: balance ?: "未绑定"
      CampusCardWidgetMode.TURNOVER -> state.monthlyStats?.let { "支出 ${it.expenses.formatYuan()}" }
        ?: balance ?: "未绑定"
      CampusCardWidgetMode.BALANCE -> balance ?: "未绑定"
    }
    val subtitle = when (state.campusCardWidgetMode) {
      CampusCardWidgetMode.ELECTRICITY -> balance?.let { "卡内余额 $it" }
      CampusCardWidgetMode.TURNOVER, CampusCardWidgetMode.BALANCE -> elec?.let { "宿舍电费 $it" }
    }
    OverviewRowData(
      title = "校园一卡通",
      subtitle = subtitle,
      value = value,
      iconName = TguIconNames.CAMPUS_CARD,
    )
  }
  TodayWidgetType.GPA -> {
    val value = state.gpaSummary?.let { "%.2f".format(it.gpa) } ?: "未同步"
    val subtitle = state.gpaSummary?.let { "已通过 ${it.passedCourses} / ${it.totalCourses} 门" }
    OverviewRowData(
      title = "学业绩点",
      subtitle = subtitle,
      value = value,
      iconName = TguIconNames.JWXS,
    )
  }
  TodayWidgetType.LAUNDRY -> {
    val active = state.activeUjingSession.takeIf { isUjingSessionActiveForToday(it, nowEpochMs) }
    val idleCount = state.ujingHub.storeDevices.sumOf { slot ->
      if (slot.idleCount > 0) slot.idleCount else if (slot.isIdle) 1 else 0
    }
    val value = when {
      active != null -> {
        val remain = active.remainingMinutesAt(nowEpochMs)
        if (remain > 0) "剩 $remain 分" else "已到时"
      }
      idleCount > 0 -> "空闲 $idleCount 台"
      state.ujingHub.isAuthenticated -> "查看设备"
      else -> "未登录"
    }
    val subtitle = state.ujingPreferredStoreName.takeIf { it.isNotBlank() }
    OverviewRowData(
      title = "U 净洗衣房",
      subtitle = subtitle,
      value = value,
      iconName = TguIconNames.UJING_WASHER,
      iconTone = TguMochiTone.NEUTRAL,
      statusTone = if (active != null) TguMochiTone.PRIMARY else null,
    )
  }
  TodayWidgetType.CHAOXING_TODO -> {
    val pendingCount = state.chaoxingTodos.count { it.isPending }
    val value = when {
      !state.isChaoxingAuthenticated -> "未登录"
      pendingCount > 0 -> "$pendingCount 项待交"
      else -> "已清零"
    }
    val nearest = state.chaoxingTodos
      .filter { it.isPending }
      .minByOrNull { it.deadlineEpochMs ?: Long.MAX_VALUE }
      ?.title
    OverviewRowData(
      title = "学习通待办",
      subtitle = nearest ?: if (state.isChaoxingAuthenticated) "近期作业均已完成" else null,
      value = value,
      iconName = TguIconNames.CHAOXING_TODO,
      iconTone = TguMochiTone.NEUTRAL,
      statusTone = null,
    )
  }
  TodayWidgetType.PARCEL_PICKUP -> {
    val pending = state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
    val value = if (pending.isNotEmpty()) "${pending.size} 件待取" else "暂无待取"
    val subtitle = pending.firstOrNull()?.let { "${it.stationName} · ${it.pickupCode}" }
    OverviewRowData(
      title = "校园快递",
      subtitle = subtitle,
      value = value,
      iconName = TguIconNames.PARCEL,
      iconTone = TguMochiTone.NEUTRAL,
      statusTone = null,
    )
  }
  TodayWidgetType.QUICK_ACTIONS -> OverviewRowData("快捷操作", null, "", TguIconNames.PAY_CODE)
}

@Composable
private fun TodayQuickActionsCluster(
  actions: List<TodayQuickAction>,
  onTriggerAction: (TodayQuickAction) -> Unit,
) {
  val focalIdx = TodayQuickActionDefaults.focalIndexFor(actions.size)
  val maxClusterWidth = when (actions.size) {
    2 -> 212.dp
    3 -> 288.dp
    else -> 360.dp
  }
  Box(
    modifier = Modifier.fillMaxWidth(),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      modifier = Modifier
        .widthIn(max = maxClusterWidth)
        .fillMaxWidth(),
      verticalAlignment = Alignment.Bottom,
    ) {
      actions.forEachIndexed { idx, action ->
        val isFocal = idx == focalIdx
        val isHeroCircle = isFocal && actions.size <= 3
        val buttonStyle = if (isFocal) MochiButtonStyle.Filled else MochiButtonStyle.Glass
        val buttonSize = if (isHeroCircle) MochiButtonDefaults.IconSizeHero else MochiButtonDefaults.IconSize
        val iconSize = if (isHeroCircle) 28.dp else 22.dp
        Box(
          modifier = Modifier.weight(1f),
          contentAlignment = Alignment.BottomCenter,
        ) {
          MochiLabeledIconButton(
            onClick = { onTriggerAction(action) },
            label = action.label,
            style = buttonStyle,
            size = buttonSize,
            modifier = Modifier
              .tguMochiPressDeform()
              .semantics { contentDescription = "${action.label}：${action.description}" },
          ) {
            TguIcon(
              name = todayQuickActionIconName(action),
              contentDescription = null,
              size = iconSize,
            )
          }
        }
      }
    }
  }
}

internal fun todayQuickActionIconName(action: TodayQuickAction): String = when (action) {
  TodayQuickAction.PAY_CODE -> TguIconNames.PAY_CODE
  TodayQuickAction.AUTH_CODE -> TguIconNames.AUTH_CODE
  TodayQuickAction.CARD_ELECTRICITY -> TguIconNames.ELECTRICITY
  TodayQuickAction.CARD_TURNOVER -> TguIconNames.RECEIPT
  TodayQuickAction.CARD_MORE -> TguIconNames.WALLET
  TodayQuickAction.TIMETABLE -> TguIconNames.TIMETABLE
  TodayQuickAction.JWXS_OVERVIEW -> TguIconNames.CAMPUS
  TodayQuickAction.JWXS_GRADES -> TguIconNames.TREND
  TodayQuickAction.JWXS_PLAN -> TguIconNames.PLAN
  TodayQuickAction.JWXS_CLASSROOM -> TguIconNames.FREE_CLASSROOM
  TodayQuickAction.UJING_SCAN -> TguIconNames.SCAN
  TodayQuickAction.UJING_WASHER -> TguIconNames.UJING_WASHER
  TodayQuickAction.UJING_WATER -> TguIconNames.UJING_WATER
  TodayQuickAction.UJING_SHOWER -> TguIconNames.UJING_SHOWER
  TodayQuickAction.UJING_DRYER -> TguIconNames.UJING_DRYER
  TodayQuickAction.UJING_STATS -> TguIconNames.STATS
  TodayQuickAction.CHAOXING_TODO -> TguIconNames.CHAOXING_TODO
  TodayQuickAction.CHAOXING_LIBRARY -> TguIconNames.SEAT
  TodayQuickAction.CHAOXING_COURSE -> TguIconNames.CHAOXING_COURSE
  TodayQuickAction.CHAOXING_SIGNIN -> TguIconNames.CHAOXING_SIGNIN
  TodayQuickAction.PARCEL_PICKUP -> TguIconNames.PARCEL
  TodayQuickAction.PARCEL_IDENTITY -> TguIconNames.AUTH_CODE
  TodayQuickAction.PARCEL_WAYBILL -> TguIconNames.PARCEL_WAYBILL
}

/**
 * Pure Mochi-native Home Customizer rendered inside [TguMochiSheet].
 * Two segments via [MochiSegmentedControl] + [TguMochiSegmentContent]:
 * 1) "主页结构": Fixed top stage ("智能建议" & "快捷操作按钮" without sort/toggles) + 5 sortable/toggleable summary rows.
 * 2) "快捷操作": 2–4 active buttons with focal slot indicator + service-filtered library of all 23 component tag actions.
 */
@Composable
fun HomeWidgetCustomizerSheetContent(
  widgets: List<TodayWidgetConfig>,
  quickActions: List<TodayQuickAction> = TodayQuickActionDefaults.defaultActions(),
  initialTab: Int = 0,
  requestSeq: Int = 0,
  onToggleEnabled: (TodayWidgetType, Boolean) -> Unit,
  onToggleSize: (TodayWidgetType) -> Unit,
  onMoveWidget: (TodayWidgetType, delta: Int) -> Unit,
  onAddQuickAction: (TodayQuickAction) -> Unit = {},
  onRemoveQuickAction: (TodayQuickAction) -> Unit = {},
  onMoveQuickAction: (TodayQuickAction, delta: Int) -> Unit = { _, _ -> },
  onResetDefaults: () -> Unit,
  onSetStyle: (TodayWidgetType, String) -> Unit = { _, _ -> },
  onTogglePeekSection: (TodayWidgetType, String) -> Unit = { _, _ -> },
  onApplyPreset: (String) -> Unit = {},
) {
  var activeSegment by remember(requestSeq) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
  val segmentLabels = remember { persistentListOf("主页结构", "快捷操作") }
  val normalizedActions = remember(quickActions) { TodayQuickActionDefaults.normalize(quickActions) }
  val sortableWidgets = remember(widgets) {
    widgets.filterNot { it.type in TodayWidgetDefaults.FIXED_WIDGET_TYPES }
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    MochiSegmentedControl(
      items = segmentLabels,
      selectedIndex = activeSegment,
      onSelect = { activeSegment = it },
      modifier = Modifier.fillMaxWidth(),
    )

    TguMochiSegmentContent(
      targetState = activeSegment,
      directionProvider = { from, to -> if (to > from) 1 else -1 },
      label = "home_customizer_segment",
    ) { seg ->
      if (seg == 0) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          TguMochiListSection(
            header = "顶部固定",
          ) {
            TguMochiListRow(
              title = widgetDisplayTitle(TodayWidgetType.NEXT_CLASS),
              subtitle = "焦点舞台与此刻待办，按课程与紧急度自动呈现",
              value = "固定",
              leadingStyle = MochiListLeadingStyle.Symbol,
              leading = {
                TguIcon(
                  name = TguIconNames.TODAY,
                  contentDescription = null,
                  size = 20.dp,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                )
              },
            )
            TguMochiListRow(
              title = widgetDisplayTitle(TodayWidgetType.QUICK_ACTIONS),
              subtitle = normalizedActions.joinToString(" · ") { it.label },
              value = "${normalizedActions.size} 项",
              chevron = true,
              leadingStyle = MochiListLeadingStyle.Symbol,
              leading = {
                TguIcon(
                  name = TguIconNames.PAY_CODE,
                  contentDescription = null,
                  size = 20.dp,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                )
              },
              onClick = { activeSegment = 1 },
            )
          }

          TguMochiListSection(
            header = "校园摘要 · 显示与排序",
            footer = "关闭条目后将同步从「此刻待办」与主页摘要列表中隐藏，开启即可恢复。",
          ) {
            sortableWidgets.forEachIndexed { idx, cfg ->
              TguMochiListRow(
                title = widgetDisplayTitle(cfg.type),
                trailing = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    MochiIconButton(
                      onClick = { onMoveWidget(cfg.type, -1) },
                      enabled = idx > 0,
                      style = MochiButtonStyle.Text,
                      size = 32.dp,
                      modifier = Modifier.semantics { contentDescription = "上移${widgetDisplayTitle(cfg.type)}" },
                    ) {
                      TguIcon(name = TguIconNames.CHEVRON_UP, contentDescription = null, size = 18.dp)
                    }
                    MochiIconButton(
                      onClick = { onMoveWidget(cfg.type, 1) },
                      enabled = idx < sortableWidgets.lastIndex,
                      style = MochiButtonStyle.Text,
                      size = 32.dp,
                      modifier = Modifier.semantics { contentDescription = "下移${widgetDisplayTitle(cfg.type)}" },
                    ) {
                      TguIcon(name = TguIconNames.CHEVRON_DOWN, contentDescription = null, size = 18.dp)
                    }
                    MochiSwitch(
                      checked = cfg.enabled,
                      onCheckedChange = { onToggleEnabled(cfg.type, it) },
                    )
                  }
                },
              )
            }
          }

          MochiButton(
            onClick = onResetDefaults,
            style = MochiButtonStyle.Tonal,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("恢复默认布局")
          }
          Spacer(modifier = Modifier.height(4.dp))
        }
      } else {
        QuickActionCustomizerSegment(
          selectedActions = normalizedActions,
          onAddAction = onAddQuickAction,
          onRemoveAction = onRemoveQuickAction,
          onMoveAction = onMoveQuickAction,
        )
      }
    }
  }
}

@Composable
private fun QuickActionCustomizerSegment(
  selectedActions: List<TodayQuickAction>,
  onAddAction: (TodayQuickAction) -> Unit,
  onRemoveAction: (TodayQuickAction) -> Unit,
  onMoveAction: (TodayQuickAction, Int) -> Unit,
) {
  val focalIdx = TodayQuickActionDefaults.focalIndexFor(selectedActions.size)
  val canRemove = selectedActions.size > TodayQuickActionDefaults.MIN_COUNT
  val canAdd = selectedActions.size < TodayQuickActionDefaults.MAX_COUNT
  var selectedGroupIdx by remember { mutableIntStateOf(0) }
  val groupTabLabels = remember {
    persistentListOf("全部", "一卡通", "教务", "U 净", "学习通", "快递")
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    TguMochiListSection(
      header = "已选按钮（${selectedActions.size} / ${TodayQuickActionDefaults.MAX_COUNT}）",
      footer = if (selectedActions.size == 3) {
        "3 键模式下第 2 项自动居中放大作为主位；调序即可更换主按钮，主页长按快捷区也可直达此处。"
      } else {
        "当前模式下第 1 项以主题色高亮作为主按钮；支持保留 ${TodayQuickActionDefaults.MIN_COUNT}–${TodayQuickActionDefaults.MAX_COUNT} 项。"
      },
    ) {
      selectedActions.forEachIndexed { idx, action ->
        val isFocal = idx == focalIdx
        val focalLabel = if (selectedActions.size == 3) "居中主位" else "主按钮"
        TguMochiListRow(
          title = action.label,
          subtitle = if (isFocal) "$focalLabel · ${action.group.label}" else action.group.label,
          leadingStyle = MochiListLeadingStyle.Symbol,
          leading = {
            TguIcon(
              name = todayQuickActionIconName(action),
              contentDescription = null,
              size = 20.dp,
              tint = if (isFocal) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
            )
          },
          trailing = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
              MochiIconButton(
                onClick = { onMoveAction(action, -1) },
                enabled = idx > 0,
                style = MochiButtonStyle.Text,
                size = 30.dp,
                modifier = Modifier.semantics { contentDescription = "上移${action.label}" },
              ) {
                TguIcon(name = TguIconNames.CHEVRON_UP, contentDescription = null, size = 18.dp)
              }
              MochiIconButton(
                onClick = { onMoveAction(action, 1) },
                enabled = idx < selectedActions.lastIndex,
                style = MochiButtonStyle.Text,
                size = 30.dp,
                modifier = Modifier.semantics { contentDescription = "下移${action.label}" },
              ) {
                TguIcon(name = TguIconNames.CHEVRON_DOWN, contentDescription = null, size = 18.dp)
              }
              MochiIconButton(
                onClick = { onRemoveAction(action) },
                enabled = canRemove,
                style = MochiButtonStyle.Text,
                size = 30.dp,
                modifier = Modifier.semantics { contentDescription = "移除${action.label}" },
              ) {
                TguIcon(
                  name = TguIconNames.CLOSE,
                  contentDescription = null,
                  size = 16.dp,
                  tint = if (canRemove) {
                    MochiTheme.colorScheme.error
                  } else {
                    MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                  },
                )
              }
            }
          },
        )
      }
    }

    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      TguMochiFilterTabBar(
        items = groupTabLabels,
        selectedIndex = selectedGroupIdx,
        onSelect = { selectedGroupIdx = it },
      )

      TguMochiSegmentContent(
        targetState = selectedGroupIdx,
        directionProvider = { from, to -> if (to > from) 1 else -1 },
        label = "quick_action_library_group",
      ) { groupIdx ->
        val selectedSet = selectedActions.toSet()
        val groupFilter = if (groupIdx == 0) null else TodayQuickActionGroup.entries.getOrNull(groupIdx - 1)
        val available = TodayQuickAction.entries.filter { action ->
          action !in selectedSet && (groupFilter == null || action.group == groupFilter)
        }
        TguMochiListSection(
          header = "可添加直达动作",
        ) {
          if (available.isEmpty()) {
            TguMochiListRow(
              title = "该分组动作已全部加入快捷操作",
              subtitle = "可在上方调整顺序或移除不需要的按钮",
            )
          } else {
            available.forEach { action ->
              TguMochiListRow(
                title = action.label,
                subtitle = action.description,
                leadingStyle = MochiListLeadingStyle.Symbol,
                leading = {
                  TguIcon(
                    name = todayQuickActionIconName(action),
                    contentDescription = null,
                    size = 20.dp,
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                },
                trailing = {
                  MochiIconButton(
                    onClick = { onAddAction(action) },
                    enabled = canAdd,
                    style = MochiButtonStyle.Tonal,
                    size = MochiButtonDefaults.IconSizeSmall,
                    modifier = Modifier.semantics { contentDescription = "添加${action.label}" },
                  ) {
                    TguIcon(name = TguIconNames.ADD, contentDescription = null, size = 16.dp)
                  }
                },
                onClick = if (canAdd) ({ onAddAction(action) }) else null,
              )
            }
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(4.dp))
  }
}

private fun widgetDisplayTitle(type: TodayWidgetType): String = when (type) {
  TodayWidgetType.NEXT_CLASS -> "智能建议"
  TodayWidgetType.QUICK_ACTIONS -> "快捷操作按钮"
  TodayWidgetType.CAMPUS_CARD -> "校园一卡通"
  TodayWidgetType.GPA -> "学业绩点"
  TodayWidgetType.LAUNDRY -> "U 净洗衣房"
  TodayWidgetType.CHAOXING_TODO -> "学习通待办"
  TodayWidgetType.PARCEL_PICKUP -> "校园快递"
}

internal fun weekdayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
  1 -> "周一"
  2 -> "周二"
  3 -> "周三"
  4 -> "周四"
  5 -> "周五"
  6 -> "周六"
  else -> "周日"
}
