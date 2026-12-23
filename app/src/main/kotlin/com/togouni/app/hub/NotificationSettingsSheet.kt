package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.motion.TguMotion

/**
 * Dedicated grouped Notification & Background Sync sheet matching [PersonalizationSheetContent]'s
 * clean visual hierarchy so SettingsTab stays uncluttered and scannable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationSettingsSheetContent(
  state: TguHubUiState,
  onToggleReminder: (enabled: Boolean, minutesBefore: Int) -> Unit,
  onToggleExamReminder: (enabled: Boolean, minutesBefore: Int) -> Unit,
  onToggleElectricityAlert: (enabled: Boolean, threshold: Int) -> Unit,
  onToggleUjingBalanceAlert: (enabled: Boolean, thresholdYuan: Int) -> Unit,
  onToggleChaoxingAlert: (enabled: Boolean) -> Unit,
  onToggleBackgroundSync: (enabled: Boolean, intervalMinutes: Int) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "通知与提醒",
          style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "按需开启本地提醒，所有检测均在设备本机完成",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    // Group 1: Categorized Local Reminders
    item {
      TguBentoCard(contentPadding = 16.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = "分类提醒",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
          )
          Spacer(modifier = Modifier.height(10.dp))

          // 1. Course Reminder
          CompactNotificationRow(
            icon = Icons.Rounded.Schedule,
            title = "课程通知",
            subtitle = "课前准时提醒上课与教室",
            checked = state.classReminderEnabled,
            onCheckedChange = { onToggleReminder(it, state.classReminderMinutesBefore) },
            optionsVisible = state.classReminderEnabled,
          ) {
            listOf(10, 15, 20).forEach { mins ->
              NotificationOptionPill(
                label = "提前 $mins 分钟",
                selected = state.classReminderMinutesBefore == mins,
                onClick = { onToggleReminder(true, mins) },
              )
            }
          }

          SheetRowDivider()

          // 2. JWXS Official Exam Reminder (strictly decoupled from Chaoxing alerts)
          CompactNotificationRow(
            icon = Icons.AutoMirrored.Rounded.EventNote,
            title = "教务考试通知",
            subtitle = if (state.savedJwxsExams.isNotEmpty()) {
              "教务官方考试安排 · 已缓存 ${state.savedJwxsExams.size} 场"
            } else {
              "教务系统正式考试考前提醒"
            },
            checked = state.examReminderEnabled,
            onCheckedChange = { onToggleExamReminder(it, state.examReminderMinutesBefore) },
            optionsVisible = state.examReminderEnabled,
          ) {
            listOf(120 to "考前 2 小时", 1440 to "考前 1 天").forEach { (mins, label) ->
              NotificationOptionPill(
                label = label,
                selected = state.examReminderMinutesBefore == mins,
                onClick = { onToggleExamReminder(true, mins) },
              )
            }
          }

          SheetRowDivider()

          // 3. Dorm Electricity Low-Balance Alert
          CompactNotificationRow(
            icon = Icons.Rounded.Bolt,
            title = "电费预警",
            subtitle = "剩余电量低于阈值时提醒充值",
            checked = state.electricityAlertEnabled,
            onCheckedChange = { onToggleElectricityAlert(it, state.electricityAlertThreshold) },
            optionsVisible = state.electricityAlertEnabled,
          ) {
            listOf(10, 20, 30).forEach { threshold ->
              NotificationOptionPill(
                label = "低于 $threshold 度",
                selected = state.electricityAlertThreshold == threshold,
                onClick = { onToggleElectricityAlert(true, threshold) },
              )
            }
          }

          SheetRowDivider()

          // 4. Ujing Low-Balance Alert
          CompactNotificationRow(
            icon = Icons.Rounded.LocalLaundryService,
            title = "U 净低余额",
            subtitle = "小票余额偏低时提醒（洗完倒计时常驻）",
            checked = state.ujingBalanceAlertEnabled,
            onCheckedChange = { onToggleUjingBalanceAlert(it, state.ujingBalanceAlertThresholdYuan) },
            optionsVisible = state.ujingBalanceAlertEnabled,
          ) {
            listOf(3, 5, 10).forEach { yuan ->
              NotificationOptionPill(
                label = "低于 ¥$yuan",
                selected = state.ujingBalanceAlertThresholdYuan == yuan,
                onClick = { onToggleUjingBalanceAlert(true, yuan) },
              )
            }
          }

          SheetRowDivider()

          // 5. Chaoxing Sign-in, Approaching DDL & Chaoxing Exam Notices
          CompactNotificationRow(
            icon = Icons.AutoMirrored.Rounded.MenuBook,
            title = "学习通提醒",
            subtitle = "签到、临近截止作业与学习通考试通知",
            checked = state.chaoxingAlertEnabled,
            onCheckedChange = onToggleChaoxingAlert,
            optionsVisible = false,
          )
        }
      }
    }

    // Group 2: Background Periodic Fetch (separated cleanly from alert rules)
    item {
      TguBentoCard(contentPadding = 16.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = "后台自动检测",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.secondary,
          )
          Spacer(modifier = Modifier.height(10.dp))

          CompactNotificationRow(
            icon = Icons.Rounded.Sync,
            title = "后台定时拉取",
            subtitle = if (state.backgroundSyncEnabled) {
              "联网时按周期静默检查电费、U 净、学习通与考试"
            } else {
              "关闭时仅在打开应用或手动刷新时检测"
            },
            checked = state.backgroundSyncEnabled,
            onCheckedChange = { onToggleBackgroundSync(it, state.backgroundSyncIntervalMinutes) },
            optionsVisible = state.backgroundSyncEnabled,
          ) {
            listOf(30 to "每 30 分钟", 60 to "每 1 小时", 120 to "每 2 小时").forEach { (mins, label) ->
              NotificationOptionPill(
                label = label,
                selected = state.backgroundSyncIntervalMinutes == mins,
                onClick = { onToggleBackgroundSync(true, mins) },
              )
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(20.dp)) }
  }
}

@Composable
private fun SheetRowDivider() {
  HorizontalDivider(
    modifier = Modifier.padding(vertical = 10.dp),
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactNotificationRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  optionsVisible: Boolean,
  optionsContent: (@Composable () -> Unit)? = null,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val iconTint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        Surface(
          shape = CircleShape,
          color = if (checked) iconTint.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = iconTint,
          modifier = Modifier.size(32.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(modifier = Modifier.width(12.dp))
      Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
      )
    }
    if (optionsContent != null) {
      AnimatedVisibility(
        visible = optionsVisible,
        enter = TguMotion.expandableEnter(),
        exit = TguMotion.expandableExit(),
      ) {
        FlowRow(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 44.dp, top = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          optionsContent()
        }
      }
    }
  }
}

@Composable
private fun NotificationOptionPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  val view = LocalView.current
  Surface(
    shape = CircleShape,
    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier
      .clip(CircleShape)
      .clickable {
        if (!selected) {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          onClick()
        }
      },
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
      ),
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
    )
  }
}
