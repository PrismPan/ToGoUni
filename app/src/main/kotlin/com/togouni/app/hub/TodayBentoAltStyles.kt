package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.stripCampusName
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val ALT_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

// ============================================================================
// NEXT_CLASS Alternate Styles: BIG_CLOCK & DAY_LIST
// ============================================================================

@Composable
internal fun NextClassBigClockWidget(
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime = LocalDateTime.now(ALT_CHINA_ZONE),
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val today = now.toLocalDate()
  val isToday = upcoming != null && upcoming.startDateTime.toLocalDate() == today
  val dayTag = upcoming?.let { if (isToday) "今天" else weekdayLabel(it.session.dayOfWeek) } ?: "第${state.currentWeek}周"

  TguBentoCard(
    modifier = modifier,
    containerColor = if (upcoming != null) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f)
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
        AltCircleBadge(
          icon = Icons.Rounded.Schedule,
          tint = MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "下一节课" else "下节课",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.SemiBold,
          ),
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      TguStatusPill(label = dayTag, dotColor = MaterialTheme.colorScheme.primary)
    }
    Spacer(modifier = Modifier.height(if (isWide) 10.dp else 8.dp))
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text(
          text = upcoming?.startTimeText ?: "--:--",
          style = MaterialTheme.typography.displaySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1).sp,
          ),
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = upcoming?.session?.courseName ?: if (state.courses.isEmpty()) "尚未导入课表" else "本周课程已结束",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = upcoming?.let { "${it.session.locationDisplay} · 第 ${it.session.startPeriod}-${it.session.endPeriod} 节" }
              ?: "轻触查看完整课表",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    } else {
      Text(
        text = upcoming?.startTimeText ?: "--:--",
        style = MaterialTheme.typography.headlineMedium.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.ExtraBold,
        ),
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = upcoming?.session?.courseName ?: "本周无课",
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = upcoming?.session?.locationDisplay ?: "第 ${state.currentWeek} 周",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
internal fun NextClassDayListWidget(
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime = LocalDateTime.now(ALT_CHINA_ZONE),
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val today = now.toLocalDate()
  val nowTime = now.toLocalTime()
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val remainingToday = remember(state.courses, state.currentWeek, today, bellByPeriod, nowTime) {
    state.courses
      .filter { it.isActiveInWeek(state.currentWeek) && it.dayOfWeek == today.dayOfWeek.value }
      .sortedBy { it.startPeriod }
      .filter { session ->
        val endStr = bellByPeriod[session.endPeriod]?.endTime ?: return@filter true
        val endTime = runCatching { LocalTime.parse(endStr) }.getOrNull() ?: return@filter true
        !nowTime.isAfter(endTime)
      }
  }

  TguBentoCard(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        AltCircleBadge(
          icon = Icons.Rounded.Schedule,
          tint = MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "今日连排课表" else "今日课表",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      TguStatusPill(
        label = if (remainingToday.isEmpty()) "已毕" else "余${remainingToday.size}节",
        dotColor = MaterialTheme.colorScheme.primary,
      )
    }
    Spacer(modifier = Modifier.height(10.dp))
    if (remainingToday.isEmpty()) {
        Text(
          text = upcoming?.let { "下节：${weekdayLabel(it.session.dayOfWeek)} ${it.startTimeText} ${it.session.courseName}" }
            ?: "今天没有剩余课程",
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
    } else {
      val maxRows = if (isWide) 3 else 2
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        remainingToday.take(maxRows).forEachIndexed { idx, session ->
          val startStr = bellByPeriod[session.startPeriod]?.startTime ?: "第${session.startPeriod}节"
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(
                if (idx == 0) MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
              )
              .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = startStr,
              style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
              ),
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = session.courseName,
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            if (isWide) {
              Text(
                text = session.locationDisplay,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

// ============================================================================
// CAMPUS_CARD Alternate Styles: DUAL_SPLIT & QUICK_PAY
// ============================================================================

@Composable
internal fun CampusCardDualSplitWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val balanceText = state.wallet?.totalAssets?.formatYuan() ?: "未绑定"
  val kwhText = state.savedElectricity?.summaryValue?.let(::formatElectricityKwh)?.takeIf(String::isNotBlank) ?: "去查电费"
  val cleanRoom = state.savedElectricity?.roomLabel?.let(::stripCampusName)?.takeIf(String::isNotBlank) ?: "宿舍电费"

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
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AltCircleBadge(Icons.Rounded.AccountBalanceWallet, MaterialTheme.colorScheme.secondary, 26.dp, 14.dp)
            Text("校园卡余额", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = balanceText,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Box(
          modifier = Modifier
            .padding(horizontal = 12.dp)
            .width(1.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        )
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AltCircleBadge(Icons.Rounded.Bolt, MaterialTheme.colorScheme.tertiary, 26.dp, 14.dp)
            Text(
              text = cleanRoom,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = kwhText,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    } else {
      // Compact vertical split: Balance + Electricity
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AltCircleBadge(Icons.Rounded.AccountBalanceWallet, MaterialTheme.colorScheme.secondary, 26.dp, 14.dp)
        Text("余额 · 电费", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = balanceText,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
        Text(
          text = kwhText,
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.tertiary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
internal fun CampusCardQuickPayWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onOpenPayCode: () -> Unit,
  onClick: () -> Unit,
) {
  val view = LocalView.current
  val balanceText = state.wallet?.totalAssets?.formatYuan() ?: "未绑定"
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
        AltCircleBadge(
          icon = Icons.Rounded.AccountBalanceWallet,
          tint = MaterialTheme.colorScheme.secondary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "校园一卡通" else "一卡通",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.SemiBold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.width(4.dp))
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
          .clip(CircleShape)
          .tguBounceClick(pressedScale = 0.92f) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenPayCode()
          },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = if (isWide) 10.dp else 8.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(13.dp))
          Text("付款码", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
        }
      }
    }
    Spacer(modifier = Modifier.height(10.dp))
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Text(
          text = balanceText,
          style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "校园卡余额 · 点右上角直出付款码",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    } else {
      Text(
        text = balanceText,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = "校园卡余额",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

// ============================================================================
// GPA Alternate Styles: CREDIT_BAR & MINIMAL
// ============================================================================

@Composable
internal fun GpaCreditBarWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val summary = state.gpaSummary
  val modules = state.jwxsAcademic.planModules
  val planSummary = remember(modules) { JwxsAcademicAnalyzer.summarizePlanCredits(modules) }
  val req = planSummary.totalRequiredCredits
  val earned = planSummary.totalEarnedCredits
  val targetRatio = if (req > 0.0) (earned / req).toFloat().coerceIn(0f, 1f) else {
    if (summary != null && summary.totalCourses > 0) (summary.passedCourses.toFloat() / summary.totalCourses).coerceIn(0f, 1f) else 0f
  }
  val ratio by animateFloatAsState(
    targetValue = targetRatio,
    animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
    label = "gpa_credit_bar",
  )

  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        AltCircleBadge(
          icon = Icons.Rounded.School,
          tint = MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "培养方案学分" else "学分进度",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (isWide) {
        TguStatusPill(
          label = summary?.let { String.format("GPA %.2f", it.gpa) } ?: "未同步",
          dotColor = MaterialTheme.colorScheme.primary,
        )
      } else {
        AltCompactStatusDot(color = MaterialTheme.colorScheme.primary)
      }
    }
    Spacer(modifier = Modifier.height(10.dp))
    Text(
      text = if (req > 0.0) String.format("%.1f / %.0f 学分", earned, req)
      else summary?.let { "${it.passedCourses}/${it.totalCourses} 门" } ?: "同步学业进度",
      style = (if (isWide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium).copy(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.ExtraBold,
      ),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(7.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(ratio.coerceAtLeast(if (ratio > 0f) 0.05f else 0f))
          .fillMaxHeight()
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.primary),
      )
    }
  }
}

@Composable
internal fun GpaMinimalWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val summary = state.gpaSummary
  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        AltCircleBadge(
          icon = Icons.Rounded.School,
          tint = MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "学业绩点" else "绩点",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.SemiBold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (isWide && summary != null && summary.termCode.isNotBlank()) {
        TguStatusPill(label = summary.termCode, dotColor = MaterialTheme.colorScheme.primary)
      }
    }
    Spacer(modifier = Modifier.height(6.dp))
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Text(
          text = summary?.let { String.format("%.2f", it.gpa) } ?: "--",
          style = MaterialTheme.typography.displaySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
          ),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
        )
        Text(
          text = summary?.let { "已通过 ${it.passedCourses}/${it.totalCourses} 门" } ?: "轻触同步教务绩点",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
    } else {
      Text(
        text = summary?.let { String.format("%.2f", it.gpa) } ?: "--",
        style = MaterialTheme.typography.headlineMedium.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.ExtraBold,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = summary?.termCode?.takeIf(String::isNotBlank) ?: "教务绩点",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

// ============================================================================
// LAUNDRY Alternate Style: WALLET_SCAN
// ============================================================================

@Composable
internal fun LaundryWalletScanWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onQuickScanUjing: () -> Unit,
  onClick: () -> Unit,
) {
  val view = LocalView.current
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
        AltCircleBadge(
          icon = Icons.Rounded.LocalLaundryService,
          tint = MaterialTheme.colorScheme.primary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "U 净生活" else "U 净",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.SemiBold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.width(4.dp))
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
          .clip(CircleShape)
          .tguBounceClick(pressedScale = 0.92f) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onQuickScanUjing()
          },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = if (isWide) 10.dp else 8.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(13.dp))
          Text("扫码", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
        }
      }
    }
    Spacer(modifier = Modifier.height(10.dp))
    if (isWide) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Text(
          text = state.ujingBalance?.totalBalance?.formatYuan() ?: "U 净小票",
          style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = state.ujingPreferredStoreName.takeIf(String::isNotBlank) ?: "点右上角直扫洗烘/饮水/吹风",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    } else {
      Text(
        text = state.ujingBalance?.totalBalance?.formatYuan() ?: "U 净小票",
        style = MaterialTheme.typography.headlineSmall.copy(
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = (-0.4).sp,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = state.ujingPreferredStoreName.takeIf(String::isNotBlank) ?: "扫码直达设备",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

// ============================================================================
// CHAOXING_TODO Alternate Style: FOCUS_ONE
// ============================================================================

@Composable
internal fun ChaoxingFocusOneWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val nowMs = System.currentTimeMillis()
  val nearest = remember(state.chaoxingTodos) {
    state.chaoxingTodos
      .filter { it.isPending }
      .minByOrNull { it.deadlineEpochMs ?: Long.MAX_VALUE }
  }
  val dl = nearest?.deadlineEpochMs
  val diffHours = if (dl != null) (dl - nowMs) / (3600L * 1000L) else null
  val isUrgent = diffHours != null && diffHours in 0L..48L
  val accent = if (isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary

  TguBentoCard(
    modifier = modifier,
    containerColor = if (isUrgent) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.40f)
    else MaterialTheme.colorScheme.surfaceContainerLow,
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
        AltCircleBadge(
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
      if (isWide) {
        TguStatusPill(
          label = if (nearest == null) "已清零" else "最紧急 DDL",
          dotColor = if (nearest == null) MaterialTheme.tguSemanticColors.success else accent,
        )
      } else {
        AltCompactStatusDot(color = if (nearest == null) MaterialTheme.tguSemanticColors.success else accent)
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    if (nearest == null) {
      Text(
        text = "0 项待交",
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
      )
      Text(
        text = "当前暂无未交作业",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    } else {
      val heroTime = when {
        diffHours == null -> "待提交"
        diffHours < 0L -> "已逾期"
        diffHours < 24L -> "${diffHours.coerceAtLeast(1L)} 小时"
        else -> "${diffHours / 24L} 天"
      }
      if (isWide) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = heroTime,
            style = MaterialTheme.typography.headlineMedium.copy(
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.ExtraBold,
            ),
            color = accent,
            maxLines = 1,
          )
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = nearest.title,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = nearest.courseName.ifBlank { nearest.deadlineText.ifBlank { "点击查看详情" } },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      } else {
        Text(
          text = heroTime,
          style = MaterialTheme.typography.headlineSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
          ),
          color = accent,
          maxLines = 1,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = nearest.title,
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

// ============================================================================
// PARCEL_PICKUP Alternate Style: CODE_WALL
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ParcelCodeWallWidget(
  state: TguHubUiState,
  isWide: Boolean,
  cardPadding: Dp,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  val pending = remember(state.parcelPickupItems) {
    state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
  }

  TguBentoCard(
    modifier = modifier,
    contentPadding = cardPadding,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 8.dp else 6.dp),
      ) {
        AltCircleBadge(
          icon = Icons.Rounded.Inventory2,
          tint = MaterialTheme.colorScheme.tertiary,
          size = if (isWide) 30.dp else 26.dp,
          iconSize = if (isWide) 16.dp else 14.dp,
        )
        Text(
          text = if (isWide) "取件码胶囊墙" else "快递取件",
          style = (if (isWide) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Bold,
          ),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (isWide) {
        TguStatusPill(
          label = if (pending.isEmpty()) "暂无待取" else "${pending.size} 件待取",
          dotColor = if (pending.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.tertiary,
        )
      } else {
        AltCompactStatusDot(color = if (pending.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.tertiary)
      }
    }
    Spacer(modifier = Modifier.height(10.dp))
    if (pending.isEmpty()) {
      Text(
        text = if (isWide) "暂无待取快递" else "暂无待取",
        style = MaterialTheme.typography.titleLarge.copy(
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = (-0.3).sp,
        ),
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = if (isWide) "菜鸟 · 淘宝 · 拼多多身份码" else "菜鸟 · 淘宝 · 拼多多",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    } else {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        pending.take(if (isWide) 4 else 2).forEach { item ->
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSurface,
          ) {
            Text(
              text = item.pickupCode,
              style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
              ),
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AltCompactStatusDot(color: Color) {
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
private fun AltCircleBadge(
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
      Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(iconSize))
    }
  }
}
