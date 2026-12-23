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
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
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
import java.time.LocalDate
import java.time.ZoneId

private val WIDGET_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

class TodayScheduleWidget : GlanceAppWidget() {
  override val sizeMode: SizeMode = SizeMode.Exact

  private data class WidgetPayload(
    val week: Int,
    val courses: List<CourseSession>,
    val bells: Map<Int, BellSlot>,
    val loadError: Boolean = false,
  )

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val payload = runSuspendCatching {
      val app = context.applicationContext as? ToGoUniApplication
        ?: return@runSuspendCatching WidgetPayload(week = 1, courses = emptyList(), bells = emptyMap(), loadError = true)
      val container = app.container
      val prefs = container.preferencesStore.getCurrent()
      val today = LocalDate.now(WIDGET_CHINA_ZONE)
      val week = prefs.computeCurrentWeek(today)
      val todayDow = today.dayOfWeek.value
      val bells = container.repository.getBellSlotsOnce().associateBy { it.period }
      val todayCourses = container.repository.getEffectiveCoursesOnce()
        .filter { it.isActiveInWeek(week) && it.dayOfWeek == todayDow }
        .sortedBy { it.startPeriod }
      WidgetPayload(week = week, courses = todayCourses, bells = bells)
    }.getOrElse {
      WidgetPayload(week = 1, courses = emptyList(), bells = emptyMap(), loadError = true)
    }

    provideContent {
      GlanceTheme {
        TodayWidgetContent(
          week = payload.week,
          courses = payload.courses,
          bells = payload.bells,
          loadError = payload.loadError,
        )
      }
    }
  }
}

@Composable
private fun TodayWidgetContent(
  week: Int,
  courses: List<CourseSession>,
  bells: Map<Int, BellSlot>,
  loadError: Boolean = false,
) {
  val widgetHeight = LocalSize.current.height
  val maxVisibleCourses = when {
    widgetHeight <= 130.dp -> 2
    widgetHeight <= 200.dp -> 3
    else -> 5
  }
  val visibleCourses = courses.take(maxVisibleCourses)
  val hiddenCount = (courses.size - visibleCourses.size).coerceAtLeast(0)

  Column(
    modifier = GlanceModifier
      .fillMaxSize()
      .cornerRadius(20.dp)
      .background(GlanceTheme.colors.surface)
      .clickable(actionStartActivity<MainActivity>())
      .padding(14.dp),
  ) {
    Row(modifier = GlanceModifier.fillMaxWidth()) {
      Text(
        text = if (loadError) "ToGoUni 课表" else "ToGoUni · 第 $week 周",
        style = TextStyle(
          fontWeight = FontWeight.Bold,
          fontSize = 14.sp,
          color = GlanceTheme.colors.primary,
        ),
      )
      if (hiddenCount > 0) {
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
          text = "+$hiddenCount 节",
          style = TextStyle(
            fontSize = 11.sp,
            color = GlanceTheme.colors.onSurfaceVariant,
          ),
        )
      }
    }
    Spacer(modifier = GlanceModifier.height(6.dp))
    if (loadError) {
      Text(
        text = "点击打开应用刷新课表",
        style = TextStyle(
          fontSize = 13.sp,
          color = GlanceTheme.colors.onSurfaceVariant,
        ),
      )
    } else if (visibleCourses.isEmpty()) {
      Text(
        text = "今日暂无课程",
        style = TextStyle(
          fontSize = 13.sp,
          color = GlanceTheme.colors.onSurfaceVariant,
        ),
      )
    } else {
      visibleCourses.forEach { c ->
        val start = bells[c.startPeriod]?.startTime ?: "第${c.startPeriod}节"
        Row(
          modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        ) {
          Text(
            text = start,
            style = TextStyle(
              fontWeight = FontWeight.Medium,
              fontSize = 12.sp,
              color = GlanceTheme.colors.primary,
            ),
          )
          Spacer(modifier = GlanceModifier.width(8.dp))
          Text(
            text = "${c.courseName} · ${c.locationDisplay}",
            style = TextStyle(
              fontSize = 12.sp,
              color = GlanceTheme.colors.onSurface,
            ),
            maxLines = 1,
          )
        }
      }
    }
  }
}

class TodayScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = TodayScheduleWidget()
}
