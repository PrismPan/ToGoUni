package com.togouni.app.settings

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.togouni.app.ToGoUniApplication
import com.togouni.app.system.TguParcelNotificationListener
import com.togouni.core.data.backup.TguBackupPayload
import com.togouni.core.data.backup.TguEncryptedBackupCodec
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class RomGuidance(
  val familyLabel: String,
  val steps: List<String>,
)

private fun detectRomGuidance(): RomGuidance {
  val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
  return when {
    brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") -> RomGuidance(
      familyLabel = "小米 HyperOS / MIUI",
      steps = listOf(
        "应用信息 → 省电策略 → 选择「无限制」",
        "应用信息 → 自启动 → 允许 ToGoUni 后台自启动",
        "多任务界面长按卡片 → 点锁图标锁定后台（防止课前/洗衣倒计时被清理）",
      ),
    )
    brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") -> RomGuidance(
      familyLabel = "OPPO ColorOS / 一加 / 真我",
      steps = listOf(
        "应用详情 → 耗电管理 → 允许完全后台行为与自启动",
        "应用详情 → 通知管理 → 确认「课程提醒 / 考试提醒 / 快递取件」均开启横幅",
        "最近任务下拉卡片锁定 ToGoUni",
      ),
    )
    brand.contains("vivo") || brand.contains("iqoo") -> RomGuidance(
      familyLabel = "vivo OriginOS / iQOO",
      steps = listOf(
        "i 管家 → 应用管理 → 权限管理 → 自启动 → 允许 ToGoUni",
        "设置 → 电池 → 后台耗电管理 → ToGoUni 设为「允许后台高耗电」",
      ),
    )
    brand.contains("huawei") || brand.contains("honor") -> RomGuidance(
      familyLabel = "华为 HarmonyOS / 荣耀 MagicOS",
      steps = listOf(
        "设置 → 应用和服务 → 应用启动管理 → 关闭 ToGoUni 自动管理，改为手动允许「自启动 / 关联启动 / 后台活动」",
        "设置 → 电池 → 忽略电池优化中允许 ToGoUni",
      ),
    )
    else -> RomGuidance(
      familyLabel = "标准 Android (${Build.MANUFACTURER})",
      steps = listOf(
        "应用信息 → 电池 → 设为「不受限制」",
        "确认通知权限与精确闹钟权限均已放行，以保证课前提醒与倒计时准点送达",
      ),
    )
  }
}

@Composable
fun RomPermissionGuideSheetContent(
  onShowBanner: (String) -> Unit,
) {
  val context = LocalContext.current
  val semantic = MaterialTheme.tguSemanticColors
  var refreshNonce by remember { mutableIntStateOf(0) }
  val rom = remember { detectRomGuidance() }

  val notifOk = remember(refreshNonce) {
    NotificationManagerCompat.from(context).areNotificationsEnabled()
  }
  val exactAlarmOk = remember(refreshNonce) {
    val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    am?.canScheduleExactAlarms() ?: true
  }
  val batteryOk = remember(refreshNonce) {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
  }
  val parcelListenerOk = remember(refreshNonce) {
    TguParcelNotificationListener.isSystemAccessGranted(context)
  }

  LazyColumn(
    modifier = Modifier.fillMaxWidth(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "后台运行与权限自检",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "当前手机系统：${rom.familyLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledTonalButton(
          onClick = { refreshNonce++ },
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
          Text("重新检测")
        }
      }
    }

    item {
      PermissionCheckRowCard(
        icon = Icons.Rounded.NotificationsActive,
        title = "系统通知权限",
        subtitle = "课前提醒、双平台考试、电费预警、洗衣完成与快递到达提醒",
        granted = notifOk,
        actionLabel = "去开启",
        onAction = {
          val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
          }
          if (!launchSafeIntent(context, intent)) {
            openAppDetailsSettings(context)
          }
        },
      )
    }

    item {
      PermissionCheckRowCard(
        icon = Icons.Rounded.Alarm,
        title = "精确闹钟权限",
        subtitle = "保证课前 N 分钟与图书馆 15 分钟防违约提醒准点触发",
        granted = exactAlarmOk,
        actionLabel = "去授权",
        onAction = {
          val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
          }
          if (!launchSafeIntent(context, intent)) {
            openAppDetailsSettings(context)
          }
        },
      )
    }

    item {
      PermissionCheckRowCard(
        icon = Icons.Rounded.BatteryChargingFull,
        title = "允许后台无限制运行",
        subtitle = "防止锁屏后系统自动关闭应用，导致定时同步与洗衣提醒中断",
        granted = batteryOk,
        actionLabel = "去设置",
        onAction = {
          val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
          if (!launchSafeIntent(context, intent)) {
            openAppDetailsSettings(context)
          }
        },
      )
    }

    item {
      PermissionCheckRowCard(
        icon = Icons.Rounded.PhoneAndroid,
        title = "本机取件通知自动识别（可选）",
        subtitle = "仅在手机本地识别含取件码的快递通知，不读聊天记录、绝不上传",
        granted = parcelListenerOk,
        actionLabel = "去管理",
        optional = true,
        onAction = {
          if (!launchSafeIntent(context, TguParcelNotificationListener.createNotificationAccessSettingsIntent())) {
            onShowBanner("请在系统设置中搜索「通知使用权」手动开启")
          }
        },
      )
    }

    item {
      TguBentoCard(contentPadding = 16.dp) {
        Text(
          text = "${rom.familyLabel} 推荐后台设置步骤",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        rom.steps.forEachIndexed { idx, step ->
          Text(
            text = "${idx + 1}. $step",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (idx < rom.steps.lastIndex) Spacer(modifier = Modifier.height(4.dp))
        }
        Spacer(modifier = Modifier.height(12.dp))
        FilledTonalButton(
          onClick = { openAppDetailsSettings(context) },
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("打开系统「应用信息」页面")
        }
      }
    }

    item {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 16.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = semantic.success,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = "所有权限均按需申请，随时可在系统设置撤销，不影响基础离线查课与记码功能。",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun PermissionCheckRowCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  granted: Boolean,
  actionLabel: String,
  optional: Boolean = false,
  onAction: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val accent = if (granted) semantic.success else MaterialTheme.colorScheme.primary
  TguBentoCard(contentPadding = 14.dp) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier
          .width(3.5.dp)
          .fillMaxHeight()
          .clip(RoundedCornerShape(4.dp))
          .background(accent),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        Surface(
          shape = CircleShape,
          color = accent.copy(alpha = 0.14f),
          contentColor = accent,
          modifier = Modifier.size(34.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      if (granted) {
        TguStatusPill(label = "已就绪", dotColor = semantic.success)
      } else {
        FilledTonalButton(
          onClick = onAction,
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
          Text(actionLabel)
        }
      }
    }
  }
}

@Composable
fun EncryptedBackupSheetContent(
  onShowBanner: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val animatedDismiss = LocalTguSheetDismiss.current ?: onDismiss
  var password by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var feedback by remember { mutableStateOf<String?>(null) }

  val exportLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    busy = true
    feedback = null
    scope.launch {
      val result = withContext(Dispatchers.IO) {
        runCatching {
          val container = (context.applicationContext as ToGoUniApplication).container
          val prefs = container.preferencesStore.getCurrent()
          val overrides = container.repository.observeCourseOverrides().first()
          val pickups = container.repository.observeParcelPickupItems().first()
          val waybills = container.repository.observeParcelWaybills().first()
          val payload = TguBackupPayload(
            exportedAtEpochMs = System.currentTimeMillis(),
            themeModeKey = prefs.themeModeKey,
            layoutModeKey = prefs.layoutModeKey,
            visualPerformanceTierKey = prefs.visualPerformanceTierKey,
            timetableGridView = prefs.timetableGridView,
            weekOneMondayIso = prefs.weekOneMondayIso,
            jwxsDefaultFreeZone = prefs.jwxsDefaultFreeZone,
            chaoxingShowOverdueUnsubmitted = prefs.chaoxingShowOverdueUnsubmitted,
            payCodeAntiScreenshot = prefs.payCodeAntiScreenshot,
            classReminderEnabled = prefs.classReminderEnabled,
            classReminderMinutesBefore = prefs.classReminderMinutesBefore,
            examReminderEnabled = prefs.examReminderEnabled,
            examReminderMinutesBefore = prefs.examReminderMinutesBefore,
            electricityAlertEnabled = prefs.electricityAlertEnabled,
            electricityAlertThreshold = prefs.electricityAlertThreshold,
            ujingBalanceAlertEnabled = prefs.ujingBalanceAlertEnabled,
            ujingBalanceAlertThresholdYuan = prefs.ujingBalanceAlertThresholdYuan,
            chaoxingAlertEnabled = prefs.chaoxingAlertEnabled,
            backgroundSyncEnabled = prefs.backgroundSyncEnabled,
            backgroundSyncIntervalMinutes = prefs.backgroundSyncIntervalMinutes,
            todayWidgets = prefs.todayWidgets,
            courseOverrides = overrides,
            parcelPickups = pickups,
            parcelWaybills = waybills,
          )
          val bytes = TguEncryptedBackupCodec.encrypt(payload, password)
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
          } ?: error("无法打开目标文件写入流")
          Triple(overrides.size, pickups.size, waybills.size)
        }
      }
      busy = false
      result.onSuccess { (ov, pk, wb) ->
        onShowBanner("加密备份已导出（含 $ov 条课表微调、$pk 条取件记录、$wb 条运单）")
        animatedDismiss()
      }.onFailure { err ->
        feedback = err.message ?: "导出失败，请重试"
      }
    }
  }

  val importLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    busy = true
    feedback = null
    scope.launch {
      val result = withContext(Dispatchers.IO) {
        runCatching {
          val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取备份文件")
          val payload = TguEncryptedBackupCodec.decrypt(bytes, password)
          val container = (context.applicationContext as ToGoUniApplication).container
          val store = container.preferencesStore
          store.setThemeModeKey(payload.themeModeKey)
          store.setLayoutModeKey(payload.layoutModeKey)
          store.setVisualPerformanceTierKey(payload.visualPerformanceTierKey)
          store.setTimetableGridView(payload.timetableGridView)
          payload.weekOneMondayIso?.takeIf { it.isNotBlank() }?.let { store.setWeekOneMondayIso(it) }
          if (payload.jwxsDefaultFreeZone.isNotBlank()) {
            store.setJwxsDefaultFreeZone(payload.jwxsDefaultFreeZone)
          }
          store.setChaoxingShowOverdueUnsubmitted(payload.chaoxingShowOverdueUnsubmitted)
          store.setPayCodeAntiScreenshot(payload.payCodeAntiScreenshot)
          store.setClassReminder(payload.classReminderEnabled, payload.classReminderMinutesBefore)
          store.setExamReminder(payload.examReminderEnabled, payload.examReminderMinutesBefore)
          store.setElectricityAlert(payload.electricityAlertEnabled, payload.electricityAlertThreshold)
          store.setUjingBalanceAlert(payload.ujingBalanceAlertEnabled, payload.ujingBalanceAlertThresholdYuan)
          store.setChaoxingAlert(payload.chaoxingAlertEnabled)
          store.setBackgroundSync(payload.backgroundSyncEnabled, payload.backgroundSyncIntervalMinutes)
          if (payload.todayWidgets.isNotEmpty()) {
            store.saveTodayWidgets(payload.todayWidgets)
          }
          payload.courseOverrides.forEach { container.repository.saveCourseOverride(it) }
          container.repository.upsertParcelPickupItems(payload.parcelPickups)
          payload.parcelWaybills.forEach { container.repository.upsertParcelWaybill(it) }
          Triple(payload.courseOverrides.size, payload.parcelPickups.size, payload.parcelWaybills.size)
        }
      }
      busy = false
      result.onSuccess { (ov, pk, wb) ->
        onShowBanner("加密备份恢复完成（已同步偏好、$ov 条课表微调、$pk 条取件记录、$wb 条运单）")
        animatedDismiss()
      }.onFailure { err ->
        feedback = err.message ?: "恢复失败：请确认密码与备份文件有效"
      }
    }
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp)
      .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = "本机加密换机备份",
      style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
      color = MaterialTheme.colorScheme.onSurface,
    )
    TguBentoCard(
      containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
      contentPadding = 14.dp,
    ) {
      Row(verticalAlignment = Alignment.Top) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
          contentColor = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(32.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Shield,
              contentDescription = null,
              modifier = Modifier.size(17.dp),
            )
          }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "备份文件全程在手机本地高强度加密。仅包含主题外观、小组件布局、提醒设置、自定义课表微调与快递记录；严格排除所有账号密码、登录状态及指纹支付信息，换机更安心。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    OutlinedTextField(
      value = password,
      onValueChange = { password = it },
      label = { Text("备份加密 / 解密口令（至少 ${TguEncryptedBackupCodec.MIN_PASSWORD_LENGTH} 位）") },
      visualTransformation = PasswordVisualTransformation(),
      singleLine = true,
      enabled = !busy,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.fillMaxWidth(),
    )

    if (!feedback.isNullOrBlank()) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.WarningAmber,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = feedback.orEmpty(),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }

    val pwValid = password.length >= TguEncryptedBackupCodec.MIN_PASSWORD_LENGTH && !busy
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Button(
        enabled = pwValid,
        onClick = {
          val fileName = "ToGoUni-backup-${LocalDate.now()}.tgu.enc"
          exportLauncher.launch(fileName)
        },
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("加密导出")
      }
      FilledTonalButton(
        enabled = pwValid,
        onClick = { importLauncher.launch(arrayOf("*/*")) },
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("解密恢复")
      }
    }
  }
}

@Composable
fun OpenSourceAndPrivacySheetContent() {
  val context = LocalContext.current
  LazyColumn(
    modifier = Modifier.fillMaxWidth(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
          contentColor = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(34.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Gavel,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
          }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "开源致谢与隐私免责声明",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }

    item {
      TguBentoCard(contentPadding = 16.dp) {
        Text(
          text = "开源项目与许可协议",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "ToGoUni 基于 Apache License 2.0 协议开源，欢迎在 GitHub 查阅源码、提交问题反馈或参与共建。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        FilledTonalButton(
          onClick = {
            launchSafeIntent(
              context,
              Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/PrismPan/ToGoUni")),
            )
          },
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
          Text("访问 GitHub 仓库 (PrismPan/ToGoUni)")
        }
      }
    }

    item {
      TguBentoCard(contentPadding = 16.dp) {
        Text(
          text = "隐私与本地运行承诺",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "ToGoUni 是一款纯本地运行的校园工具，不设立任何第三方中转服务器。您的学号、登录状态、指纹支付信息与取件码均仅加密保存在手机本地；所有校园查询与操作均由您的手机直连学校及对应官方服务，保障隐私安全。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    item {
      TguBentoCard(contentPadding = 16.dp) {
        Text(
          text = "非官方工具免责声明",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "本应用为天津工业大学在校生开源共建的第三方学习与生活辅助工具，与天津工业大学官方、超星学习通、U 净、淘宝校园、拼多多及京东无任何官方隶属关系。选座、签到、交作业、缴费等主动操作均由您本人确认触发，请在使用前核对相关信息。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    item {
      TguBentoCard(contentPadding = 16.dp) {
        Text(
          text = "核心开源依赖与致谢",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        val notices = listOf(
          "Android Jetpack (Compose / Material 3 / Room / Glance / DataStore / WebKit) — Apache-2.0",
          "Kotlin & kotlinx.coroutines / kotlinx.serialization — Apache-2.0",
          "OkHttp (Square) — Apache-2.0",
          "Google Tink Crypto — Apache-2.0",
          "Haze (Chris Banes) — Apache-2.0",
          "ZXing & zxing-android-embedded — Apache-2.0",
          "Jsoup HTML Parser — MIT",
          "Alipay Android SDK — 第三方闭源支付组件（仅用于 U 净官方支付调起）",
          "参考致谢：Alansmaolt/SchedR、baijuqi/ujing-mini、xianhe51920/handycode",
        )
        notices.forEach { line ->
          Text(
            text = "• $line",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(3.dp))
        }
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

private fun launchSafeIntent(context: Context, intent: Intent): Boolean {
  return runCatching {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
  }.getOrDefault(false)
}

private fun openAppDetailsSettings(context: Context) {
  val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
    data = Uri.parse("package:${context.packageName}")
  }
  launchSafeIntent(context, intent)
}
