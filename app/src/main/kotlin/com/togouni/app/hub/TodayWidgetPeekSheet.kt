package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.ParcelWaybillStatus
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.stripCampusName
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val PEEK_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val PEEK_KWH_REGEX = Regex("""(\d+(?:\.\d+)?)""")

/**
 * Bespoke lightweight quick-peek drawers for Today home widgets.
 * Gives each widget a distinct 5-second glanceable & actionable experience instead of duplicating
 * the full CampusHub workbenches, while always offering a 1-tap bridge into the latest V2.0 full workbench.
 */
@Composable
internal fun TodayWidgetPeekSheetContent(
  widgetType: TodayWidgetType,
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime = LocalDateTime.now(PEEK_CHINA_ZONE),
  hiddenSections: Set<String> = emptySet(),
  onDismiss: () -> Unit,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenTimetable: () -> Unit,
  onOpenSecondaryService: (CampusConnectorId) -> Unit,
  onShowBanner: (String) -> Unit,
) {
  when (widgetType) {
    TodayWidgetType.NEXT_CLASS -> NextClassPeekSheet(
      state = state,
      upcoming = upcoming,
      now = now,
      hiddenSections = hiddenSections,
      onOpenTimetable = {
        onDismiss()
        onOpenTimetable()
      },
      onOpenJwxs = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.JWXS)
      },
    )
    TodayWidgetType.CAMPUS_CARD -> CampusCardPeekSheet(
      state = state,
      hiddenSections = hiddenSections,
      onOpenPayCode = {
        onDismiss()
        onOpenPayCode()
      },
      onOpenAuthCode = {
        onDismiss()
        onOpenAuthCode()
      },
      onOpenFullCard = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.WXYKT)
      },
    )
    TodayWidgetType.GPA -> GpaPeekSheet(
      state = state,
      hiddenSections = hiddenSections,
      onOpenJwxs = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.JWXS)
      },
    )
    TodayWidgetType.LAUNDRY -> LaundryPeekSheet(
      state = state,
      hiddenSections = hiddenSections,
      onQuickScan = {
        onDismiss()
        onQuickScanUjing()
      },
      onOpenFullUjing = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.UJING)
      },
    )
    TodayWidgetType.CHAOXING_TODO -> ChaoxingPeekSheet(
      state = state,
      hiddenSections = hiddenSections,
      onOpenFullChaoxing = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.CHAOXING)
      },
    )
    TodayWidgetType.PARCEL_PICKUP -> ParcelPeekSheet(
      state = state,
      hiddenSections = hiddenSections,
      onShowBanner = onShowBanner,
      onOpenFullParcel = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.PARCEL)
      },
    )
    TodayWidgetType.QUICK_ACTIONS -> Unit
  }
}

// ============================================================================
// 1. 下一节课 · 今日行程登机牌抽屉
// ============================================================================

@Composable
private fun NextClassPeekSheet(
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime,
  hiddenSections: Set<String>,
  onOpenTimetable: () -> Unit,
  onOpenJwxs: () -> Unit,
) {
  val today = now.toLocalDate()
  val nowTime = now.toLocalTime()
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val todaySessions = remember(state.courses, state.currentWeek, today) {
    state.courses
      .filter { it.isActiveInWeek(state.currentWeek) && it.dayOfWeek == today.dayOfWeek.value }
      .sortedBy { it.startPeriod }
  }
  val upcomingExams = remember(state.savedJwxsExams) {
    val nowMs = System.currentTimeMillis()
    state.savedJwxsExams.filter { (it.startEpochMs ?: Long.MAX_VALUE) >= nowMs }.take(2)
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 560.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.Schedule,
        tint = MaterialTheme.colorScheme.primary,
        title = "今日行程登机牌",
        subtitle = "第 ${state.currentWeek} 周 · ${weekdayLabel(today.dayOfWeek.value)} · 共 ${todaySessions.size} 节课",
      )
    }

    if ("TIMELINE" !in hiddenSections) {
    if (todaySessions.isEmpty()) {
      item {
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          contentPadding = 18.dp,
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
              contentColor = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(22.dp))
              }
            }
            Text(
              text = if (state.courses.isEmpty()) "尚未同步教务课表" else "今天没有排课，自由安排吧",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            if (upcoming != null) {
              Text(
                text = "下一节：${weekdayLabel(upcoming.session.dayOfWeek)} ${upcoming.startTimeText} · ${upcoming.session.courseName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    } else {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          todaySessions.forEach { session ->
            val startStr = bellByPeriod[session.startPeriod]?.startTime.orEmpty()
            val endStr = bellByPeriod[session.endPeriod]?.endTime.orEmpty()
            val endTime = runCatching { LocalTime.parse(endStr) }.getOrNull()
            val isDone = endTime != null && nowTime.isAfter(endTime)
            val isNext = upcoming?.session?.id == session.id && upcoming.startDateTime.toLocalDate() == today
            val countdownLabel = if (isNext && upcoming != null) {
              formatCourseCountdown(now, upcoming.startDateTime)
            } else {
              null
            }
            val accent = when {
              isNext -> MaterialTheme.colorScheme.primary
              isDone -> MaterialTheme.colorScheme.outlineVariant
              else -> MaterialTheme.colorScheme.secondary
            }
            TguBentoCard(
              containerColor = if (isNext) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
              } else {
                MaterialTheme.colorScheme.surfaceContainerLow
              },
              contentPadding = 12.dp,
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = session.courseName,
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                      color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    when {
                      isNext && countdownLabel != null -> Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                      ) {
                        Text(
                          text = countdownLabel,
                          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                          maxLines = 1,
                          softWrap = false,
                          modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                      }
                      isDone -> Text(
                        text = "已结束",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                      else -> Text(
                        text = "第${session.startPeriod}-${session.endPeriod}节",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  Text(
                    text = listOfNotNull(
                      if (startStr.isNotBlank() && endStr.isNotBlank()) "$startStr–$endStr" else null,
                      session.locationDisplay.takeIf(String::isNotBlank),
                      session.teacherName.takeIf(String::isNotBlank),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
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
    }

    if ("EXAMS" !in hiddenSections && upcomingExams.isNotEmpty()) {
      item {
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f),
          contentPadding = 12.dp,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.EventNote,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "近期考试提醒",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          upcomingExams.forEach { exam ->
            Text(
              text = "• ${exam.courseName} · ${exam.timeText.ifBlank { "待定" }} ${exam.place}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    if ("TIMELINE" in hiddenSections && "EXAMS" in hiddenSections) {
      item { PeekAllHiddenCard() }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onOpenTimetable,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("完整周课表", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(
          onClick = onOpenJwxs,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("教务中心", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
          Spacer(modifier = Modifier.width(4.dp))
          Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
        }
      }
    }
  }
}

// ============================================================================
// 2. 校园一卡通 · 一卡通极速钱包抽屉
// ============================================================================

@Composable
private fun CampusCardPeekSheet(
  state: TguHubUiState,
  hiddenSections: Set<String>,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onOpenFullCard: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val wallet = state.wallet
  val cleanRoom = state.savedElectricity?.roomLabel?.let(::stripCampusName)?.takeIf(String::isNotBlank)
  val rawKwh = state.savedElectricity?.summaryValue.orEmpty()
  val formattedKwh = rawKwh.let(::formatElectricityKwh).takeIf(String::isNotBlank)
  val numericKwh = PEEK_KWH_REGEX.find(rawKwh)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
  val recentTxns = remember(state.transactions) { state.transactions.take(3) }

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 580.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.AccountBalanceWallet,
        tint = MaterialTheme.colorScheme.secondary,
        title = "一卡通极速钱包",
        subtitle = wallet?.cardName?.takeIf(String::isNotBlank) ?: "余额 · 亮码 · 电费 · 近 3 笔账单",
      )
    }

    // Physical Card Hero
    if ("WALLET" !in hiddenSections) {
    item {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
        contentPadding = 16.dp,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "校园卡总资产",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (wallet != null) {
            TguStatusPill(
              label = if (wallet.isLost || wallet.isFrozen) "状态异常" else "卡片正常",
              dotColor = if (wallet.isLost || wallet.isFrozen) MaterialTheme.colorScheme.error else semantic.success,
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = wallet?.totalAssets?.formatYuan() ?: "未绑定一卡通",
          style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (wallet != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            MiniWalletChip("卡内", wallet.cardBalance.formatYuan(), Modifier.weight(1f))
            MiniWalletChip("过渡", wallet.unsettleAmount.formatYuan(), Modifier.weight(1f))
            MiniWalletChip("电子", wallet.eAccountBalance.formatYuan(), Modifier.weight(1f))
          }
        }
      }
    }
    }

    // Instant Code Dual Buttons
    if ("CODES" !in hiddenSections) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onOpenPayCode,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("付款码")
        }
        FilledTonalButton(
          onClick = onOpenAuthCode,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("身份码")
        }
      }
    }
    }

    // Dorm Electricity Quick Strip
    if ("ELECTRICITY" !in hiddenSections && formattedKwh != null) {
      item {
        val alertThreshold = state.electricityAlertThreshold.coerceAtLeast(5).toDouble()
        val isLow = numericKwh != null && numericKwh < alertThreshold
        val accent = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
        TguBentoCard(contentPadding = 14.dp) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .width(3.5.dp)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(accent),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = cleanRoom ?: "宿舍剩余电量",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = formattedKwh,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
              )
            }
            if (numericKwh != null) {
              Text(
                text = String.format("约 ¥%.2f", numericKwh * 0.5),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }

    // Latest 3 Transactions Mini-Receipt
    if ("TRANSACTIONS" !in hiddenSections && recentTxns.isNotEmpty()) {
      item {
        TguBentoCard(contentPadding = 14.dp) {
          Text(
            text = "最近 3 笔消费",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            recentTxns.forEach { txn ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = txn.merchantName.ifBlank { txn.typeName },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = txn.occurredAt,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = txn.amount.formatSigned(txn.isIncome),
                  style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                  ),
                  color = if (txn.isIncome) semantic.success else MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }

    if (listOf("WALLET", "CODES", "ELECTRICITY", "TRANSACTIONS").all { it in hiddenSections }) {
      item { PeekAllHiddenCard() }
    }

    item {
      PeekFullWorkbenchButton(
        label = "进入完整一卡通与充交电费",
        onClick = onOpenFullCard,
      )
    }
  }
}

@Composable
private fun MiniWalletChip(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(
        text = value,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

// ============================================================================
// 3. 学业绩点 · 学业罗盘速览抽屉
// ============================================================================

@Composable
private fun GpaPeekSheet(
  state: TguHubUiState,
  hiddenSections: Set<String>,
  onOpenJwxs: () -> Unit,
) {
  val summary = state.gpaSummary
  val gpaVal = summary?.gpa
  val maxScale = if (gpaVal != null && gpaVal > 4.0) 5.0f else 4.0f
  val gpaFraction = if (gpaVal != null) (gpaVal.toFloat() / maxScale).coerceIn(0f, 1f) else 0f
  val recentGrades = remember(state.jwxsAcademic.grades) {
    val published = state.jwxsAcademic.grades.filter { it.hasPublishedScore }
    (published.ifEmpty { state.jwxsAcademic.grades }).take(4)
  }
  val planModules = state.jwxsAcademic.planModules
  val planSummary = remember(planModules) { JwxsAcademicAnalyzer.summarizePlanCredits(planModules) }
  val totalReqCredits = planSummary.totalRequiredCredits
  val totalEarnedCredits = planSummary.totalEarnedCredits
  val ringTrack = MaterialTheme.colorScheme.surfaceContainerHighest
  val ringColor = MaterialTheme.colorScheme.primary

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 560.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.School,
        tint = MaterialTheme.colorScheme.primary,
        title = "学业罗盘速览",
        subtitle = summary?.termCode?.takeIf(String::isNotBlank)?.let { "当前学期：$it" } ?: "绩点 · 近期成绩 · 培养方案进度",
      )
    }

    if ("COMPASS" !in hiddenSections) {
    item {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
        contentPadding = 16.dp,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Box(modifier = Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(84.dp)) {
              val stroke = 8.dp.toPx()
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
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = gpaVal?.let { String.format("%.2f", it) } ?: "--",
                style = MaterialTheme.typography.titleLarge.copy(
                  fontFamily = FontFamily.Monospace,
                  fontWeight = FontWeight.ExtraBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "/ ${maxScale.toInt()}.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = summary?.let { "已通过 ${it.passedCourses} / ${it.totalCourses} 门课程" } ?: "尚未同步教务成绩",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (totalReqCredits > 0.0) {
              val creditRatio = (totalEarnedCredits / totalReqCredits).toFloat().coerceIn(0f, 1f)
              Text(
                text = String.format("培养方案学分 %.1f / %.1f", totalEarnedCredits, totalReqCredits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(6.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth(creditRatio)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                )
              }
            } else {
              Text(
                text = "可在教务中心查看绩点模拟器、成绩明细与培养方案。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
    }

    if ("GRADES" !in hiddenSections && recentGrades.isNotEmpty()) {
      item {
        TguBentoCard(contentPadding = 14.dp) {
          Text(
            text = "近期成绩速览",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            recentGrades.forEach { grade ->
              val scoreColor = when {
                !grade.hasPublishedScore -> MaterialTheme.colorScheme.outline
                !grade.isPassed -> MaterialTheme.colorScheme.error
                (grade.scoreNumeric ?: 0.0) >= 85.0 -> MaterialTheme.tguSemanticColors.success
                else -> MaterialTheme.colorScheme.primary
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = grade.courseName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "${grade.credit} 学分 · ${grade.displayTermLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                  shape = CircleShape,
                  color = scoreColor.copy(alpha = 0.14f),
                  contentColor = scoreColor,
                ) {
                  Text(
                    text = if (!grade.hasPublishedScore) "待出分" else grade.scoreText.ifBlank { grade.gpa?.toString() ?: "--" },
                    style = MaterialTheme.typography.labelMedium.copy(
                      fontFamily = FontFamily.Monospace,
                      fontWeight = FontWeight.Bold,
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    if ("COMPASS" in hiddenSections && "GRADES" in hiddenSections) {
      item { PeekAllHiddenCard() }
    }

    item {
      PeekFullWorkbenchButton(
        label = "打开教务成绩与培养方案",
        onClick = onOpenJwxs,
      )
    }
  }
}

// ============================================================================
// 4. U 净生活 · 洗衣房雷达与极速操控抽屉
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaundryPeekSheet(
  state: TguHubUiState,
  hiddenSections: Set<String>,
  onQuickScan: () -> Unit,
  onOpenFullUjing: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val nowMs = System.currentTimeMillis()
  val activeWash = state.activeUjingSession
  val activeRun = remember(state.ujingTrackedMachines) {
    state.ujingTrackedMachines.firstOrNull { it.active && it.trackMode == UjingTrackMode.MY_ORDER }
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

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 560.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.LocalLaundryService,
        tint = MaterialTheme.colorScheme.primary,
        title = "U 净洗衣房速览",
        subtitle = listOfNotNull(
          state.ujingPreferredStoreName.takeIf(String::isNotBlank),
          state.ujingBalance?.totalBalance?.formatYuan()?.let { "小票余额 $it" },
        ).joinToString(" · ").ifBlank { "洗烘 · 饮水 · 洗浴 · 吹风极速入口" },
      )
    }

    if ("ACTIVE_WASH" !in hiddenSections && isRunning) {
      item {
        val progress = runProgress?.progressFraction ?: 0.5f
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
          contentPadding = 16.dp,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = activeRun?.label ?: activeWash?.deviceLabel.orEmpty().ifBlank { "当前洗涤设备" },
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            TguStatusPill(
              label = runProgress?.phase?.label ?: "运行中",
              dotColor = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = "预计剩余 $remainMin 分钟",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(10.dp))
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(8.dp)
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
        }
      }
    }

    if ("RADAR" !in hiddenSections && (storeSlots.isNotEmpty() || state.ujingPreferredStoreName.isNotBlank())) {
      item {
        TguBentoCard(contentPadding = 14.dp) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = state.ujingPreferredStoreName.ifBlank { "已选洗衣房雷达" },
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            TguStatusPill(
              label = if (storeSlots.isNotEmpty()) "空 $idleCount / $totalCount 台" else "同步中…",
              dotColor = when {
                storeSlots.isEmpty() -> MaterialTheme.colorScheme.primary
                idleCount > 0 -> semantic.success
                else -> MaterialTheme.colorScheme.error
              },
            )
          }
          Spacer(modifier = Modifier.height(10.dp))
          if (storeSlots.isEmpty()) {
            Text(
              text = "正在获取洗衣房实时空位…",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              storeSlots.take(12).forEach { slot ->
                val isFree = if (slot.isCategorySummary) slot.idleCount > 0 else slot.isIdle
                val label = if (slot.isCategorySummary) {
                  "${slot.deviceName} ${slot.idleCount}/${slot.totalCount}"
                } else {
                  slot.deviceName.ifBlank { "#${slot.deviceNo}" }
                }
                Surface(
                  shape = CircleShape,
                  color = if (isFree) semantic.success.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                  contentColor = if (isFree) semantic.success else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    maxLines = 1,
                  )
                }
              }
            }
          }
        }
      }
    }

    if ("ACTIVE_WASH" in hiddenSections && "RADAR" in hiddenSections) {
      item { PeekAllHiddenCard() }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onQuickScan,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(5.dp))
          Text("扫设备码", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(
          onClick = onOpenFullUjing,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("U 净全功能", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
          Spacer(modifier = Modifier.width(4.dp))
          Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
        }
      }
    }
  }
}

// ============================================================================
// 5. 学习通待办 · DDL 作战指挥板抽屉
// ============================================================================

@Composable
private fun ChaoxingPeekSheet(
  state: TguHubUiState,
  hiddenSections: Set<String>,
  onOpenFullChaoxing: () -> Unit,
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
  val recentAlerts = remember(state.chaoxingNotices) {
    state.chaoxingNotices.filter { it.isSignInRelated || it.isExamRelated }.take(2)
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 580.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.AssignmentTurnedIn,
        tint = if (urgentCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        title = "DDL 作战指挥板",
        subtitle = "待交 ${pending.size} 项 · 48h 紧急 $urgentCount 项 · 签到/考试提醒 ${recentAlerts.size} 条",
      )
    }

    if ("DDL_LIST" !in hiddenSections) {
    if (pending.isEmpty()) {
      item {
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          contentPadding = 18.dp,
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.tguSemanticColors.success.copy(alpha = 0.14f),
              contentColor = MaterialTheme.tguSemanticColors.success,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(22.dp))
              }
            }
            Text(
              text = if (state.isChaoxingAuthenticated) "当前待交作业已清零" else "尚未登录学习通",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
              text = "进入完整工作台可查看全部课程、签到雷达与历史通知。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          pending.take(5).forEach { item ->
            val dl = item.deadlineEpochMs
            val isUrgent = dl != null && (dl - nowMs) in 0L..48L * 3600L * 1000L
            val accent = if (isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            TguBentoCard(
              containerColor = if (isUrgent) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.36f)
              } else {
                MaterialTheme.colorScheme.surfaceContainerLow
              },
              contentPadding = 12.dp,
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = listOfNotNull(
                      item.courseName.takeIf(String::isNotBlank),
                      item.deadlineText.takeIf(String::isNotBlank),
                    ).joinToString(" · ").ifBlank { item.displayStatusLabel },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                  shape = CircleShape,
                  color = accent.copy(alpha = 0.14f),
                  contentColor = accent,
                ) {
                  Text(
                    text = formatPeekDeadline(dl, nowMs),
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontFamily = FontFamily.Monospace,
                      fontWeight = FontWeight.Bold,
                    ),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  )
                }
              }
            }
          }
        }
      }
    }
    }

    if ("NOTICES" !in hiddenSections && recentAlerts.isNotEmpty()) {
      item {
        TguBentoCard(contentPadding = 12.dp) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
            Text(
              text = "签到 / 考试提醒",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          recentAlerts.forEach { notice ->
            Text(
              text = "• ${notice.title} ${notice.publishedAt}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    if ("DDL_LIST" in hiddenSections && "NOTICES" in hiddenSections) {
      item { PeekAllHiddenCard() }
    }

    item {
      PeekFullWorkbenchButton(
        label = "进入学习通全功能（签到 / 课程 / 通知）",
        onClick = onOpenFullChaoxing,
      )
    }
  }
}

private fun formatPeekDeadline(deadlineEpochMs: Long?, nowMs: Long): String {
  if (deadlineEpochMs == null) return "待交"
  val diffHours = (deadlineEpochMs - nowMs) / (3600L * 1000L)
  return when {
    diffHours < 0L -> "已逾期"
    diffHours < 24L -> "${diffHours.coerceAtLeast(1L)}h内"
    diffHours < 48L -> "明天"
    else -> "${diffHours / 24L}天后"
  }
}

// ============================================================================
// 6. 快递待取 · 驿站取件大字报凭条抽屉
// ============================================================================

@Composable
private fun ParcelPeekSheet(
  state: TguHubUiState,
  hiddenSections: Set<String>,
  onShowBanner: (String) -> Unit,
  onOpenFullParcel: () -> Unit,
) {
  val view = LocalView.current
  val clipboard = LocalClipboardManager.current
  val pending = remember(state.parcelPickupItems) {
    state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
  }
  val inTransitCount = remember(state.parcelWaybills) {
    state.parcelWaybills.count {
      !it.isArchived && (it.status == ParcelWaybillStatus.IN_TRANSIT || it.status == ParcelWaybillStatus.OUT_FOR_DELIVERY)
    }
  }
  val dashColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.42f)

  LazyColumn(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 580.dp),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      PeekSheetHeader(
        icon = Icons.Rounded.Inventory2,
        tint = MaterialTheme.colorScheme.tertiary,
        title = "驿站取件凭条",
        subtitle = "待取 ${pending.size} 件" + if (inTransitCount > 0) " · 在途 $inTransitCount 件" else " · 走到驿站抬手报码",
      )
    }

    if ("TICKETS" !in hiddenSections) {
    if (pending.isEmpty()) {
      item {
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          contentPadding = 18.dp,
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
              contentColor = MaterialTheme.colorScheme.tertiary,
              modifier = Modifier.size(44.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(22.dp))
              }
            }
            Text("当前暂无待取快递", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Text(
              text = "进入快递聚合可打开淘宝/菜鸟/拼多多官方身份码或手动记码。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          pending.take(6).forEach { item ->
            TguBentoCard(
              containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.44f),
              contentPadding = 14.dp,
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = item.stationName.ifBlank { "校园驿站" },
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                      contentColor = MaterialTheme.colorScheme.tertiary,
                    ) {
                      Text(
                        text = item.platform.displayName,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                      )
                    }
                  }
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    text = item.pickupCode,
                    style = MaterialTheme.typography.headlineMedium.copy(
                      fontFamily = FontFamily.Monospace,
                      fontWeight = FontWeight.ExtraBold,
                      letterSpacing = 1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                  )
                  if (item.note.isNotBlank()) {
                    Text(
                      text = item.note,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
                Canvas(
                  modifier = Modifier
                    .padding(horizontal = 10.dp)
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
                IconButton(
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    clipboard.setText(AnnotatedString(item.pickupCode))
                    onShowBanner("已复制取件码 ${item.pickupCode}")
                  },
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "复制取件码",
                    tint = MaterialTheme.colorScheme.tertiary,
                  )
                }
              }
            }
          }
        }
      }
    }
    }

    if ("IN_TRANSIT" !in hiddenSections && inTransitCount > 0) {
      item {
        TguBentoCard(contentPadding = 12.dp) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.LocalShipping, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(
              text = "另有 $inTransitCount 件运单正在运输 / 派送中",
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    if ("TICKETS" in hiddenSections && "IN_TRANSIT" in hiddenSections) {
      item { PeekAllHiddenCard() }
    }

    item {
      PeekFullWorkbenchButton(
        label = "打开快递聚合与官方身份码",
        onClick = onOpenFullParcel,
      )
    }
  }
}

// ============================================================================
// Shared Peek Sheet Chrome
// ============================================================================

@Composable
private fun PeekSheetHeader(
  icon: ImageVector,
  tint: Color,
  title: String,
  subtitle: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      shape = CircleShape,
      color = tint.copy(alpha = 0.14f),
      contentColor = tint,
      modifier = Modifier.size(40.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
      }
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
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
}

@Composable
private fun PeekAllHiddenCard() {
  TguBentoCard(contentPadding = 16.dp) {
    Text(
      text = "已隐藏全部速览模块",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
      color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = "可在「今日」右上角小组件设置中随时重新勾选需要展示的内容。",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun PeekFullWorkbenchButton(
  label: String,
  onClick: () -> Unit,
) {
  FilledTonalButton(
    onClick = onClick,
    shape = RoundedCornerShape(16.dp),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.width(6.dp))
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
      contentDescription = null,
      modifier = Modifier.size(16.dp),
    )
  }
}
