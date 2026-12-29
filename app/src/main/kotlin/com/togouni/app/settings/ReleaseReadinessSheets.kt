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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.togouni.app.ToGoUniApplication
import com.togouni.app.system.TguParcelNotificationListener
import com.togouni.core.data.backup.TguBackupPayload
import com.togouni.core.data.backup.TguEncryptedBackupCodec
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.theme.tguSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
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
        "多任务界面长按卡片 → 点击锁定后台，防止课前与洗衣倒计时被清理",
      ),
    )
    brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") -> RomGuidance(
      familyLabel = "OPPO ColorOS / 一加 / 真我",
      steps = listOf(
        "应用详情 → 耗电管理 → 允许完全后台行为与自启动",
        "应用详情 → 通知管理 → 确认课程、考试与快递取件通道开启横幅",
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
        "设置 → 应用和服务 → 应用启动管理 → 关闭自动管理，手动允许自启动与后台活动",
        "设置 → 电池 → 忽略电池优化中允许 ToGoUni",
      ),
    )
    else -> RomGuidance(
      familyLabel = "标准 Android (${Build.MANUFACTURER})",
      steps = listOf(
        "应用信息 → 电池 → 设为「不受限制」",
        "确认通知权限与精确闹钟权限均已放行，保证提醒准点送达",
      ),
    )
  }
}

@Composable
fun RomPermissionGuideSheetContent(
  onShowBanner: (String) -> Unit,
) {
  val context = LocalContext.current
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

  val semantic = MochiTheme.tguSemanticColors
  val colors = MochiTheme.colorScheme

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    TguMochiListSection(
      header = "系统权限状态",
      footer = "当前手机系统：${rom.familyLabel}。点击任意项前往系统设置，返回后点击重新检测刷新状态。",
    ) {
      TguMochiListRow(
        title = "系统通知权限",
        subtitle = "课前、考试、电费预警、洗衣与快递提醒",
        status = {
          TguMochiStatusChip(
            text = if (notifOk) "已就绪" else "去开启",
            tone = if (notifOk) TguMochiTone.SUCCESS else TguMochiTone.WARNING,
          )
        },
        chevron = !notifOk,
        onClick = {
          val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
          }
          if (!launchSafeIntent(context, intent)) openAppDetailsSettings(context)
        },
      )
      TguMochiListRow(
        title = "精确闹钟权限",
        subtitle = "保证课前提醒与图书馆防违约倒计时准点触发",
        status = {
          TguMochiStatusChip(
            text = if (exactAlarmOk) "已就绪" else "去授权",
            tone = if (exactAlarmOk) TguMochiTone.SUCCESS else TguMochiTone.WARNING,
          )
        },
        chevron = !exactAlarmOk,
        onClick = {
          val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
          }
          if (!launchSafeIntent(context, intent)) openAppDetailsSettings(context)
        },
      )
      TguMochiListRow(
        title = "后台无限制运行",
        subtitle = "防止锁屏后系统回收定时同步与洗衣提醒",
        status = {
          TguMochiStatusChip(
            text = if (batteryOk) "已就绪" else "去设置",
            tone = if (batteryOk) TguMochiTone.SUCCESS else TguMochiTone.WARNING,
          )
        },
        chevron = !batteryOk,
        onClick = {
          val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
          if (!launchSafeIntent(context, intent)) openAppDetailsSettings(context)
        },
      )
      TguMochiListRow(
        title = "本机取件通知识别",
        subtitle = "可选，仅在本地识别快递取件码通知",
        status = {
          TguMochiStatusChip(
            text = if (parcelListenerOk) "已开启" else "去管理",
            tone = if (parcelListenerOk) TguMochiTone.SUCCESS else TguMochiTone.NEUTRAL,
          )
        },
        chevron = true,
        onClick = {
          if (!launchSafeIntent(context, TguParcelNotificationListener.createNotificationAccessSettingsIntent())) {
            onShowBanner("请在系统设置中搜索「通知使用权」手动开启")
          }
        },
      )
    }

    TguMochiListSection(header = "系统保活步骤") {
      rom.steps.forEachIndexed { idx, step ->
        TguMochiListRow(
          title = "步骤 ${idx + 1}",
          subtitle = step,
        )
      }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
      MochiButton(
        onClick = { refreshNonce++ },
        style = MochiButtonStyle.Tonal,
      ) {
        Text("重新检测")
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
            pureBlackDark = prefs.pureBlackDark,
            fontFamilyKey = prefs.fontFamilyKey,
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
            todayQuickActions = prefs.todayQuickActions,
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
        onShowBanner("加密备份已导出（含 $ov 条课表微调，$pk 条取件记录，$wb 条运单）")
        onDismiss()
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
          store.setPureBlackDark(payload.pureBlackDark)
          store.setFontFamilyKey(payload.fontFamilyKey)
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
          if (payload.todayQuickActions.isNotEmpty()) {
            store.saveTodayQuickActions(payload.todayQuickActions)
          }
          payload.courseOverrides.forEach { container.repository.saveCourseOverride(it) }
          container.repository.upsertParcelPickupItems(payload.parcelPickups)
          payload.parcelWaybills.forEach { container.repository.upsertParcelWaybill(it) }
          Triple(payload.courseOverrides.size, payload.parcelPickups.size, payload.parcelWaybills.size)
        }
      }
      busy = false
      result.onSuccess { (ov, pk, wb) ->
        onShowBanner("加密备份恢复完成（已同步偏好，$ov 条课表微调，$pk 条取件记录，$wb 条运单）")
        onDismiss()
      }.onFailure { err ->
        feedback = err.message ?: "恢复失败：请确认密码与备份文件有效"
      }
    }
  }

  val pwValid = password.length >= TguEncryptedBackupCodec.MIN_PASSWORD_LENGTH && !busy

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Text(
      text = "备份文件在本机使用 AES-256-GCM 加密。仅包含外观偏好、主页摘要顺序、提醒设置、课表微调与快递记录，严格排除账号密码、Cookie、令牌与指纹支付密钥。",
      style = MochiTheme.textStyles.subhead,
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )

    MochiTextField(
      value = password,
      onValueChange = { password = it },
      placeholder = "输入至少 ${TguEncryptedBackupCodec.MIN_PASSWORD_LENGTH} 位加解密口令",
      secure = true,
      enabled = !busy,
      error = feedback,
    )

    MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
      MochiButton(
        onClick = {
          val fileName = "ToGoUni-backup-${LocalDate.now()}.tgu.enc"
          exportLauncher.launch(fileName)
        },
        enabled = pwValid,
        style = MochiButtonStyle.Filled,
        modifier = Modifier.weight(1f),
      ) {
        Text("加密导出", maxLines = 1, softWrap = false)
      }
      MochiButton(
        onClick = { importLauncher.launch(arrayOf("*/*")) },
        enabled = pwValid,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.weight(1f),
      ) {
        Text("解密恢复", maxLines = 1, softWrap = false)
      }
    }
  }
}

@Composable
fun OpenSourceAndPrivacySheetContent() {
  val context = LocalContext.current
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    TguMochiListSection(
      header = "开源项目",
      footer = "ToGoUni 基于 Apache License 2.0 协议开源，欢迎在 GitHub 查阅源码、提交问题反馈或参与共建。",
    ) {
      TguMochiListRow(
        title = "GitHub 仓库",
        value = "PrismPan/ToGoUni",
        chevron = true,
        onClick = {
          launchSafeIntent(
            context,
            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/PrismPan/ToGoUni")),
          )
        },
      )
    }

    TguMochiListSection(header = "隐私与免责声明") {
      TguMochiListRow(
        title = "纯本地运行承诺",
        subtitle = "不设第三方中转服务器，凭据与取件码均在手机本机加密保存，直连官方服务。",
      )
      TguMochiListRow(
        title = "非官方工具声明",
        subtitle = "由天工大在校生开源共建，与学校官方、学习通、U 净及各电商平台无隶属关系，所有主动操作均由您确认触发。",
      )
    }

    TguMochiListSection(
      header = "核心开源依赖与致谢",
      footer = "参考致谢：Alansmaolt/SchedR、baijuqi/ujing-mini、xianhe51920/handycode。",
    ) {
      val notices = listOf(
        "Mochi Compose 与 Lucide Icons" to "Apache-2.0 / ISC",
        "Google Sans 字体（googlefonts/googlesans）" to "SIL OFL 1.1",
        "Android Jetpack (Compose / Room / Glance / DataStore / WebKit)" to "Apache-2.0",
        "Kotlin 与 kotlinx.coroutines / serialization / immutable" to "Apache-2.0",
        "OkHttp (Square)" to "Apache-2.0",
        "Google Tink Crypto" to "Apache-2.0",
        "ZXing Core" to "Apache-2.0",
        "Jsoup HTML Parser" to "MIT",
        "Alipay Android SDK" to "第三方闭源（仅 U 净支付）",
      )
      notices.forEach { (name, license) ->
        TguMochiListRow(title = name, value = license)
      }
    }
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
