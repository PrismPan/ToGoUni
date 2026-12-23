package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingSignInDetail
import com.togouni.core.model.ChaoxingSignInType

// ============================================================================
// Tab 3: 实时课堂签到 (Ongoing Focus + Recent 3-Day Chronological History + Missed Filter)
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
  val semantic = MaterialTheme.tguSemanticColors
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

  val animatedOngoing by animateIntAsState(
    targetValue = ongoing.size,
    animationSpec = tween(360),
    label = "signin_ongoing_kpi",
  )

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. Live Classroom Sign-In Hero Card (focused strictly on ongoing sign-ins)
    item(key = "signin_hero_kpi") {
      val hasOngoing = ongoing.isNotEmpty()
      TguBentoCard(
        containerColor = if (hasOngoing) {
          MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        } else {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
        },
        contentPadding = 16.dp,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 112.dp),
      ) {
        if (expansion.signInLoading) {
          LinearProgressIndicator(
            modifier = Modifier
              .fillMaxWidth()
              .height(2.dp)
              .clip(RoundedCornerShape(1.dp)),
          )
          Spacer(modifier = Modifier.height(8.dp))
        }
        val badgeTint = if (hasOngoing) semantic.success else MaterialTheme.colorScheme.primary
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
              shape = CircleShape,
              color = badgeTint.copy(alpha = 0.14f),
              contentColor = badgeTint,
              modifier = Modifier.size(30.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.FactCheck,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
            Text(
              text = if (hasOngoing) "正在进行课堂签到" else "实时课堂签到",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          TguStatusPill(
            label = if (hasOngoing) "进行中 ${ongoing.size}" else "纯手动合规",
            dotColor = badgeTint,
            containerColor = if (hasOngoing) semantic.successContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
            contentColor = if (hasOngoing) semantic.onSuccessContainer else MaterialTheme.colorScheme.onSurface,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          verticalAlignment = Alignment.Bottom,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = "$animatedOngoing",
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
            color = if (hasOngoing) semantic.success else MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = if (hasOngoing) "项正在进行 · 请及时手动签到" else "项正在进行 · 老师发起后点刷新或直接扫码",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 5.dp),
          )
        }
        if (recentEnded.isNotEmpty()) {
          Spacer(modifier = Modifier.height(4.dp))
          val recencySummary = when {
            recentSignedCount > 0 || recentMissedCount > 0 -> buildString {
              append("近 3 天已签 $recentSignedCount 次")
              if (recentMissedCount > 0) append(" · 未签 $recentMissedCount 次")
            }
            else -> "近 3 天共 ${recentEnded.size} 条签到记录 · 点击卡片可查看详情"
          }
          Text(
            text = recencySummary,
            style = MaterialTheme.typography.labelSmall,
            color = if (recentMissedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onRequestQrSignIn(null)
            },
            enabled = expansion.signInBusyActiveId == null,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.weight(1.35f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("扫一扫签到", fontWeight = FontWeight.SemiBold, softWrap = false)
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              actions.onRefreshSignIns()
            },
            enabled = !expansion.signInLoading,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("刷新", fontWeight = FontWeight.SemiBold, softWrap = false)
          }
        }
      }
    }

    // 2. Ongoing Sign-In Action Cards
    if (ongoing.isNotEmpty()) {
      item(key = "signin_ongoing_header") {
        ChaoxingSectionLabel(title = "正在进行", count = ongoing.size)
      }
      items(ongoing, key = { "signin_on_${it.activeId}" }) { act ->
        SignInActivityBentoRow(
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

    // 3. Recent 3-Day History (chronological descending, with dedicated Missed filter when applicable)
    if (recentEnded.isNotEmpty()) {
      item(key = "signin_recent_header") {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "近 3 天签到记录",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "(${displayedRecent.size})",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (recentMissedCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = !onlyMissedRecent,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onlyMissedRecent = false
                },
                label = { Text("全部", style = MaterialTheme.typography.labelSmall, softWrap = false) },
              )
              FilterChip(
                selected = onlyMissedRecent,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onlyMissedRecent = true
                },
                label = { Text("未签 ($recentMissedCount)", style = MaterialTheme.typography.labelSmall, softWrap = false) },
              )
            }
          }
        }
      }
      items(displayedRecent, key = { "signin_end_${it.activeId}" }) { act ->
        SignInActivityBentoRow(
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
    } else if (ongoing.isEmpty() && !expansion.signInLoading) {
      item(key = "signin_empty") {
        TguBentoCard(contentPadding = 16.dp, modifier = Modifier.fillMaxWidth()) {
          Text(
            text = "近 3 天暂无课堂签到记录。老师发起签到后点击「刷新」，或直接点上方「扫一扫签到」扫描大屏二维码。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }

  val inspectedActivity = inspectedSignInId?.let { id ->
    expansion.signInActivities.firstOrNull { it.activeId == id }
      ?: inspectedFallback?.takeIf { it.activeId == id }
  }
  if (inspectedActivity != null) {
    ChaoxingSignInDetailSheet(
      act = inspectedActivity,
      detail = expansion.selectedSignInDetail?.takeIf { it.activeId == inspectedActivity.activeId },
      detailLoading = expansion.signInDetailLoading,
      isBusy = expansion.signInBusyActiveId == inspectedActivity.activeId,
      actions = actions,
      onRequestCodeSignIn = { onRequestCodeSignIn(inspectedActivity) },
      onDismiss = {
        inspectedSignInId = null
        inspectedFallback = null
      },
    )
  }

  expansion.signInWebFallbackPrompt?.let { prompt ->
    AlertDialog(
      onDismissRequest = actions.onDismissSignInFallback,
      title = {
        Text(
          text = "改用官方页面完成签到",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = prompt.reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "已同步学习通登录态与系统实时定位，可在内置官方页面完成定位/核验签到，返回后自动刷新状态。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            actions.onDismissSignInFallback()
            actions.onOpenOfficialSignIn(prompt.activity)
          },
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("在官方页面签到")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            actions.onDismissSignInFallback()
          },
        ) {
          Text("暂不")
        }
      },
    )
  }
}

private fun signInTypeIcon(type: ChaoxingSignInType): ImageVector = when (type) {
  ChaoxingSignInType.QR_CODE -> Icons.Rounded.QrCodeScanner
  ChaoxingSignInType.LOCATION -> Icons.Rounded.MyLocation
  ChaoxingSignInType.GESTURE -> Icons.Rounded.Gesture
  ChaoxingSignInType.SIGN_CODE -> Icons.Rounded.Pin
  ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> Icons.Rounded.FactCheck
}

@Composable
private fun SignInActivityBentoRow(
  act: ChaoxingSignInActivity,
  isBusy: Boolean,
  actions: TguChaoxingActions,
  onInspect: () -> Unit,
  onRequestCodeSignIn: () -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val isActionable = act.isOngoing && !act.isSigned
  val isMissed = act.isMissed
  val iconBg = when {
    act.isSigned -> semantic.successContainer
    act.isOngoing -> MaterialTheme.colorScheme.primaryContainer
    isMissed -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
  }
  val iconTint = when {
    act.isSigned -> semantic.onSuccessContainer
    act.isOngoing -> MaterialTheme.colorScheme.onPrimaryContainer
    isMissed -> MaterialTheme.colorScheme.onErrorContainer
    else -> MaterialTheme.colorScheme.onSurfaceVariant
  }

  TguBentoCard(
    containerColor = when {
      isActionable -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      isMissed -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f)
      else -> MaterialTheme.colorScheme.surfaceContainerLow
    },
    contentPadding = 14.dp,
    onClick = {
      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
      onInspect()
    },
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier = Modifier
          .size(36.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(iconBg),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = signInTypeIcon(act.signInType),
          contentDescription = null,
          tint = iconTint,
          modifier = Modifier.size(18.dp),
        )
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = act.courseName.ifBlank { act.title },
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          TguStatusPill(
            label = when {
              act.isSigned -> "已签"
              act.isOngoing -> "进行中"
              isMissed -> "未签"
              else -> "已结束"
            },
            dotColor = when {
              act.isSigned -> semantic.success
              act.isOngoing -> MaterialTheme.colorScheme.primary
              isMissed -> MaterialTheme.colorScheme.error
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            containerColor = when {
              act.isSigned -> semantic.successContainer
              act.isOngoing -> MaterialTheme.colorScheme.primaryContainer
              isMissed -> MaterialTheme.colorScheme.errorContainer
              else -> MaterialTheme.colorScheme.surfaceContainerHighest
            },
            contentColor = when {
              act.isSigned -> semantic.onSuccessContainer
              act.isOngoing -> MaterialTheme.colorScheme.onPrimaryContainer
              isMissed -> MaterialTheme.colorScheme.onErrorContainer
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
          )
        }
        val timeDisplay = act.startTimeText.ifBlank { act.endTimeText }
        val meta = listOfNotNull(
          act.signInType.label,
          timeDisplay.takeIf(String::isNotBlank),
          if (act.releaseNum > 0) "已签 ${act.attendNum}/${act.releaseNum}" else null,
        ).joinToString(" · ")
        Text(
          text = meta,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (isActionable) {
        when (act.signInType) {
          ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> {
            Button(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onSubmitNormalSignIn(act.activeId)
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              if (isBusy) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
              else Text("签到", style = MaterialTheme.typography.labelMedium, softWrap = false)
            }
          }
          ChaoxingSignInType.GESTURE, ChaoxingSignInType.SIGN_CODE -> {
            FilledTonalButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRequestCodeSignIn()
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              Icon(Icons.Rounded.Pin, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("输码", style = MaterialTheme.typography.labelMedium, softWrap = false)
            }
          }
          ChaoxingSignInType.LOCATION -> {
            FilledTonalButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onRequestLocationSignIn(act.activeId, "")
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("定位签", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
          }
          ChaoxingSignInType.QR_CODE -> {
            Button(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onRequestQrSignIn(act.activeId)
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
              if (isBusy) {
                CircularProgressIndicator(
                  modifier = Modifier.size(14.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              } else {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("扫码签", style = MaterialTheme.typography.labelMedium, softWrap = false)
              }
            }
          }
        }
      } else if (act.isSigned) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = "已完成签到",
          tint = semantic.success,
          modifier = Modifier.size(20.dp),
        )
      } else {
        Icon(
          imageVector = Icons.Rounded.ChevronRight,
          contentDescription = "查看详情",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
private fun ChaoxingSignInDetailSheet(
  act: ChaoxingSignInActivity,
  detail: ChaoxingSignInDetail?,
  detailLoading: Boolean,
  isBusy: Boolean,
  actions: TguChaoxingActions,
  onRequestCodeSignIn: () -> Unit,
  onDismiss: () -> Unit,
) {
  LaunchedEffect(act.activeId) {
    actions.onLoadSignInDetail(act)
  }
  DisposableEffect(act.activeId) {
    onDispose { actions.onClearSignInDetail() }
  }

  TguModalBottomSheet(
    onDismissRequest = onDismiss,
    heightMode = TguSheetHeightMode.COMPACT_CONTENT,
  ) {
    val view = LocalView.current
    val semantic = MaterialTheme.tguSemanticColors
    val dismissSheet = LocalTguSheetDismiss.current ?: onDismiss
    val requiresWebOnly = detail != null && (detail.requiresPhoto || detail.requiresFace)
    val canNativeSubmit = act.isOngoing && !act.isSigned && !requiresWebOnly

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = act.courseName.ifBlank { act.title },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            TguStatusPill(
              label = when {
                act.isSigned -> "已签"
                act.isOngoing -> "进行中"
                act.isMissed -> "未签"
                else -> "已结束"
              },
              dotColor = when {
                act.isSigned -> semantic.success
                act.isOngoing -> MaterialTheme.colorScheme.primary
                act.isMissed -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
              containerColor = when {
                act.isSigned -> semantic.successContainer
                act.isOngoing -> MaterialTheme.colorScheme.primaryContainer
                act.isMissed -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
              },
              contentColor = when {
                act.isSigned -> semantic.onSuccessContainer
                act.isOngoing -> MaterialTheme.colorScheme.onPrimaryContainer
                act.isMissed -> MaterialTheme.colorScheme.onErrorContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            )
            Text(
              text = act.signInType.label,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        IconButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            dismissSheet()
          },
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "关闭",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (detailLoading) {
        LinearProgressIndicator(
          modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp)),
        )
      }

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (act.title.isNotBlank() && act.title != act.courseName) {
            SignInDetailInfoRow(label = "活动标题", value = act.title)
          }
          val timeText = listOf(
            act.startTimeText,
            act.endTimeText,
            detail?.timeHint.orEmpty(),
          ).firstOrNull { it.isNotBlank() }.orEmpty()
          if (timeText.isNotBlank()) {
            SignInDetailInfoRow(label = "时间 / 剩余", value = timeText)
          }
          val attend = detail?.attendNum ?: act.attendNum
          val release = detail?.releaseNum ?: act.releaseNum
          if (release > 0) {
            SignInDetailInfoRow(label = "班级签到进度", value = "$attend / $release 人")
          }
          if (detail != null && (detail.ifOpenAddress || detail.locationText.isNotBlank() || detail.locationRangeMeters != null)) {
            val locDesc = buildString {
              append(detail.locationText.ifBlank { "老师已开启指定位置范围" })
              detail.locationRangeMeters?.let { append("（范围 ${it}m）") }
            }
            SignInDetailInfoRow(label = "位置要求", value = locDesc)
          }
          if (detail != null && (detail.requiresPhoto || detail.requiresVCode || detail.requiresFace || detail.openPreventCheat || detail.refreshQrEnabled)) {
            val flags = listOfNotNull(
              if (detail.requiresPhoto) "需拍照" else null,
              if (detail.requiresFace) "需人脸核验" else null,
              if (detail.requiresVCode) "需安全验证码" else null,
              if (detail.openPreventCheat) "防作弊校验" else null,
              if (detail.refreshQrEnabled) "动态刷新码" else null,
            ).joinToString(" · ")
            SignInDetailInfoRow(label = "附加校验", value = flags)
          }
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
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = if (requiresWebOnly) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
          } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
          },
          contentColor = if (requiresWebOnly) {
            MaterialTheme.colorScheme.onErrorContainer
          } else {
            MaterialTheme.colorScheme.onSecondaryContainer
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = statusHint,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (canNativeSubmit) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              dismissSheet()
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
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(
              imageVector = signInTypeIcon(act.signInType),
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = when (act.signInType) {
                ChaoxingSignInType.LOCATION -> "获取当前定位并签到"
                ChaoxingSignInType.GESTURE, ChaoxingSignInType.SIGN_CODE -> "输入手势 / 签到码"
                ChaoxingSignInType.QR_CODE -> "扫描现场二维码签到"
                ChaoxingSignInType.NORMAL, ChaoxingSignInType.OTHER -> "立即手动签到"
              },
              fontWeight = FontWeight.SemiBold,
            )
          }
        }

        if (canNativeSubmit) {
          OutlinedButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              dismissSheet()
              actions.onOpenOfficialSignIn(act)
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("在官方页面签到 / 核对", fontWeight = FontWeight.Medium)
          }
        } else {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              dismissSheet()
              actions.onOpenOfficialSignIn(act)
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (act.isOngoing) "在官方页面签到 / 查看" else "在官方页面核对记录",
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SignInDetailInfoRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(end = 12.dp),
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f, fill = false),
    )
  }
}
