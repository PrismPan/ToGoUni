package com.togouni.app.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiListPickerRow
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.motion.TguMochiExpandable
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiSwitch

/**
 * Pure Mochi-native Notification & Background Sync settings rendered inside [TguMochiSheet].
 * Strictly keeps JWXS official exam alerts decoupled from Chaoxing alerts.
 */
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
  val classMinuteOptions = remember { listOf(10, 15, 20) }
  val classMinuteLabels = remember { persistentListOf("提前 10 分钟", "提前 15 分钟", "提前 20 分钟") }
  val examMinuteOptions = remember { listOf(120, 1440) }
  val examMinuteLabels = remember { persistentListOf("考前 2 小时", "考前 1 天") }
  val elecThresholdOptions = remember { listOf(10, 20, 30) }
  val elecThresholdLabels = remember { persistentListOf("低于 10 度", "低于 20 度", "低于 30 度") }
  val ujingThresholdOptions = remember { listOf(3, 5, 10) }
  val ujingThresholdLabels = remember { persistentListOf("低于 ¥3", "低于 ¥5", "低于 ¥10") }
  val syncIntervalOptions = remember { listOf(30, 60, 120) }
  val syncIntervalLabels = remember { persistentListOf("每 30 分钟", "每 1 小时", "每 2 小时") }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    TguMochiListSection(
      header = "课程与考试",
      footer = "教务考试通知仅服务教务官方考试安排，与学习通线上考试通知彼此独立。",
    ) {
      TguMochiListRow(
        title = "课程通知",
        subtitle = "课前准时提醒上课与教室",
        trailing = {
          MochiSwitch(
            checked = state.classReminderEnabled,
            onCheckedChange = { onToggleReminder(it, state.classReminderMinutesBefore) },
          )
        },
      )
      TguMochiExpandable(visible = state.classReminderEnabled, label = "notif_class_picker") {
        TguMochiListPickerRow(
          title = "课前提醒时机",
          options = classMinuteLabels,
          selectedIndex = classMinuteOptions.indexOf(state.classReminderMinutesBefore).coerceAtLeast(0),
          onSelect = { idx -> onToggleReminder(true, classMinuteOptions[idx]) },
        )
      }

      TguMochiListRow(
        title = "教务考试通知",
        subtitle = if (state.savedJwxsExams.isNotEmpty()) {
          "已缓存 ${state.savedJwxsExams.size} 场教务正式考试"
        } else {
          "教务系统正式考试考前提醒"
        },
        trailing = {
          MochiSwitch(
            checked = state.examReminderEnabled,
            onCheckedChange = { onToggleExamReminder(it, state.examReminderMinutesBefore) },
          )
        },
      )
      TguMochiExpandable(visible = state.examReminderEnabled, label = "notif_exam_picker") {
        TguMochiListPickerRow(
          title = "考前提醒时机",
          options = examMinuteLabels,
          selectedIndex = examMinuteOptions.indexOf(state.examReminderMinutesBefore).coerceAtLeast(0),
          onSelect = { idx -> onToggleExamReminder(true, examMinuteOptions[idx]) },
        )
      }
    }

    TguMochiListSection(
      header = "生活与学习通",
      footer = "所有预警均在本机判断并发送本地通知。",
    ) {
      TguMochiListRow(
        title = "宿舍电费预警",
        subtitle = "剩余电量低于阈值时提醒充值",
        trailing = {
          MochiSwitch(
            checked = state.electricityAlertEnabled,
            onCheckedChange = { onToggleElectricityAlert(it, state.electricityAlertThreshold) },
          )
        },
      )
      TguMochiExpandable(visible = state.electricityAlertEnabled, label = "notif_elec_picker") {
        TguMochiListPickerRow(
          title = "电费预警阈值",
          options = elecThresholdLabels,
          selectedIndex = elecThresholdOptions.indexOf(state.electricityAlertThreshold).coerceAtLeast(0),
          onSelect = { idx -> onToggleElectricityAlert(true, elecThresholdOptions[idx]) },
        )
      }

      TguMochiListRow(
        title = "U 净低余额预警",
        subtitle = "小票余额偏低时提醒（洗完倒计时常驻）",
        trailing = {
          MochiSwitch(
            checked = state.ujingBalanceAlertEnabled,
            onCheckedChange = { onToggleUjingBalanceAlert(it, state.ujingBalanceAlertThresholdYuan) },
          )
        },
      )
      TguMochiExpandable(visible = state.ujingBalanceAlertEnabled, label = "notif_ujing_picker") {
        TguMochiListPickerRow(
          title = "余额预警阈值",
          options = ujingThresholdLabels,
          selectedIndex = ujingThresholdOptions.indexOf(state.ujingBalanceAlertThresholdYuan).coerceAtLeast(0),
          onSelect = { idx -> onToggleUjingBalanceAlert(true, ujingThresholdOptions[idx]) },
        )
      }

      TguMochiListRow(
        title = "学习通提醒",
        subtitle = "签到、临近截止作业与学习通考试通知",
        trailing = {
          MochiSwitch(
            checked = state.chaoxingAlertEnabled,
            onCheckedChange = onToggleChaoxingAlert,
          )
        },
      )
    }

    TguMochiListSection(
      header = "后台自动检测",
      footer = if (state.backgroundSyncEnabled) {
        "联网时按周期静默检查电费、U 净、学习通与考试。"
      } else {
        "关闭时仅在打开应用或手动刷新时检测。"
      },
    ) {
      TguMochiListRow(
        title = "后台定时拉取",
        trailing = {
          MochiSwitch(
            checked = state.backgroundSyncEnabled,
            onCheckedChange = { onToggleBackgroundSync(it, state.backgroundSyncIntervalMinutes) },
          )
        },
      )
      TguMochiExpandable(visible = state.backgroundSyncEnabled, label = "notif_bg_sync_picker") {
        TguMochiListPickerRow(
          title = "拉取周期",
          options = syncIntervalLabels,
          selectedIndex = syncIntervalOptions.indexOf(state.backgroundSyncIntervalMinutes).coerceAtLeast(0),
          onSelect = { idx -> onToggleBackgroundSync(true, syncIntervalOptions[idx]) },
        )
      }
    }
  }
}
