package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingSignInDetail
import com.togouni.core.model.ChaoxingSignInType
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Tab 3: 实时课堂签到 (Unboxed Hero Stage + Ongoing Focus + Recent 3-Day History)
// ============================================================================

private const val RECENT_SIGN_IN_WINDOW_MS = 3L * 86_400_000L

@Composable
internal fun ChaoxingSignInTab(
  expansion: ChaoxingExpansionState,
  bottomContentPadding: Dp,
  actions: TguChaoxingActions,
  onRequestCodeSignIn: (ChaoxingSignInActivity) -> Unit,
) {
  val view = LocalView.current
  var onlyMissedRecent by rememberSaveable { mutableStateOf(false) }
  var inspectedSignInId by rememberSaveable { mutableStateOf<String?>(null) }
  var inspectedFallback by remember { mutableStateOf<ChaoxingSignInActivity?>(null) }

  LaunchedEffect(Unit) {
    if (expansion.signInActivities.isEmpty() && !expansion.signInLoading) {
      actions.onRefreshSignIns()
    }
  }

  val nowMs = remember(expansion.signInActivities) { System.currentTimeMillis() }
  val recentCutoffMs = nowMs - RECENT_SIGN_IN_WINDOW_MS

  val ongoing = remember(expansion.signInActivities, nowMs) {
    expansion.signInActivities
      .filter { it.isOngoing }
      .sortedWith(
        compareByDescending<ChaoxingSignInActivity> { it.effectiveEpochMs(nowMs) ?: 0L }
          .thenByDescending { it.activeId.toLongOrNull() ?: 0L },
      )
  }

  val recentEnded = remember(expansion.signInActivities, nowMs, recentCutoffMs) {
    expansion.signInActivities
      .filter { act ->
        if (act.isOngoing) return@filter false
        val ts = act.effectiveEpochMs(nowMs)
        ts != null && ts >= recentCutoffMs
      }
      .sortedWith(
        compareByDescending<ChaoxingSignInActivity> { it.effectiveEpochMs(nowMs) ?: 0L }
          .thenByDescending { it.activeId.toLongOrNull() ?: 0L },
      )
  }

  val recentSignedCount = remember(recentEnded) { recentEnded.count { it.isSigned } }
  val recentMissedCount = remember(recentEnded) { recentEnded.count { it.isMissed } }
  val displayedRecent = remember(recentEnded, onlyMissedRecent) {
    if (onlyMissedRecent && recentMissedCount > 0) recentEnded.filter { it.isMissed } else recentEnded
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding + 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // 1. Live Classroom Sign-In Hero Stage
    item(key = "signin_hero_stage") {
      val hasOngoing = ongoing.isNotEmpty()
      val recencySummary = if (recentEnded.isNotEmpty()) {
        when {
          recentSignedCount > 0 || recentMissedCount > 0 -> buildString {
            append("近 3 天已签 $recentSignedCount 次")
            if (recentMissedCount > 0) append(" · 未签 $recentMissedCount 次")
          }
          else -> "近 3 天共 ${recentEnded.size} 条签到记录"
        }
      } else {
        null
      }

      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (expansion.signInLoading) {
          MochiWavyProgressBar(
            progress = null,
            active = true,
            strokeWidth = 2.dp,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        TguMochiHeroStage(
          eyebrow = if (hasOngoing) "进行中 · ${ongoing.size} 项" else "纯手动合规",
          eyebrowTone = if (hasOngoing) TguMochiTone.PRIMARY else TguMochiTone.NEUTRAL,
          headline = if (hasOngoing) "${ongoing.size} 项签到中" else "暂无进行中",
          subtitle = if (hasOngoing) "请及时手动完成课堂签到" else "老师发起后刷新或扫描大屏二维码",
          meta = recencySummary,
          actions = {
            MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onRequestQrSignIn(null)
                },
                enabled = expansion.signInBusyActiveId == null,
                modifier = Modifier.weight(1.3f),
              ) {
                Text("扫一扫签到", maxLines = 1, softWrap = false)
              }
              MochiButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  actions.onRefreshSignIns()
                },
                enabled = !expansion.signInLoading,
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.weight(1f),
              ) {
                Text("刷新", maxLines = 1, softWrap = false)
              }
            }
          },
        )
      }
    }

    // 2. Ongoing Sign-In Action List
    if (ongoing.isNotEmpty()) {
      item(key = "signin_ongoing_section") {
        TguMochiListSection(header = "正在进行 · ${ongoing.size}") {
          ongoing.forEach { act ->
            SignInActivityRow(
              act = act,
              isBusy = expansion.signInBusyActiveId == act.activeId,
              actions = actions,
              onInspect = {
                inspectedFallback = act
                inspectedSignInId = act.activeId
              },
              onRequestCodeSignIn = { onRequestCodeSignIn(act) },
            )
          }
        }
      }
    }

    // 3. Recent 3-Day History
    if (recentEnded.isNotEmpty()) {
      if (recentMissedCount > 0) {
        item(key = "signin_recent_filter") {
          val filterLabels = remember(recentEnded.size, recentMissedCount) {
            persistentListOf("全部 (${recentEnded.size})", "仅看未签 ($recentMissedCount)")
          }
          MochiSegmentedControl(
            selectedIndex = if (onlyMissedRecent) 1 else 0,
            onSelect = { idx ->
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onlyMissedRecent = (idx == 1)
            },
            items = filterLabels,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
      item(key = "signin_recent_section") {
        TguMochiListSection(header = "近 3 天签到记录 · ${displayedRecent.size}") {
          displayedRecent.forEach { act ->
            SignInActivityRow(
              act = act,
              isBusy = expansion.signInBusyActiveId == act.activeId,
              actions = actions,
              onInspect = {
                inspectedFallback = act
                inspectedSignInId = act.activeId
              },
              onRequestCodeSignIn = { onRequestCodeSignIn(act) },
            )
          }
        }
      }
    } else if (ongoing.isEmpty() && !expansion.signInLoading) {
      item(key = "signin_empty") {
        TguMochiEmptyState(
          title = "近 3 天暂无课堂签到",
          message = "老师发起签到后点击「刷新」，或直接点上方「扫一扫签到」扫描大屏二维码。",
          iconName = TguIconNames.CHAOXING_SIGNIN,
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        )
      }
    }
  }

  val inspectedActivity = inspectedSignInId?.let { id ->
    expansion.signInActivities.firstOrNull { it.activeId == id }
      ?: inspectedFallback?.takeIf { it.activeId == id }
  }
  ChaoxingSignInDetailSheet(
    act = inspectedActivity,
    detail = inspectedActivity?.let { active ->
      expansion.selectedSignInDetail?.takeIf { it.activeId == active.activeId }
    },
    detailLoading = expansion.signInDetailLoading,
    isBusy = inspectedActivity != null && expansion.signInBusyActiveId == inspectedActivity.activeId,
    actions = actions,
    onRequestCodeSignIn = { inspectedActivity?.let(onRequestCodeSignIn) },
    onDismiss = {
      inspectedSignInId = null
      inspectedFallback = null
    },
  )

  val fallbackPrompt = expansion.signInWebFallbackPrompt
  TguMochiConfirmDialog(
    visible = fallbackPrompt != null,
    onDismissRequest = actions.onDismissSignInFallback,
    title = "改用官方页面完成签到",
    message = fallbackPrompt?.let {
      "${it.reason}\n\n已同步学习通登录态与系统实时定位，可在内置官方页面完成定位或核验签到，返回后自动刷新状态。"
    },
    confirmLabel = "在官方页面签到",
    cancelLabel = "暂不",
    onConfirm = {
      val prompt = fallbackPrompt ?: return@TguMochiConfirmDialog
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      actions.onDismissSignInFallback()
      actions.onOpenOfficialSignIn(prompt.activity)
    },
  )
}

private fun signInTypeIconName(type: ChaoxingSignInType): String = when (type) {
  ChaoxingSignInType.QR_CODE -> TguIconNames.SCAN
  ChaoxingSignInType.LOCATION -> TguIconNames.LOCATE_FIXED
  ChaoxingSignInType.GESTURE -> TguIconNames.GESTURE
  ChaoxingSignInType.SIGN_CODE -> TguIconNames.PIN_CODE
  ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> TguIconNames.CHAOXING_SIGNIN
}

@Composable
private fun SignInActivityRow(
  act: ChaoxingSignInActivity,
  isBusy: Boolean,
  actions: TguChaoxingActions,
  onInspect: () -> Unit,
  onRequestCodeSignIn: () -> Unit,
) {
  val view = LocalView.current
  val isActionable = act.isOngoing && !act.isSigned
  val isMissed = act.isMissed
  val timeDisplay = act.startTimeText.ifBlank { act.endTimeText }
  val meta = listOfNotNull(
    act.signInType.label,
    timeDisplay.takeIf(String::isNotBlank),
    if (act.releaseNum > 0) "已签 ${act.attendNum}/${act.releaseNum}" else null,
  ).joinToString(" · ")

  val statusChip: (@Composable () -> Unit)? = when {
    act.isOngoing && !act.isSigned -> {
      { TguMochiStatusChip(text = "进行中", tone = TguMochiTone.PRIMARY) }
    }
    isMissed -> {
      { TguMochiStatusChip(text = "未签", tone = TguMochiTone.ERROR) }
    }
    else -> null
  }

  TguMochiListRow(
    title = act.courseName.ifBlank { act.title },
    subtitle = meta,
    value = when {
      statusChip != null -> null
      act.isSigned -> "已签"
      else -> "已结束"
    },
    leading = {
      TguIcon(
        name = signInTypeIconName(act.signInType),
        contentDescription = null,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        size = 20.dp,
      )
    },
    leadingStyle = MochiListLeadingStyle.Symbol,
    status = statusChip,
    chevron = !isActionable,
    onClick = {
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      onInspect()
    },
    trailing = if (isActionable) {
      {
        when (act.signInType) {
          ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onSubmitNormalSignIn(act.activeId)
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              if (isBusy) MochiProgressRing(progress = null, size = 14.dp, strokeWidth = 2.dp, color = MochiTheme.colorScheme.onPrimary)
              else Text("签到", style = MochiTheme.textStyles.labelMedium, softWrap = false)
            }
          }
          ChaoxingSignInType.GESTURE, ChaoxingSignInType.SIGN_CODE -> {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRequestCodeSignIn()
              },
              enabled = !isBusy,
              style = MochiButtonStyle.Tonal,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
              Text("输码", style = MochiTheme.textStyles.labelMedium, softWrap = false)
            }
          }
          ChaoxingSignInType.LOCATION -> {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onRequestLocationSignIn(act.activeId, "")
              },
              enabled = !isBusy,
              style = MochiButtonStyle.Tonal,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
              if (isBusy) MochiProgressRing(progress = null, size = 14.dp, strokeWidth = 2.dp)
              else Text("定位签", style = MochiTheme.textStyles.labelMedium, softWrap = false)
            }
          }
          ChaoxingSignInType.QR_CODE -> {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onRequestQrSignIn(act.activeId)
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
              if (isBusy) MochiProgressRing(progress = null, size = 14.dp, strokeWidth = 2.dp, color = MochiTheme.colorScheme.onPrimary)
              else Text("扫码签", style = MochiTheme.textStyles.labelMedium, softWrap = false)
            }
          }
        }
      }
    } else {
      null
    },
  )
}

@Composable
private fun ChaoxingSignInDetailSheet(
  act: ChaoxingSignInActivity?,
  detail: ChaoxingSignInDetail?,
  detailLoading: Boolean,
  isBusy: Boolean,
  actions: TguChaoxingActions,
  onRequestCodeSignIn: () -> Unit,
  onDismiss: () -> Unit,
) {
  LaunchedEffect(act?.activeId) {
    if (act != null) {
      actions.onLoadSignInDetail(act)
    } else {
      actions.onClearSignInDetail()
    }
  }
  DisposableEffect(Unit) {
    onDispose { actions.onClearSignInDetail() }
  }

  val view = LocalView.current

  TguMochiPayloadSheet(
    value = act,
    title = { item -> item.courseName.ifBlank { item.title } },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  ) { activeAct ->
    val requiresWebOnly = detail != null && (detail.requiresPhoto || detail.requiresFace)
    val canNativeSubmit = activeAct.isOngoing && !activeAct.isSigned && !requiresWebOnly
    val statusLabel = when {
      activeAct.isSigned -> "已签"
      activeAct.isOngoing -> "进行中"
      activeAct.isMissed -> "未签"
      else -> "已结束"
    }
    val statusTone = when {
      activeAct.isSigned -> TguMochiTone.SUCCESS
      activeAct.isOngoing -> TguMochiTone.PRIMARY
      activeAct.isMissed -> TguMochiTone.ERROR
      else -> TguMochiTone.NEUTRAL
    }
    val act = activeAct
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      TguMochiSheetHeroStage(
        eyebrow = statusLabel,
        eyebrowTone = statusTone,
        headline = act.signInType.label,
        subtitle = act.title.takeIf { it.isNotBlank() && it != act.courseName },
      )

      if (detailLoading) {
        MochiWavyProgressBar(
          progress = null,
          active = true,
          strokeWidth = 2.dp,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      TguMochiListSection(header = "签到信息") {
        val timeText = listOf(
          act.startTimeText,
          act.endTimeText,
          detail?.timeHint.orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        if (timeText.isNotBlank()) {
          TguMochiListRow(title = "时间 / 剩余", value = timeText)
        }
        val attend = detail?.attendNum ?: act.attendNum
        val release = detail?.releaseNum ?: act.releaseNum
        if (release > 0) {
          TguMochiListRow(title = "班级签到进度", value = "$attend / $release 人")
        }
        if (detail != null && (detail.ifOpenAddress || detail.locationText.isNotBlank() || detail.locationRangeMeters != null)) {
          val locDesc = buildString {
            append(detail.locationText.ifBlank { "老师已开启指定位置范围" })
            detail.locationRangeMeters?.let { append("（范围 ${it}m）") }
          }
          TguMochiListRow(title = "位置要求", subtitle = locDesc)
        }
        if (detail != null && (detail.requiresPhoto || detail.requiresVCode || detail.requiresFace || detail.openPreventCheat || detail.refreshQrEnabled)) {
          val flags = listOfNotNull(
            if (detail.requiresPhoto) "需拍照" else null,
            if (detail.requiresFace) "需人脸核验" else null,
            if (detail.requiresVCode) "需安全验证码" else null,
            if (detail.openPreventCheat) "防作弊校验" else null,
            if (detail.refreshQrEnabled) "动态刷新码" else null,
          ).joinToString(" · ")
          TguMochiListRow(title = "附加校验", subtitle = flags)
        }
      }

      val statusHint = when {
        requiresWebOnly && act.isOngoing ->
          "该签到需要拍照或人脸核验，请点击下方「在官方页面签到」使用已同步登录态完成。"
        act.isOngoing && act.isStatusUnknown ->
          "学习通活动列表未返回本人签到状态，可直接点击下方按钮完成手动签到，或打开官方页面核对。"
        !detailLoading && !act.isOngoing && act.isStatusUnknown ->
          "未能自动识别出勤状态，可点击下方按钮在官方页面核对真实签到记录。"
        else -> null
      }
      if (!statusHint.isNullOrBlank()) {
        MochiSurface(
          shape = MochiRoundedRectangle(14.dp),
          color = if (requiresWebOnly) {
            MochiTheme.colorScheme.errorContainer
          } else {
            MochiTheme.colorScheme.surfaceContainerHigh
          },
          contentColor = if (requiresWebOnly) {
            MochiTheme.colorScheme.onErrorContainer
          } else {
            MochiTheme.colorScheme.onSurfaceVariant
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = statusHint,
            style = MochiTheme.textStyles.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (canNativeSubmit) {
          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDismiss()
              when (act.signInType) {
                ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER ->
                  actions.onSubmitNormalSignIn(act.activeId)
                ChaoxingSignInType.LOCATION ->
                  actions.onRequestLocationSignIn(
                    act.activeId,
                    detail?.locationText?.takeIf(String::isNotBlank).orEmpty(),
                  )
                ChaoxingSignInType.GESTURE, ChaoxingSignInType.SIGN_CODE ->
                  onRequestCodeSignIn()
                ChaoxingSignInType.QR_CODE ->
                  actions.onRequestQrSignIn(act.activeId)
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
          ) {
            TguIcon(
              name = signInTypeIconName(act.signInType),
              contentDescription = null,
              size = 18.dp,
              tint = MochiTheme.colorScheme.onPrimary,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = when (act.signInType) {
                ChaoxingSignInType.LOCATION -> "获取当前定位并签到"
                ChaoxingSignInType.GESTURE, ChaoxingSignInType.SIGN_CODE -> "输入手势 / 签到码"
                ChaoxingSignInType.QR_CODE -> "扫描现场二维码签到"
                ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> "立即手动签到"
              },
              style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
          }

          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDismiss()
              actions.onOpenOfficialSignIn(act)
            },
            style = MochiButtonStyle.Outlined,
            modifier = Modifier.fillMaxWidth(),
          ) {
            TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = null, size = 16.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("在官方页面签到 / 核对", style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.Medium))
          }
        } else {
          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDismiss()
              actions.onOpenOfficialSignIn(act)
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = null, size = 16.dp, tint = MochiTheme.colorScheme.onPrimary)
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (act.isOngoing) "在官方页面签到 / 查看" else "在官方页面核对记录",
              style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
          }
        }
      }
    }
  }
}
