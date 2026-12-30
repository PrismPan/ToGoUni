package com.togouni.app.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.togouni.app.settings.EncryptedBackupSheetContent
import com.togouni.app.settings.OpenSourceAndPrivacySheetContent
import com.togouni.app.settings.RomPermissionGuideSheetContent
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguTabReselectHandler
import com.togouni.core.designsystem.motion.TguMochiExpandable
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults

/**
 * Pure Mochi-native Settings tab following Mochi's in-app settings discipline:
 * plain-text [MochiListSection] & [MochiListRow] without rainbow icon tiles,
 * keeping complex editors cleanly tucked into dedicated [TguMochiSheet] panels.
 */
@Composable
fun SettingsTab(
  state: TguHubUiState,
  currentColumns: Int,
  contentPadding: PaddingValues,
  onOpenPersonalization: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  onToggleChaoxingShowOverdue: (Boolean) -> Unit,
  onTogglePayCodeAntiScreenshot: (Boolean) -> Unit,
  onToggleDeveloperMode: (Boolean) -> Unit = {},
  onShowBanner: (String) -> Unit = {},
) {
  val context = LocalContext.current
  val listState = rememberLazyListState()
  TguTabReselectHandler { listState.animateScrollToItem(0) }
  val appVersionLabel = remember(context) {
    val raw = runCatching {
      context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Aries 2.02"
    if (raw.firstOrNull()?.isDigit() == true) "v$raw" else raw
  }
  var versionTapCount by remember { mutableIntStateOf(0) }
  var lastVersionTapMs by remember { mutableLongStateOf(0L) }
  val sheetController = remember { SettingsSheetController() }

  val enabledAlertCount = listOf(
    state.classReminderEnabled,
    state.examReminderEnabled,
    state.electricityAlertEnabled,
    state.ujingBalanceAlertEnabled,
    state.chaoxingAlertEnabled,
  ).count { it }

  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(24.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    item(key = "appearance_and_alerts") {
      TguMochiListSection(header = "外观与提醒") {
        TguMochiListRow(
          title = "外观与性能",
          subtitle = "${state.themeMode.label} · ${state.visualPerformanceTier.label}",
          value = if (state.pureBlackDark) "纯黑深色" else null,
          chevron = true,
          onClick = onOpenPersonalization,
        )
        TguMochiListRow(
          title = "通知与提醒",
          subtitle = if (state.backgroundSyncEnabled) "已开启后台定时检测" else "仅前台手动刷新",
          value = if (enabledAlertCount > 0) "已开 $enabledAlertCount 项" else "未开启",
          chevron = true,
          onClick = onOpenNotificationSettings,
        )
      }
    }

    item(key = "preferences_and_privacy") {
      TguMochiListSection(
        header = "显示与隐私",
        footer = "所有数据仅在本机加密保存与运行，不会上传至任何第三方服务器。",
      ) {
        TguMochiListRow(
          title = "显示已截止未交作业",
          subtitle = "关闭后学习通待办自动隐藏逾期未交作业",
          trailing = {
            MochiSwitch(
              checked = state.chaoxingShowOverdueUnsubmitted,
              onCheckedChange = onToggleChaoxingShowOverdue,
            )
          },
        )
        TguMochiListRow(
          title = "付款码防截屏",
          subtitle = "开启后付款码页禁止截屏，投屏或录屏显示黑屏",
          trailing = {
            MochiSwitch(
              checked = state.payCodeAntiScreenshot,
              onCheckedChange = onTogglePayCodeAntiScreenshot,
            )
          },
        )
      }
    }

    item(key = "device_and_backup") {
      TguMochiListSection(header = "设备与换机") {
        TguMochiListRow(
          title = "后台运行与权限自检",
          chevron = true,
          onClick = { sheetController.showRomGuideSheet = true },
        )
        TguMochiListRow(
          title = "本机加密换机备份",
          value = "AES-256",
          chevron = true,
          onClick = { sheetController.showEncryptedBackupSheet = true },
        )
      }
    }

    item(key = "about") {
      TguMochiListSection(
        header = "关于 ToGoUni",
        footer = "天津工业大学开源校园工具，所有个人凭据与数据仅保存在本机。",
      ) {
        TguMochiListRow(
          title = "版本",
          value = appVersionLabel,
          onClick = {
            val now = System.currentTimeMillis()
            val nextCount = if (now - lastVersionTapMs <= 3_000L) versionTapCount + 1 else 1
            lastVersionTapMs = now
            if (nextCount >= 7) {
              versionTapCount = 0
              onToggleDeveloperMode(!state.developerModeEnabled)
            } else {
              versionTapCount = nextCount
              if (nextCount >= 4) {
                val remaining = 7 - nextCount
                val action = if (state.developerModeEnabled) "关闭" else "开启"
                onShowBanner("再点击 $remaining 次${action}开发者调试模式")
              }
            }
          },
        )
        TguMochiListRow(
          title = "开源许可与隐私承诺",
          chevron = true,
          onClick = { sheetController.showOpenSourceSheet = true },
        )
        TguMochiExpandable(
          visible = state.developerModeEnabled,
          label = "settings_dev_mode_row",
        ) {
          TguMochiListRow(
            title = "开发者调试模式",
            subtitle = "已开放高级登录与连接检测",
            trailing = {
              MochiSwitch(
                checked = true,
                onCheckedChange = { enabled -> if (!enabled) onToggleDeveloperMode(false) },
              )
            },
          )
        }
      }
    }
  }

  SettingsSheetHost(
    controller = sheetController,
    onShowBanner = onShowBanner,
  )
}

@Stable
private class SettingsSheetController {
  var showRomGuideSheet by mutableStateOf(false)
  var showEncryptedBackupSheet by mutableStateOf(false)
  var showOpenSourceSheet by mutableStateOf(false)
}

@Composable
private fun SettingsSheetHost(
  controller: SettingsSheetController,
  onShowBanner: (String) -> Unit,
) {
  TguMochiSheet(
    visible = controller.showRomGuideSheet,
    title = "后台运行与权限自检",
    onDismiss = { controller.showRomGuideSheet = false },
  ) {
    RomPermissionGuideSheetContent(onShowBanner = onShowBanner)
  }

  TguMochiSheet(
    visible = controller.showEncryptedBackupSheet,
    title = "本机加密换机备份",
    onDismiss = { controller.showEncryptedBackupSheet = false },
  ) {
    EncryptedBackupSheetContent(
      onShowBanner = onShowBanner,
      onDismiss = { controller.showEncryptedBackupSheet = false },
    )
  }

  TguMochiSheet(
    visible = controller.showOpenSourceSheet,
    title = "开源许可与隐私承诺",
    onDismiss = { controller.showOpenSourceSheet = false },
  ) {
    OpenSourceAndPrivacySheetContent()
  }
}
