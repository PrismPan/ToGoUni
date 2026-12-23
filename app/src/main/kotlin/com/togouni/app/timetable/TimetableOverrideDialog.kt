package com.togouni.app.timetable

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.motion.tguStaggeredReveal
import com.togouni.core.model.CourseSession
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.JwxsCourseOverrideType
import java.util.UUID

private val OVERRIDE_DAY_SHORT = listOf("一", "二", "三", "四", "五", "六", "日")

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
  defaultWeek: Int,
  totalWeeks: Int,
  onDismiss: () -> Unit,
  onSaveOverride: (JwxsCourseOverride) -> Unit,
) {
  val view = LocalView.current
  var courseName by remember { mutableStateOf("") }
  var teacherName by remember { mutableStateOf("") }
  var location by remember { mutableStateOf("") }
  var dayOfWeek by remember { mutableIntStateOf(1) }
  var startPeriod by remember { mutableIntStateOf(1) }
  var periodSpan by remember { mutableIntStateOf(2) }
  var startWeekText by remember { mutableStateOf(defaultWeek.coerceAtLeast(1).toString()) }
  var endWeekText by remember { mutableStateOf(totalWeeks.coerceAtLeast(16).toString()) }
  var noteText by remember { mutableStateOf("") }
  val fieldShape = RoundedCornerShape(14.dp)

  TguModalBottomSheet(
    onDismissRequest = onDismiss,
    heightMode = TguSheetHeightMode.COMPACT_CONTENT,
  ) {
    val dismissAnimated = LocalTguSheetDismiss.current ?: onDismiss
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Unified Bento 2.0 Sheet Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.EventNote,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "添加本地自定义课程",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "仅保存在本机，刷新教务课表后自动保留",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = dismissAnimated) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "关闭",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Section 1: Basic Info
      TguBentoCard(
        contentPadding = 14.dp,
        modifier = Modifier.tguStaggeredReveal(index = 0),
      ) {
        Text(
          text = "课程信息",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
          value = courseName,
          onValueChange = { courseName = it },
          label = { Text("课程/日程名称 *") },
          singleLine = true,
          shape = fieldShape,
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = location,
            onValueChange = { location = it },
            label = { Text("地点/教室") },
            singleLine = true,
            shape = fieldShape,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = teacherName,
            onValueChange = { teacherName = it },
            label = { Text("教师/组织者") },
            singleLine = true,
            shape = fieldShape,
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Section 2: Schedule Grid (Zero horizontal overflow)
      TguBentoCard(
        contentPadding = 14.dp,
        modifier = Modifier.tguStaggeredReveal(index = 1),
      ) {
        Text(
          text = "上课时间",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text = "星期",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          OVERRIDE_DAY_SHORT.forEachIndexed { idx, label ->
            val dow = idx + 1
            BentoSelectPill(
              label = label,
              selected = dayOfWeek == dow,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                dayOfWeek = dow
              },
              modifier = Modifier.weight(1f),
            )
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = "起始节次",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(1, 3, 5, 7, 9).forEach { p ->
            BentoSelectPill(
              label = "第${p}节",
              selected = startPeriod == p,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                startPeriod = p
              },
              modifier = Modifier.weight(1f),
            )
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = "连堂节数",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(1, 2, 3, 4).forEach { span ->
            BentoSelectPill(
              label = "${span} 节",
              selected = periodSpan == span,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                periodSpan = span
              },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // Section 3: Week Range & Note
      TguBentoCard(
        contentPadding = 14.dp,
        modifier = Modifier.tguStaggeredReveal(index = 2),
      ) {
        Text(
          text = "周次范围与备注",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = startWeekText,
            onValueChange = { startWeekText = it.filter(Char::isDigit).take(2) },
            label = { Text("起始周") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = fieldShape,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = endWeekText,
            onValueChange = { endWeekText = it.filter(Char::isDigit).take(2) },
            label = { Text("结束周") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = fieldShape,
            modifier = Modifier.weight(1f),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
          value = noteText,
          onValueChange = { noteText = it },
          label = { Text("备注（可选）") },
          singleLine = true,
          shape = fieldShape,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      // Bottom Action Row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = dismissAnimated,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier
            .weight(0.38f)
            .height(48.dp),
        ) {
          Text("取消", maxLines = 1, softWrap = false)
        }
        Button(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
            dismissAnimated()
          },
          enabled = courseName.isNotBlank(),
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier
            .weight(0.62f)
            .height(48.dp),
        ) {
          Text("保存课程", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
      }
    }
  }
}

@Composable
fun TimetableCourseOverrideDialog(
  course: CourseSession,
  hasExistingOverrides: Boolean,
  onDismiss: () -> Unit,
  onSaveOverride: (JwxsCourseOverride) -> Unit,
  onDeleteOverride: (String) -> Unit,
  onRestoreOfficialCourse: (String) -> Unit,
) {
  val view = LocalView.current
  val isCustom = course.id.startsWith("custom_")
  var mode by remember { mutableIntStateOf(0) } // 0 = 备注, 1 = 调课
  var noteText by remember { mutableStateOf("") }
  var dayOfWeek by remember(course) { mutableIntStateOf(course.dayOfWeek.coerceIn(1, 7)) }
  var startPeriod by remember(course) { mutableIntStateOf(course.startPeriod.coerceIn(1, 10)) }
  var periodSpan by remember(course) { mutableIntStateOf(course.periodSpan.coerceIn(1, 4)) }
  var location by remember(course) { mutableStateOf(course.locationDisplay) }
  val fieldShape = RoundedCornerShape(14.dp)

  TguModalBottomSheet(
    onDismissRequest = onDismiss,
    heightMode = TguSheetHeightMode.COMPACT_CONTENT,
  ) {
    val dismissAnimated = LocalTguSheetDismiss.current ?: onDismiss
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Unified Bento 2.0 Sheet Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.EditCalendar,
              contentDescription = null,
              modifier = Modifier.size(20.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (isCustom) "管理自定义课程" else "本地课程覆盖",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = if (isCustom) course.courseName else "${course.courseName} · 随时可一键恢复官方课表",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = dismissAnimated) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "关闭",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (isCustom) {
        TguBentoCard(contentPadding = 14.dp) {
          Text(
            text = "这是一门本地自定义课程。移除后不会影响教务系统的官方课表数据。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        // Mode Switcher
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          BentoSelectPill(
            label = "添加备注",
            selected = mode == 0,
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              mode = 0
            },
            modifier = Modifier.weight(1f),
          )
          BentoSelectPill(
            label = "本地调课",
            selected = mode == 1,
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              mode = 1
            },
            modifier = Modifier.weight(1f),
          )
        }

        AnimatedContent(
          targetState = mode,
          transitionSpec = { TguMotion.hubCategoryTransition(forward = targetState >= initialState) },
          label = "course_override_mode",
        ) { activeMode ->
          if (activeMode == 0) {
            TguBentoCard(contentPadding = 14.dp) {
              OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text("课程备注（如 带实验报告 / 教室变动）") },
                singleLine = false,
                maxLines = 3,
                shape = fieldShape,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          } else {
            TguBentoCard(contentPadding = 14.dp) {
              Text(
                text = "调至星期",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                OVERRIDE_DAY_SHORT.forEachIndexed { idx, label ->
                  val dow = idx + 1
                  BentoSelectPill(
                    label = label,
                    selected = dayOfWeek == dow,
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      dayOfWeek = dow
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }

              Spacer(modifier = Modifier.height(12.dp))
              Text(
                text = "调至起始节次",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(listOf(1, 2, 3, 4, 5), listOf(6, 7, 8, 9)).forEach { rowPeriods ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    rowPeriods.forEach { p ->
                      BentoSelectPill(
                        label = "第${p}节",
                        selected = startPeriod == p,
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          startPeriod = p
                        },
                        modifier = Modifier.weight(1f),
                      )
                    }
                    repeat(5 - rowPeriods.size) {
                      Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }
              }

              Spacer(modifier = Modifier.height(12.dp))
              Text(
                text = "连堂节数",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                listOf(1, 2, 3, 4).forEach { span ->
                  BentoSelectPill(
                    label = "${span} 节",
                    selected = periodSpan == span,
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      periodSpan = span
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }

              Spacer(modifier = Modifier.height(12.dp))
              OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("新教室/地点") },
                singleLine = true,
                shape = fieldShape,
                modifier = Modifier.fillMaxWidth(),
              )
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text("调课说明（可选）") },
                singleLine = true,
                shape = fieldShape,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onSaveOverride(
                JwxsCourseOverride(
                  id = "hide_${course.id}",
                  targetCourseId = course.id,
                  overrideType = JwxsCourseOverrideType.HIDE,
                  courseName = course.courseName,
                  updatedAtEpochMs = System.currentTimeMillis(),
                ),
              )
              dismissAnimated()
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("隐藏此课", maxLines = 1, softWrap = false)
          }
          if (hasExistingOverrides) {
            OutlinedButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRestoreOfficialCourse(course.id)
                dismissAnimated()
              },
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("恢复官方", maxLines = 1, softWrap = false)
            }
          }
        }
      }

      // Bottom Action Row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = dismissAnimated,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier
            .weight(0.38f)
            .height(48.dp),
        ) {
          Text("取消", maxLines = 1, softWrap = false)
        }
        if (isCustom) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDeleteOverride(course.id.removePrefix("custom_"))
              dismissAnimated()
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError,
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
              .weight(0.62f)
              .height(48.dp),
          ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("删除自定义课程", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
        } else {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
              dismissAnimated()
            },
            enabled = mode == 1 || noteText.isNotBlank(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
              .weight(0.62f)
              .height(48.dp),
          ) {
            Text(
              text = if (mode == 0) "保存备注" else "应用调课",
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun BentoSelectPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bgColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.surfaceContainerHigh
    },
    animationSpec = TguMotion.effectsFast(),
    label = "bento_pill_bg",
  )
  val fgColor by animateColorAsState(
    targetValue = if (selected) {
      MaterialTheme.colorScheme.onPrimary
    } else {
      MaterialTheme.colorScheme.onSurface
    },
    animationSpec = TguMotion.effectsFast(),
    label = "bento_pill_fg",
  )
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = bgColor,
    contentColor = fgColor,
    border = if (selected) {
      null
    } else {
      BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    },
    modifier = modifier
      .height(36.dp)
      .clip(RoundedCornerShape(12.dp))
      .tguBounceClick(pressedScale = 0.94f, hapticEnabled = false, onClick = onClick),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        ),
        maxLines = 1,
        softWrap = false,
      )
    }
  }
}
