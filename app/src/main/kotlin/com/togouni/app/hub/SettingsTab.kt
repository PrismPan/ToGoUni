package com.togouni.app.hub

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.app.settings.EncryptedBackupSheetContent
import com.togouni.app.settings.OpenSourceAndPrivacySheetContent
import com.togouni.app.settings.RomPermissionGuideSheetContent
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.tguStaggeredReveal

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(
  state: TguHubUiState,
  currentColumns: Int,
  contentPadding: PaddingValues,
  onOpenPersonalization: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  onToggleChaoxingShowOverdue: (show: Boolean) -> Unit,
  onTogglePayCodeAntiScreenshot: (enabled: Boolean) -> Unit,
  onToggleDeveloperMode: (enabled: Boolean) -> Unit = {},
  onShowBanner: (String) -> Unit = {},
) {
  val context = LocalContext.current
  val appVersionLabel = remember(context) {
    val raw = runCatching {
      context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "Aries 1.02" }
    if (raw.firstOrNull()?.isDigit() == true) "v$raw" else raw
  }
  var versionTapCount by remember { mutableIntStateOf(0) }
  var lastVersionTapMs by remember { mutableLongStateOf(0L) }
  var showRomGuideSheet by remember { mutableStateOf(false) }
  var showEncryptedBackupSheet by remember { mutableStateOf(false) }
  var showOpenSourceSheet by remember { mutableStateOf(false) }
  var hasPlayedReveal by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) { hasPlayedReveal = true }
  val revealEnabled = !hasPlayedReveal

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Unified Personalization Center (Theme + Custom Wallpaper & Glass Blur)
    item {
      val hasWallpaper = !state.customWallpaperPath.isNullOrBlank()
      TguBentoCard(
        modifier = Modifier.tguStaggeredReveal(index = 0, enabled = revealEnabled),
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        onClick = onOpenPersonalization,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SettingsIconBadge(
              icon = Icons.Rounded.Palette,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "个性化设置",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
              )
              Text(
                text = "深浅色 · 性能档位 · 自定义壁纸与毛玻璃",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "进入个性化设置",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          TguStatusPill(
            label = state.themeMode.label,
            dotColor = MaterialTheme.colorScheme.primary,
          )
          TguStatusPill(
            label = state.visualPerformanceTier.label,
            dotColor = MaterialTheme.colorScheme.secondary,
          )
          TguStatusPill(
            label = if (hasWallpaper) "自定义壁纸" else "默认背景",
            dotColor = if (hasWallpaper) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
          )
        }
      }
    }

    // 2. Clean Notification & Background Sync Entry Card (matches Personalization card)
    item {
      val enabledCount = listOf(
        state.classReminderEnabled,
        state.examReminderEnabled,
        state.electricityAlertEnabled,
        state.ujingBalanceAlertEnabled,
        state.chaoxingAlertEnabled,
      ).count { it }
      val bgSyncLabel = if (state.backgroundSyncEnabled) {
        val interval = if (state.backgroundSyncIntervalMinutes >= 60) {
          "${state.backgroundSyncIntervalMinutes / 60} 小时"
        } else {
          "${state.backgroundSyncIntervalMinutes} 分钟"
        }
        "后台每 $interval"
      } else {
        "仅前台检测"
      }

      TguBentoCard(
        modifier = Modifier.tguStaggeredReveal(index = 1, enabled = revealEnabled),
        onClick = onOpenNotificationSettings,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SettingsIconBadge(
              icon = Icons.Rounded.NotificationsActive,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "通知与提醒",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "课程 · 考试 · 电费 · U 净 · 学习通与后台拉取",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "进入通知与提醒设置",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          TguStatusPill(
            label = if (enabledCount > 0) "已开 $enabledCount 项提醒" else "未开启提醒",
            dotColor = if (enabledCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
          )
          TguStatusPill(
            label = bgSyncLabel,
            dotColor = if (state.backgroundSyncEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
          )
        }
      }
    }

    // 4. Chaoxing Homework Display Preferences
    item {
      TguBentoCard(modifier = Modifier.tguStaggeredReveal(index = 2, enabled = revealEnabled)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          SettingsIconBadge(
            icon = Icons.AutoMirrored.Rounded.MenuBook,
            tint = MaterialTheme.colorScheme.secondary,
          )
          Spacer(modifier = Modifier.width(12.dp))
          Text(
            text = "学习通作业显示",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = "显示已截止且未提交的作业", style = MaterialTheme.typography.bodyLarge)
            Text(
              text = "关闭后，学习通待交作业列表将自动隐藏已过截止时间的未交作业",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          Switch(
            checked = state.chaoxingShowOverdueUnsubmitted,
            onCheckedChange = onToggleChaoxingShowOverdue,
          )
        }
      }
    }

    // 5. Privacy & Security
    item {
      TguBentoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          SettingsIconBadge(
            icon = Icons.Rounded.Security,
            tint = MaterialTheme.colorScheme.tertiary,
          )
          Spacer(modifier = Modifier.width(12.dp))
          Text(
            text = "隐私与安全",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = "付款码防截屏", style = MaterialTheme.typography.bodyLarge)
            Text(
              text = "开启后付款码页禁止截屏；投屏镜像或录屏时会显示黑屏",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          Switch(
            checked = state.payCodeAntiScreenshot,
            onCheckedChange = onTogglePayCodeAntiScreenshot,
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
          text = "所有数据仅在本地运行，账号凭据经系统级本机加密存储，不会上传至任何第三方服务器。",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    // 5.5. V2.0 Release Readiness: ROM Permission Guide & Encrypted Backup
    item {
      TguBentoCard(onClick = { showRomGuideSheet = true }) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            SettingsIconBadge(
              icon = Icons.Rounded.PhoneAndroid,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "后台运行与权限自检",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              )
              Text(
                text = "通知 · 准点提醒 · 省电白名单 · 后台运行指引",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "进入权限自检",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item {
      TguBentoCard(onClick = { showEncryptedBackupSheet = true }) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            SettingsIconBadge(
              icon = Icons.Rounded.Backup,
              tint = MaterialTheme.colorScheme.secondary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "本机加密换机备份",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              )
              Text(
                text = "加密导出与恢复外观、课表微调及快递记录（绝不含账号密码）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "进入加密备份",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // 6. About & Open-Source / Privacy Notices
    item {
      TguBentoCard(onClick = { showOpenSourceSheet = true }) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SettingsIconBadge(
              icon = Icons.Rounded.Info,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "ToGoUni (TGU)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "天津工业大学一站式智慧校园",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(10.dp))
          Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
              .clip(RoundedCornerShape(50))
              .clickable {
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
          ) {
            Text(
              text = appVersionLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Rounded.Gavel,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "点击查看开源许可、隐私承诺与免责声明",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
          )
        }
        if (state.developerModeEnabled) {
          Spacer(modifier = Modifier.height(8.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable { onToggleDeveloperMode(false) },
          ) {
            Text(
              text = "开发者调试模式已开启（已开放高级登录与连接检测）· 点击关闭",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
          }
        }
      }
    }
  }

  if (showRomGuideSheet) {
    TguModalBottomSheet(
      onDismissRequest = { showRomGuideSheet = false },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      RomPermissionGuideSheetContent(onShowBanner = onShowBanner)
    }
  }

  if (showEncryptedBackupSheet) {
    TguModalBottomSheet(
      onDismissRequest = { showEncryptedBackupSheet = false },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      EncryptedBackupSheetContent(
        onShowBanner = onShowBanner,
        onDismiss = { showEncryptedBackupSheet = false },
      )
    }
  }

  if (showOpenSourceSheet) {
    TguModalBottomSheet(
      onDismissRequest = { showOpenSourceSheet = false },
      heightMode = TguSheetHeightMode.STANDARD_HUB,
    ) {
      OpenSourceAndPrivacySheetContent()
    }
  }
}

@Composable
private fun SettingsIconBadge(
  icon: ImageVector,
  tint: Color,
) {
  Surface(
    shape = CircleShape,
    color = tint.copy(alpha = 0.14f),
    contentColor = tint,
    modifier = Modifier.size(36.dp),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}
