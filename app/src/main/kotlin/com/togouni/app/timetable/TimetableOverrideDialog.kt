package com.togouni.app.timetable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.model.CourseSession
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsCourseOverrideType
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

private val OVERRIDE_DAY_LABELS = persistentListOf("一", "二", "三", "四", "五", "六", "日")
private val OVERRIDE_MODE_LABELS = persistentListOf("添加备注", "本地调课")
private val PERIOD_SPAN_LABELS = persistentListOf("1 节", "2 节", "3 节", "4 节")

private fun buildWeekMask(startWeek: Int, endWeek: Int, totalWeeks: Int = 20): String {
  val s = startWeek.coerceIn(1, totalWeeks)
  val e = endWeek.coerceIn(s, totalWeeks)
  return buildString(totalWeeks) {
    for (w in 1..totalWeeks) {
      append(if (w in s..e) '1' else '0')
    }
  }
}

@Composable
fun TimetableCustomCourseDialog(
  visible: Boolean,
  defaultWeek: Int,
  totalWeeks: Int,
  onDismiss: () -> Unit,
  onSaveOverride: (JwxsCourseOverride) -> Unit,
) {
  var courseName by remember(visible) { mutableStateOf("") }
  var teacherName by remember(visible) { mutableStateOf("") }
  var location by remember(visible) { mutableStateOf("") }
  var dayOfWeek by remember(visible) { mutableIntStateOf(1) }
  var startPeriod by remember(visible) { mutableIntStateOf(1) }
  var periodSpan by remember(visible) { mutableIntStateOf(2) }
  var startWeekText by remember(visible, defaultWeek) { mutableStateOf(defaultWeek.coerceAtLeast(1).toString()) }
  var endWeekText by remember(visible, totalWeeks) { mutableStateOf(totalWeeks.coerceAtLeast(16).toString()) }
  var noteText by remember(visible) { mutableStateOf("") }

  TguMochiSheet(
    visible = visible,
    title = "添加自定义课程",
    onDismiss = onDismiss,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        text = "仅保存在本机，刷新教务课表后自动保留。",
        style = MochiTheme.textStyles.subhead,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )

      MochiTextField(
        value = courseName,
        onValueChange = { courseName = it },
        placeholder = "课程或日程名称（必填）",
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MochiTextField(
          value = location,
          onValueChange = { location = it },
          placeholder = "地点或教室",
          modifier = Modifier.weight(1f),
        )
        MochiTextField(
          value = teacherName,
          onValueChange = { teacherName = it },
          placeholder = "教师",
          modifier = Modifier.weight(1f),
        )
      }

      Text(
        text = "星期",
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiSegmentedControl(
        selectedIndex = (dayOfWeek - 1).coerceIn(0, 6),
        onSelect = { dayOfWeek = it + 1 },
        items = OVERRIDE_DAY_LABELS,
        modifier = Modifier.fillMaxWidth(),
      )

      Text(
        text = "起始节次（第 $startPeriod 节）",
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
        (1..10).forEach { p ->
          MochiChip(
            label = "第 $p 节",
            selected = startPeriod == p,
            onClick = { startPeriod = p },
          )
        }
      }

      Text(
        text = "持续节数",
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiSegmentedControl(
        selectedIndex = (periodSpan - 1).coerceIn(0, 3),
        onSelect = { periodSpan = it + 1 },
        items = PERIOD_SPAN_LABELS,
        modifier = Modifier.fillMaxWidth(),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        MochiTextField(
          value = startWeekText,
          onValueChange = { startWeekText = it.filter(Char::isDigit).take(2) },
          placeholder = "起始周",
          modifier = Modifier.weight(1f),
        )
        MochiTextField(
          value = endWeekText,
          onValueChange = { endWeekText = it.filter(Char::isDigit).take(2) },
          placeholder = "结束周",
          modifier = Modifier.weight(1f),
        )
      }

      MochiTextField(
        value = noteText,
        onValueChange = { noteText = it },
        placeholder = "备注（可选）",
      )

      MochiButtonGroup {
        MochiButton(onClick = onDismiss, style = MochiButtonStyle.Tonal) {
          Text("取消")
        }
        MochiButton(
          onClick = {
            val maxW = totalWeeks.coerceAtLeast(20)
            val sw = startWeekText.toIntOrNull()?.coerceIn(1, maxW) ?: 1
            val ew = endWeekText.toIntOrNull()?.coerceIn(sw, maxW) ?: maxW
            onSaveOverride(
              JwxsCourseOverride(
                id = "ov_${UUID.randomUUID().toString().take(8)}",
                overrideType = JwxsCourseOverrideType.CUSTOM_COURSE,
                courseName = courseName.trim(),
                teacherName = teacherName.trim(),
                location = location.trim(),
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                periodSpan = periodSpan,
                weekMask = buildWeekMask(sw, ew, maxW),
                noteText = noteText.trim(),
                updatedAtEpochMs = System.currentTimeMillis(),
              ),
            )
            onDismiss()
          },
          enabled = courseName.isNotBlank(),
          style = MochiButtonStyle.Filled,
        ) {
          Text("保存课程")
        }
      }
    }
  }
}

@Composable
fun TimetableCourseOverrideDialog(
  course: CourseSession?,
  hasExistingOverrides: Boolean,
  onDismiss: () -> Unit,
  onSaveOverride: (JwxsCourseOverride) -> Unit,
  onDeleteOverride: (String) -> Unit,
  onRestoreOfficialCourse: (String) -> Unit,
) {
  TguMochiPayloadSheet(
    value = course,
    title = { target -> if (target.id.startsWith("custom_")) "管理自定义课程" else target.courseName },
    onDismiss = onDismiss,
  ) { target ->
    val isCustom = target.id.startsWith("custom_")
    var mode by remember(target.id) { mutableIntStateOf(0) } // 0 = 备注, 1 = 调课
    var noteText by remember(target.id) { mutableStateOf("") }
    var dayOfWeek by remember(target) { mutableIntStateOf(target.dayOfWeek.coerceIn(1, 7)) }
    var startPeriod by remember(target) { mutableIntStateOf(target.startPeriod.coerceIn(1, 10)) }
    var periodSpan by remember(target) { mutableIntStateOf(target.periodSpan.coerceIn(1, 4)) }
    var location by remember(target) { mutableStateOf(target.locationDisplay) }
    val course = target
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      if (isCustom) {
        Text(
          text = "这是一门本地自定义课程。移除后不会影响教务系统的官方课表数据。",
          style = MochiTheme.textStyles.subhead,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        MochiButtonGroup {
          MochiButton(onClick = onDismiss, style = MochiButtonStyle.Tonal) {
            Text("取消")
          }
          MochiButton(
            onClick = {
              onDeleteOverride(course.id.removePrefix("custom_"))
              onDismiss()
            },
            style = MochiButtonStyle.Filled,
          ) {
            Text("删除课程")
          }
        }
      } else {
        MochiSegmentedControl(
          selectedIndex = mode,
          onSelect = { mode = it },
          items = OVERRIDE_MODE_LABELS,
          modifier = Modifier.fillMaxWidth(),
        )

        if (mode == 0) {
          MochiTextField(
            value = noteText,
            onValueChange = { noteText = it },
            placeholder = "输入课程备注（如携带实验报告、临时换教室）",
          )
        } else {
          MochiTextField(
            value = location,
            onValueChange = { location = it },
            placeholder = "调整后教室或地点",
          )
          Text(
            text = "调整后星期",
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
          MochiSegmentedControl(
            selectedIndex = (dayOfWeek - 1).coerceIn(0, 6),
            onSelect = { dayOfWeek = it + 1 },
            items = OVERRIDE_DAY_LABELS,
            modifier = Modifier.fillMaxWidth(),
          )
          Text(
            text = "调整后起始节次（第 $startPeriod 节）",
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
          MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
            (1..10).forEach { p ->
              MochiChip(
                label = "第 $p 节",
                selected = startPeriod == p,
                onClick = { startPeriod = p },
              )
            }
          }
          Text(
            text = "持续节数",
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
          MochiSegmentedControl(
            selectedIndex = (periodSpan - 1).coerceIn(0, 3),
            onSelect = { periodSpan = it + 1 },
            items = PERIOD_SPAN_LABELS,
            modifier = Modifier.fillMaxWidth(),
          )
          MochiTextField(
            value = noteText,
            onValueChange = { noteText = it },
            placeholder = "调课备注（可选）",
          )
        }

        TguMochiListSection(header = "更多操作") {
          TguMochiListRow(
            title = "在本地隐藏此课程",
            subtitle = "仅隐藏显示，随时可恢复官方课表",
            destructive = true,
            onClick = {
              onSaveOverride(
                JwxsCourseOverride(
                  id = "hide_${course.id}",
                  targetCourseId = course.id,
                  overrideType = JwxsCourseOverrideType.HIDE,
                  courseName = course.courseName,
                  updatedAtEpochMs = System.currentTimeMillis(),
                ),
              )
              onDismiss()
            },
          )
          if (hasExistingOverrides) {
            TguMochiListRow(
              title = "恢复教务官方排课",
              subtitle = "清除该课程的所有本地备注与调课记录",
              onClick = {
                onRestoreOfficialCourse(course.id)
                onDismiss()
              },
            )
          }
        }

        MochiButtonGroup {
          MochiButton(onClick = onDismiss, style = MochiButtonStyle.Tonal) {
            Text("取消")
          }
          MochiButton(
            onClick = {
              val now = System.currentTimeMillis()
              val ov = if (mode == 0) {
                JwxsCourseOverride(
                  id = "note_${course.id}",
                  targetCourseId = course.id,
                  overrideType = JwxsCourseOverrideType.NOTE,
                  courseName = course.courseName,
                  noteText = noteText.trim(),
                  updatedAtEpochMs = now,
                )
              } else {
                JwxsCourseOverride(
                  id = "resched_${course.id}",
                  targetCourseId = course.id,
                  overrideType = JwxsCourseOverrideType.RESCHEDULE,
                  courseName = course.courseName,
                  location = location.trim(),
                  dayOfWeek = dayOfWeek,
                  startPeriod = startPeriod,
                  periodSpan = periodSpan,
                  weekMask = course.weekMask,
                  noteText = noteText.trim(),
                  updatedAtEpochMs = now,
                )
              }
              onSaveOverride(ov)
              onDismiss()
            },
            enabled = mode == 1 || noteText.isNotBlank(),
            style = MochiButtonStyle.Filled,
          ) {
            Text(if (mode == 0) "保存备注" else "应用调课")
          }
        }
      }
    }
  }
}
