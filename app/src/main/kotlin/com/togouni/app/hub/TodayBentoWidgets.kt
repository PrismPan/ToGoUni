package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguQuickActionChip
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.stripCampusName
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private val WIDGET_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val KWH_NUMBER_REGEX = Regex("""(\d+(?:\.\d+)?)""")

/**
 * Shared minute-aligned countdown label used by both Today home widgets and the NextClass peek
 * sheet so remaining time always matches the system status-bar clock and stays 100% consistent.
 */
internal fun formatCourseCountdown(
  now: LocalDateTime,
  startDateTime: LocalDateTime,
): String {
  val mins = Duration.between(
    now.truncatedTo(ChronoUnit.MINUTES),
    startDateTime.truncatedTo(ChronoUnit.MINUTES),
  ).toMinutes()
  return when {
    mins <= 0L -> "即将上课"
    mins < 60L -> "$mins 分钟后"
    mins % 60L == 0L -> "${mins / 60L} 小时后"
    else -> "${mins / 60L}h${mins % 60L}m 后"
  }
}

// ============================================================================
// 1. NEXT_CLASS — 今日时间轴登机牌 (Boarding Pass + Live Day Progress)
// ============================================================================

@Composable
internal fun NextClassBoardingWidget(
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime = LocalDateTime.now(WIDGET_CHINA_ZONE),
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val today = now.toLocalDate()
  val todaySessions = remember(state.courses, state.currentWeek, today) {
    state.courses
      .filter { it.isActiveInWeek(state.currentWeek) && it.dayOfWeek == today.dayOfWeek.value }
      .sortedBy { it.startPeriod }
  }
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val finishedTodayCount = remember(todaySessions, bellByPeriod, now) {
    val nowTime = now.toLocalTime()
    todaySessions.count { session ->
      val endText = bellByPeriod[session.endPeriod]?.endTime ?: return@count false
      val endTime = runCatching { LocalTime.parse(endText) }.getOrNull() ?: return@count false
      nowTime.isAfter(endTime)
    }
  }

  val isToday = upcoming != null && upcoming.startDateTime.toLocalDate() == today
  val dayTag = upcoming?.let { if (isToday) "今天" else weekdayLabel(it.session.dayOfWeek) }
  val countdownText = remember(upcoming, isToday, now) {
    if (!isToday || upcoming == null) return@remember null
    formatCourseCountdown(now, upcoming.startDateTime)
  }
  val primaryTitle = upcoming?.session?.courseName
    ?: if (state.courses.isEmpty()) "尚未导入课表" else "本周课程已结束"

  val hasUpcoming = upcoming != null
  val containerColor = if (hasUpcoming) {
    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f)
  } else {
    MaterialTheme.colorScheme.surfaceContainerLow
  }
  val onContainer = MaterialTheme.colorScheme.onSurface

  TguBentoCard(
    modifier = modifier,
    containerColor = containerColor,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          WidgetCircleBadge(
            icon = Icons.Rounded.Schedule,
            tint = MaterialTheme.colorScheme.primary,
            size = 30.dp,
            iconSize = 16.dp,
          )
          Text(
            text = "下一节课",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (hasUpcoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (countdownText != null) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
              Text(
                text = countdownText,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
                softWrap = false,
              )
            }
          }
        }
        TguStatusPill(
          label = "第 ${state.currentWeek} 周",
          dotColor = MaterialTheme.colorScheme.primary,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier = Modifier
            .width(4.dp)
            .fillMaxHeight()
            .clip(CircleShape)
            .background(if (hasUpcoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = primaryTitle,
            style = MaterialTheme.typography.headlineSmall.copy(
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = (-0.3).sp,
            ),
            color = onContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.height(5.dp))
          if (upcoming != null) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.primary,
              ) {
                Text(
                  text = "$dayTag ${upcoming.startTimeText}",
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                  ),
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                  maxLines = 1,
                  softWrap = false,
                )
              }
              Text(
                text = "${upcoming.session.locationDisplay} · 第 ${upcoming.session.startPeriod}-${upcoming.session.endPeriod} 节",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = onContainer.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
            }
          } else {
            Text(
              text = if (state.courses.isEmpty()) "轻触同步教务课表" else "轻触查看完整周视图",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (todaySessions.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            todaySessions.forEachIndexed { idx, session ->
              val isNext = upcoming?.session?.id == session.id && isToday
              val isDone = idx < finishedTodayCount
              Box(
                modifier = Modifier
                  .height(6.dp)
                  .width(if (isNext) 20.dp else 8.dp)
                  .clip(CircleShape)
                  .background(
                    when {
                      isNext -> MaterialTheme.colorScheme.primary
                      isDone -> MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
                      else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                    },
                  ),
              )
            }
          }
          Text(
            text = "今日课表 $finishedTodayCount/${todaySessions.size} 节",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = onContainer.copy(alpha = 0.72f),
            maxLines = 1,
          )
        }
      }
    } else {
      // Compact Boarding Stub
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 30.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          WidgetCircleBadge(
            icon = Icons.Rounded.Schedule,
            tint = MaterialTheme.colorScheme.primary,
            size = 26.dp,
            iconSize = 14.dp,
          )
          Text(
            text = "下节课",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (hasUpcoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.width(4.dp))
        if (upcoming != null) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
            contentColor = MaterialTheme.colorScheme.primary,
          ) {
            Text(
              text = countdownText ?: upcoming.startTimeText,
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
              ),
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              maxLines = 1,
              softWrap = false,
            )
          }
        } else {
          TguStatusPill(
            label = "W${state.currentWeek}",
            dotColor = MaterialTheme.colorScheme.primary,
          )
        }
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = primaryTitle,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
        color = onContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = upcoming?.let { "${it.startTimeText} · ${it.session.locationDisplay}" }
          ?: "第 ${state.currentWeek} 周 · 轻触看课表",
        style = MaterialTheme.typography.labelSmall,
        color = onContainer.copy(alpha = 0.8f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (todaySessions.isNotEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          todaySessions.take(6).forEachIndexed { idx, session ->
            val isNext = upcoming?.session?.id == session.id && isToday
            val isDone = idx < finishedTodayCount
            Box(
              modifier = Modifier
                .height(5.dp)
                .width(if (isNext) 16.dp else 6.dp)
                .clip(CircleShape)
                .background(
                  when {
                    isNext -> MaterialTheme.colorScheme.primary
                    isDone -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                  },
                ),
            )
          }
        }
      }
    }
  }
}

// ============================================================================
// 2. QUICK_ACTIONS — 悬浮胶囊快捷坞 (Tactile Action Dock)
// ============================================================================

@Composable
internal fun QuickActionsDockWidget(
  hasPendingDdl: Boolean,
  modifier: Modifier,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenChaoxing: () -> Unit,
) {
  val view = LocalView.current
  var codeMenuExpanded by remember { mutableStateOf(false) }

  TguBentoCard(
    modifier = modifier,
    contentPadding = 8.dp,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(modifier = Modifier.weight(1f)) {
        TguQuickActionChip(
          label = "校园码",
          icon = Icons.Rounded.QrCode2,
          highlighted = true,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            codeMenuExpanded = true
          },
          modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(
          expanded = codeMenuExpanded,
          onDismissRequest = { codeMenuExpanded = false },
          shape = RoundedCornerShape(20.dp),
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
          DropdownMenuItem(
            text = {
              Column {
                Text("付款码", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Text("食堂 / 超市消费扫码", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            },
            leadingIcon = {
              Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            },
            onClick = {
              codeMenuExpanded = false
              onOpenPayCode()
            },
          )
          DropdownMenuItem(
            text = {
              Column {
                Text("身份码", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Text("门禁 / 图书馆身份核验", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            },
            leadingIcon = {
              Icon(Icons.Rounded.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            },
            onClick = {
              codeMenuExpanded = false
              onOpenAuthCode()
            },
          )
        }
      }
      TguQuickActionChip(
        label = "扫U净",
        icon = Icons.Rounded.QrCodeScanner,
        onClick = {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          onQuickScanUjing()
        },
        modifier = Modifier.weight(1f),
      )
      Box(modifier = Modifier.weight(1f)) {
        TguQuickActionChip(
          label = "看DDL",
          icon = Icons.Rounded.AssignmentTurnedIn,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenChaoxing()
          },
          modifier = Modifier.fillMaxWidth(),
        )
        if (hasPendingDdl) {
          Box(
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(top = 6.dp, end = 8.dp)
              .size(7.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.error),
          )
        }
      }
    }
  }
}

// ============================================================================
// 3. CAMPUS_CARD — 三态实体校园卡仪表 (Stacked Bar / Battery Gauge / Cashflow)
// ============================================================================

@Composable
internal fun CampusCardInstrumentWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onCycleMode: () -> Unit,
  onClick: () -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val mode = state.campusCardWidgetMode
  val (icon, tint) = when (mode) {
    CampusCardWidgetMode.BALANCE -> Icons.Rounded.AccountBalanceWallet to MaterialTheme.colorScheme.secondary
    CampusCardWidgetMode.ELECTRICITY -> Icons.Rounded.Bolt to MaterialTheme.colorScheme.tertiary
    CampusCardWidgetMode.TURNOVER -> Icons.AutoMirrored.Rounded.ReceiptLong to MaterialTheme.colorScheme.primary
  }

  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = if (isWide) 32.dp else 28.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        WidgetCircleBadge(
          icon = icon,
          tint = tint,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Spacer(modifier = Modifier.width(if (isWide) 8.dp else 6.dp))
        Text(
          text = when (mode) {
            CampusCardWidgetMode.BALANCE -> if (isWide) "校园卡资产" else "校园卡"
            CampusCardWidgetMode.ELECTRICITY -> if (isWide) "宿舍电费余量" else "宿舍电费"
            CampusCardWidgetMode.TURNOVER -> if (isWide) "本月收支对比" else "本月收支"
          },
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.width(6.dp))
      Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
        contentColor = tint,
        modifier = Modifier
          .heightIn(min = if (isWide) 30.dp else 26.dp)
          .clip(CircleShape)
          .semantics { contentDescription = "切换校园一卡通卡片视图" }
          .tguBounceClick(pressedScale = 0.92f) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onCycleMode()
          },
      ) {
        if (isWide) {
          Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = mode.shortLabel,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              maxLines = 1,
              softWrap = false,
            )
            Icon(
              imageVector = Icons.Rounded.SyncAlt,
              contentDescription = null,
              modifier = Modifier.size(12.dp),
            )
          }
        } else {
          Box(
            modifier = Modifier.size(26.dp),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.SyncAlt,
              contentDescription = "切换视图",
              modifier = Modifier.size(14.dp),
            )
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    AnimatedContent(
      targetState = mode,
      transitionSpec = { TguMotion.metricSwapTransition() },
      label = "campus_card_instrument_mode",
    ) { activeMode ->
      when (activeMode) {
        CampusCardWidgetMode.BALANCE -> {
          val wallet = state.wallet
          Column(modifier = Modifier.fillMaxWidth()) {
            Text(
              text = wallet?.totalAssets?.formatYuan() ?: "未绑定",
              style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
              ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (wallet != null && wallet.totalAssets.fen > 0L) {
              val total = wallet.totalAssets.fen.toFloat().coerceAtLeast(1f)
              val cardRatio = (wallet.cardBalance.fen / total).coerceIn(0f, 1f)
              val unsettleRatio = (wallet.unsettleAmount.fen / total).coerceIn(0f, 1f)
              val eAccRatio = (wallet.eAccountBalance.fen / total).coerceIn(0f, 1f)
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(6.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                if (cardRatio > 0.01f) {
                  Box(
                    modifier = Modifier
                      .weight(cardRatio)
                      .fillMaxHeight()
                      .background(MaterialTheme.colorScheme.primary),
                  )
                }
                if (unsettleRatio > 0.01f) {
                  Box(
                    modifier = Modifier
                      .weight(unsettleRatio)
                      .fillMaxHeight()
                      .background(MaterialTheme.colorScheme.tertiary),
                  )
                }
                if (eAccRatio > 0.01f) {
                  Box(
                    modifier = Modifier
                      .weight(eAccRatio)
                      .fillMaxHeight()
                      .background(MaterialTheme.colorScheme.secondary),
                  )
                }
              }
              if (isWide) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                  text = "卡内 ${wallet.cardBalance.formatYuan()} · 过渡 ${wallet.unsettleAmount.formatYuan()} · 电子 ${wallet.eAccountBalance.formatYuan()}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            } else {
              Text(
                text = "轻触登录一卡通同步余额",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        CampusCardWidgetMode.ELECTRICITY -> {
          val cleanRoom = state.savedElectricity?.roomLabel?.let(::stripCampusName)?.takeIf(String::isNotBlank)
          val rawVal = state.savedElectricity?.summaryValue.orEmpty()
          val formattedKwh = rawVal.let(::formatElectricityKwh).takeIf(String::isNotBlank)
          val numericKwh = KWH_NUMBER_REGEX.find(rawVal)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
          val alertThreshold = state.electricityAlertThreshold.coerceAtLeast(5).toDouble()
          val litSegments = when {
            numericKwh == null -> 0
            numericKwh <= 0.0 -> 0
            numericKwh < alertThreshold -> 1
            numericKwh < 35.0 -> 2
            numericKwh < 65.0 -> 3
            numericKwh < 100.0 -> 4
            else -> 5
          }
          val barColor = when {
            numericKwh != null && numericKwh < alertThreshold -> MaterialTheme.colorScheme.error
            numericKwh != null && numericKwh < 35.0 -> MaterialTheme.colorScheme.tertiary
            else -> semantic.success
          }

          Column(modifier = Modifier.fillMaxWidth()) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Bottom,
            ) {
              Text(
                text = formattedKwh ?: "去查电费",
                style = MaterialTheme.typography.headlineSmall.copy(
                  fontWeight = FontWeight.ExtraBold,
                  letterSpacing = (-0.4).sp,
                ),
                color = if (numericKwh != null && numericKwh < alertThreshold) {
                  MaterialTheme.colorScheme.error
                } else {
                  MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (isWide && cleanRoom != null) {
                Text(
                  text = cleanRoom,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // 5-segment battery-style energy bar
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              for (seg in 1..5) {
                Box(
                  modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(
                      if (seg <= litSegments) {
                        barColor
                      } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                      },
                    ),
                )
              }
            }
            if (!isWide && cleanRoom != null) {
              Spacer(modifier = Modifier.height(5.dp))
              Text(
                text = cleanRoom,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        CampusCardWidgetMode.TURNOVER -> {
          val stats = state.monthlyStats
          Column(modifier = Modifier.fillMaxWidth()) {
            Text(
              text = stats?.expenses?.formatYuan() ?: "待同步",
              style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
              ),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (stats != null) {
              val maxFen = maxOf(stats.income.fen, stats.expenses.fen, 1L).toFloat()
              val expRatio = (stats.expenses.fen / maxFen).coerceIn(0.08f, 1f)
              val incRatio = (stats.income.fen / maxFen).coerceIn(0.08f, 1f)
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth(expRatio)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                )
                Box(
                  modifier = Modifier
                    .fillMaxWidth(incRatio)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(semantic.success),
                )
              }
              if (isWide) {
                val diff = stats.income.fen - stats.expenses.fen
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                  text = "收入 ${stats.income.formatYuan()} · 净变动 ${MoneyFen(abs(diff)).formatSigned(diff >= 0)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            } else {
              Text(
                text = "打开一卡通同步收支",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
              )
            }
          }
        }
      }
    }
  }
}

// ============================================================================
// 4. GPA — 环形学业罗盘 (Academic Ring Gauge)
// ============================================================================

@Composable
internal fun GpaCompassWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val summary = state.gpaSummary
  val gpaVal = summary?.gpa
  val maxScale = if (gpaVal != null && gpaVal > 4.0) 5.0f else 4.0f
  val targetGpaFraction = if (gpaVal != null) (gpaVal.toFloat() / maxScale).coerceIn(0f, 1f) else 0f
  val gpaFraction by animateFloatAsState(
    targetValue = targetGpaFraction,
    animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
    label = "gpa_compass_sweep",
  )
  val targetPassFraction = if (summary != null && summary.totalCourses > 0) {
    (summary.passedCourses.toFloat() / summary.totalCourses.toFloat()).coerceIn(0f, 1f)
  } else {
    0f
  }
  val passFraction by animateFloatAsState(
    targetValue = targetPassFraction,
    animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
    label = "gpa_pass_bar",
  )
  val ringTrack = MaterialTheme.colorScheme.surfaceContainerHighest
  val ringColor = MaterialTheme.colorScheme.primary

  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Box(
          modifier = Modifier.size(62.dp),
          contentAlignment = Alignment.Center,
        ) {
          Canvas(modifier = Modifier.size(62.dp)) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
              color = ringTrack,
              startAngle = 135f,
              sweepAngle = 270f,
              useCenter = false,
              topLeft = Offset(inset, inset),
              size = arcSize,
              style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (gpaFraction > 0f) {
              drawArc(
                color = ringColor,
                startAngle = 135f,
                sweepAngle = 270f * gpaFraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
              )
            }
          }
          Text(
            text = gpaVal?.let { String.format("%.2f", it) } ?: "--",
            style = MaterialTheme.typography.titleMedium.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.ExtraBold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
          )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "学业绩点",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (summary != null && summary.termCode.isNotBlank()) {
              TguStatusPill(label = summary.termCode, dotColor = ringColor)
            }
          }
          Text(
            text = summary?.let { "已通过 ${it.passedCourses}/${it.totalCourses} 门 · 满绩 ${maxScale.toInt()}.0" }
              ?: "轻触登录教务系统同步绩点",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (summary != null && summary.totalCourses > 0) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(ringTrack),
            ) {
              Box(
                modifier = Modifier
                  .fillMaxWidth(passFraction)
                  .fillMaxHeight()
                  .clip(CircleShape)
                  .background(ringColor),
              )
            }
          }
        }
      }
    } else {
      // Compact GPA Compass Card
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 34.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "学业绩点",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
          modifier = Modifier.size(34.dp),
          contentAlignment = Alignment.Center,
        ) {
          Canvas(modifier = Modifier.size(34.dp)) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
              color = ringTrack,
              startAngle = 135f,
              sweepAngle = 270f,
              useCenter = false,
              topLeft = Offset(inset, inset),
              size = arcSize,
              style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (gpaFraction > 0f) {
              drawArc(
                color = ringColor,
                startAngle = 135f,
                sweepAngle = 270f * gpaFraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
              )
            }
          }
          Text(
            text = "${(gpaFraction * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall.copy(
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
            ),
            color = ringColor,
            maxLines = 1,
          )
        }
      }
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = gpaVal?.let { String.format("%.2f", it) } ?: "未同步",
        style = MaterialTheme.typography.headlineSmall.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.ExtraBold,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = summary?.let { "通过 ${it.passedCourses}/${it.totalCourses} 门" } ?: "点击同步成绩",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

// ============================================================================
// 5. LAUNDRY — 洗衣房实时状态雷达 (Live Drum Progress / Machine Slot Dots)
// ============================================================================

@Composable
internal fun LaundryRadarWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val nowMs = System.currentTimeMillis()
  val activeWash = state.activeUjingSession
  val activeRun = remember(state.ujingTrackedMachines) {
    state.ujingTrackedMachines.firstOrNull { it.active && it.trackMode == UjingTrackMode.MY_ORDER }
  }
  val idleWatchCount = remember(state.ujingTrackedMachines) {
    state.ujingTrackedMachines.count { it.active && it.trackMode == UjingTrackMode.IDLE_WATCH }
  }
  val runProgress = activeRun?.resolvePhaseAndProgress(nowMs)
  val remainMin = runProgress?.remainingMinutes ?: activeWash?.remainingMinutesAt(nowMs) ?: 0
  val isRunning = (activeRun != null && runProgress != null && remainMin > 0) || (activeWash != null && remainMin > 0)

  val storeSlots = state.ujingHub.storeDevices
  val idleCount = remember(storeSlots) {
    if (storeSlots.any { it.isCategorySummary }) storeSlots.sumOf { it.idleCount } else storeSlots.count { it.isIdle }
  }
  val totalCount = remember(storeSlots) {
    if (storeSlots.any { it.isCategorySummary }) storeSlots.sumOf { it.totalCount } else storeSlots.size
  }
  val isUjingLoggedIn = state.ujingHub.isAuthenticated ||
    state.connectorHealth.any { it.id == CampusConnectorId.UJING && it.status == ConnectorStatus.HEALTHY }

  val containerColor = when {
    isRunning -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f)
    idleWatchCount > 0 -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.44f)
    else -> MaterialTheme.colorScheme.surfaceContainerLow
  }

  TguBentoCard(
    modifier = modifier,
    containerColor = containerColor,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = if (isWide) 32.dp else 28.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        WidgetCircleBadge(
          icon = Icons.Rounded.LocalLaundryService,
          tint = if (idleWatchCount > 0 && !isRunning) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "U 净洗衣房" else "U 净洗衣",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (!isWide) {
        CompactStatusDot(
          color = when {
            isRunning -> MaterialTheme.colorScheme.primary
            idleWatchCount > 0 -> MaterialTheme.colorScheme.tertiary
            totalCount > 0 && idleCount > 0 -> semantic.success
            totalCount > 0 -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.outline
          },
        )
      } else when {
        isRunning -> TguStatusPill(
          label = runProgress?.phase?.label ?: "运行中",
          dotColor = MaterialTheme.colorScheme.primary,
        )
        idleWatchCount > 0 -> TguStatusPill(
          label = "盯梢 $idleWatchCount 台",
          dotColor = MaterialTheme.colorScheme.tertiary,
        )
        totalCount > 0 -> TguStatusPill(
          label = "空 $idleCount/$totalCount",
          dotColor = if (idleCount > 0) semantic.success else MaterialTheme.colorScheme.error,
        )
        state.ujingBalance != null -> Text(
          text = state.ujingBalance.totalBalance.formatYuan(),
          style = MaterialTheme.typography.labelMedium.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    when {
      isRunning -> {
        val progress by animateFloatAsState(
          targetValue = (runProgress?.progressFraction ?: 0.5f).coerceIn(0.06f, 1f),
          animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
          label = "laundry_run_progress",
        )
        val deviceTitle = activeRun?.label ?: activeWash?.deviceLabel.orEmpty()
        Text(
          text = "剩 $remainMin 分钟",
          style = (if (isWide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge).copy(
            fontWeight = FontWeight.ExtraBold,
          ),
          color = MaterialTheme.colorScheme.onPrimaryContainer,
          maxLines = 1,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
        ) {
          Box(
            modifier = Modifier
              .fillMaxWidth(progress.coerceIn(0.06f, 1f))
              .fillMaxHeight()
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.primary),
          )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = deviceTitle.ifBlank { "洗涤任务进行中" },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      totalCount > 0 -> {
        val displayTotal = totalCount.coerceAtMost(if (isWide) 12 else 8)
        val displayIdle = ((idleCount.toFloat() / totalCount.toFloat()) * displayTotal).toInt().coerceIn(0, displayTotal)
        Text(
          text = if (idleCount > 0) "$idleCount 台空闲" else "全部占用中",
          style = (if (isWide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge).copy(
            fontWeight = FontWeight.ExtraBold,
          ),
          color = if (idleCount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
          maxLines = 1,
        )
        Spacer(modifier = Modifier.height(7.dp))
        // Machine Slot Radar Dot Matrix
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          for (i in 0 until displayTotal) {
            Box(
              modifier = Modifier
                .weight(1f)
                .height(7.dp)
                .clip(CircleShape)
                .background(
                  if (i < displayIdle) semantic.success else MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
            )
          }
        }
        Spacer(modifier = Modifier.height(5.dp))
        val footer = listOfNotNull(
          state.ujingPreferredStoreName.takeIf(String::isNotBlank),
          state.ujingBalance?.totalBalance?.formatYuan()?.let { "小票 $it" },
        ).joinToString(" · ").ifBlank { "洗烘 · 饮水 · 洗浴 · 吹风" }
        Text(
          text = footer,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      else -> {
        Text(
          text = when {
            activeWash != null -> "洗涤已完成"
            state.ujingBalance != null -> state.ujingBalance.totalBalance.formatYuan()
            isUjingLoggedIn -> "U 净已就绪"
            else -> "绑定 U 净"
          },
          style = (if (isWide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge).copy(
            fontWeight = FontWeight.ExtraBold,
          ),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = state.ujingPreferredStoreName.takeIf(String::isNotBlank)
            ?: "洗烘 · 饮水 · 洗浴 · 吹风",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

// ============================================================================
// 6. CHAOXING_TODO — DDL 紧急度清单卡 (Urgency Checklist Mini-Card)
// ============================================================================

@Composable
internal fun ChaoxingDdlChecklistWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val nowMs = System.currentTimeMillis()
  val pending = remember(state.chaoxingTodos) {
    state.chaoxingTodos
      .filter { it.isPending }
      .sortedBy { it.deadlineEpochMs ?: Long.MAX_VALUE }
  }
  val urgentCount = remember(pending, nowMs) {
    pending.count { item ->
      val dl = item.deadlineEpochMs ?: return@count false
      dl - nowMs in 0L..48L * 3600L * 1000L
    }
  }
  val signInCount = remember(state.chaoxingNotices) {
    state.chaoxingNotices.count { it.isSignInRelated }
  }
  val isAuthed = state.isChaoxingAuthenticated || state.chaoxingTodos.isNotEmpty() || state.chaoxingNotices.isNotEmpty()
  val accent = if (urgentCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary

  TguBentoCard(
    modifier = modifier,
    containerColor = if (urgentCount > 0) {
      MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.36f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerLow
    },
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = if (isWide) 32.dp else 28.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        WidgetCircleBadge(
          icon = Icons.Rounded.AssignmentTurnedIn,
          tint = accent,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = "学习通 DDL",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (!isWide) {
        CompactStatusDot(
          color = when {
            !isAuthed -> MaterialTheme.colorScheme.outline
            urgentCount > 0 -> MaterialTheme.colorScheme.error
            pending.isEmpty() -> MaterialTheme.tguSemanticColors.success
            else -> MaterialTheme.colorScheme.secondary
          },
        )
      } else if (!isAuthed) {
        TguStatusPill(label = "未登录", dotColor = MaterialTheme.colorScheme.outline)
      } else if (urgentCount > 0) {
        TguStatusPill(label = "48h 紧急 $urgentCount", dotColor = MaterialTheme.colorScheme.error)
      } else if (signInCount > 0) {
        TguStatusPill(label = "签到 $signInCount", dotColor = MaterialTheme.colorScheme.secondary)
      } else {
        TguStatusPill(
          label = if (pending.isEmpty()) "已清零" else "${pending.size} 项待交",
          dotColor = if (pending.isEmpty()) MaterialTheme.tguSemanticColors.success else MaterialTheme.colorScheme.secondary,
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (!isAuthed) {
      Text(
        text = "去登录学习通",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = "自动聚合待交作业 DDL 与签到提醒",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    } else if (pending.isEmpty()) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = MaterialTheme.tguSemanticColors.success,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = "作业已清零",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
        )
      }
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = if (signInCount > 0) "还有 $signInCount 条签到通知待查看" else "当前暂无未交作业",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    } else if (isWide) {
      // Wide: Mini 2-row DDL Checklist
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        pending.take(2).forEach { item ->
          val dl = item.deadlineEpochMs
          val isUrgent = dl != null && (dl - nowMs) in 0L..48L * 3600L * 1000L
          val barColor = if (isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
          val tagText = formatShortDeadlineTag(dl, item.deadlineText, nowMs)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
              .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(
              modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(barColor),
            )
            Text(
              text = item.title,
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            Text(
              text = tagText,
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
              ),
              color = barColor,
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }
    } else {
      // Compact: Big count + nearest DDL preview
      val nearest = pending.first()
      Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "${pending.size}",
          style = MaterialTheme.typography.headlineSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
          ),
          color = if (urgentCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "项待交",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 3.dp),
        )
      }
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = nearest.title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun formatShortDeadlineTag(deadlineEpochMs: Long?, fallbackText: String, nowMs: Long): String {
  if (deadlineEpochMs != null) {
    val diffHours = (deadlineEpochMs - nowMs) / (3600L * 1000L)
    return when {
      diffHours < 0L -> "已逾期"
      diffHours < 24L -> "${diffHours.coerceAtLeast(1L)}h内"
      diffHours < 48L -> "明天"
      else -> "${diffHours / 24L}天后"
    }
  }
  return fallbackText.takeIf { it.isNotBlank() }?.take(8) ?: "待交"
}

// ============================================================================
// 7. PARCEL_PICKUP — 撕票式快递取件码凭条 (Perforated Pickup Ticket Stub)
// ============================================================================

@Composable
internal fun ParcelPickupTicketWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val pending = remember(state.parcelPickupItems) {
    state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
  }
  val first = pending.firstOrNull()
  val dashColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)

  if (first == null) {
    TguBentoCard(
      modifier = modifier,
      contentPadding = cardPadding,
      onClick = onClick,
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = if (isWide) 32.dp else 28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
        ) {
          WidgetCircleBadge(
            icon = Icons.Rounded.Inventory2,
            tint = MaterialTheme.colorScheme.tertiary,
            size = if (isWide) 30.dp else 26.dp,
            iconSize = if (isWide) 16.dp else 14.dp,
          )
          Text(
            text = if (isWide) "快递取件凭条" else "快递取件",
            style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
              fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (isWide) {
          TguStatusPill(label = "暂无待取", dotColor = MaterialTheme.colorScheme.outline)
        } else {
          CompactStatusDot(color = MaterialTheme.colorScheme.outline)
        }
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = if (isWide) "暂无待取快递" else "暂无待取",
        style = MaterialTheme.typography.titleLarge.copy(
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = (-0.3).sp,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = if (isWide) "菜鸟 · 淘宝 · 拼多多身份码" else "菜鸟 · 淘宝 · 拼多多",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    return
  }

  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    if (isWide) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Left ticket body: Hero Pickup Code
        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            WidgetCircleBadge(
              icon = Icons.Rounded.Inventory2,
              tint = MaterialTheme.colorScheme.tertiary,
              size = 26.dp,
              iconSize = 14.dp,
            )
            Text(
              text = first.stationName.ifBlank { "校园驿站" },
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = first.pickupCode,
            style = MaterialTheme.typography.headlineMedium.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 0.8.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (pending.size > 1) {
            val second = pending[1]
            Spacer(modifier = Modifier.height(3.dp))
            Text(
              text = "另含 ${second.pickupCode}" + if (pending.size > 2) " 等 ${pending.size - 1} 件" else "",
              style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        // Vertical dashed ticket perforation line
        Canvas(
          modifier = Modifier
            .padding(horizontal = 12.dp)
            .width(1.dp)
            .fillMaxHeight(),
        ) {
          drawLine(
            color = dashColor,
            start = Offset(0f, 0f),
            end = Offset(0f, size.height),
            strokeWidth = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
          )
        }

        // Right ticket stub: Count + Platform
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
          modifier = Modifier.width(64.dp),
        ) {
          Text(
            text = "${pending.size}",
            style = MaterialTheme.typography.headlineMedium.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.ExtraBold,
            ),
            color = MaterialTheme.colorScheme.tertiary,
          )
          Text(
            text = "件待取",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
            contentColor = MaterialTheme.colorScheme.tertiary,
          ) {
            Text(
              text = first.platform.displayName,
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }
    } else {
      // Compact Ticket Stub — harmonized with sibling Bento dark/light glass cards
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          WidgetCircleBadge(
            icon = Icons.Rounded.Inventory2,
            tint = MaterialTheme.colorScheme.tertiary,
            size = 26.dp,
            iconSize = 14.dp,
          )
          Text(
            text = "快递",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        TguStatusPill(
          label = "${pending.size} 件",
          dotColor = MaterialTheme.colorScheme.tertiary,
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = first.pickupCode,
        style = MaterialTheme.typography.headlineSmall.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = (-0.2).sp,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(5.dp))
      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(1.dp),
      ) {
        drawLine(
          color = dashColor,
          start = Offset(0f, 0f),
          end = Offset(size.width, 0f),
          strokeWidth = 1.2.dp.toPx(),
          pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
        )
      }
      Spacer(modifier = Modifier.height(5.dp))
      Text(
        text = first.stationName.ifBlank { first.platform.displayName },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun CompactStatusDot(color: Color) {
  Box(
    modifier = Modifier
      .size(16.dp)
      .clip(CircleShape)
      .background(color.copy(alpha = 0.16f)),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .size(7.dp)
        .clip(CircleShape)
        .background(color),
    )
  }
}

@Composable
private fun WidgetCircleBadge(
  icon: ImageVector,
  tint: Color,
  size: Dp = 30.dp,
  iconSize: Dp = 16.dp,
) {
  Surface(
    shape = CircleShape,
    color = tint.copy(alpha = 0.14f),
    contentColor = tint,
    modifier = Modifier.size(size),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(iconSize),
      )
    }
  }
}
