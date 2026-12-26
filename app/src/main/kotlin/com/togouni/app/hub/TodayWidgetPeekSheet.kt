package com.togouni.app.hub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.TodayWidgetType
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.protocol.JwxsScheduleParser
import com.togouni.core.model.stripCampusName
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val PEEK_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val PEEK_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private const val PEEK_URGENT_WINDOW_MS: Long = 24L * 60L * 60L * 1000L

/**
 * Pure Mochi-native quick-peek drawers rendered inside [TguMochiPayloadSheet] when tapping any
 * Today overview or actionable item. Shares the unboxed [TguMochiSheetHeroStage], semantic status
 * chips, cold-start laundry slot hydration, and direct navigation into each full campus workbench.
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
  val nowEpochMs = remember(now) { now.atZone(PEEK_CHINA_ZONE).toInstant().toEpochMilli() }

  when (widgetType) {
    TodayWidgetType.NEXT_CLASS -> NextClassPeekSheet(
      state = state,
      upcoming = upcoming,
      now = now,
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
      onOpenJwxs = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.JWXS)
      },
    )
    TodayWidgetType.LAUNDRY -> LaundryPeekSheet(
      state = state,
      nowEpochMs = nowEpochMs,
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
      now = now,
      nowEpochMs = nowEpochMs,
      onOpenFullChaoxing = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.CHAOXING)
      },
    )
    TodayWidgetType.PARCEL_PICKUP -> ParcelPeekSheet(
      state = state,
      onShowBanner = onShowBanner,
      onOpenFullParcel = {
        onDismiss()
        onOpenSecondaryService(CampusConnectorId.PARCEL)
      },
    )
    TodayWidgetType.QUICK_ACTIONS -> Unit
  }
}

@Composable
private fun NextClassPeekSheet(
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime,
  onOpenTimetable: () -> Unit,
  onOpenJwxs: () -> Unit,
) {
  val today = now.toLocalDate()
  val nowTime = now.toLocalTime()
  val todaySessions = remember(state.courses, state.currentWeek, today) {
    state.courses
      .filter { it.isActiveInWeek(state.currentWeek) && it.dayOfWeek == today.dayOfWeek.value }
      .sortedBy { it.startPeriod }
  }
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val ongoing = remember(todaySessions, bellByPeriod, now) {
    resolveOngoingClassInfo(todaySessions, bellByPeriod, now)
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    when {
      ongoing != null -> {
        val room = stripCampusName(ongoing.session.locationDisplay).ifBlank { "地点待定" }
        TguMochiSheetHeroStage(
          eyebrow = "${ongoing.startTimeText}-${ongoing.endTimeText} · 正在上课",
          eyebrowTone = TguMochiTone.PRIMARY,
          headline = if (ongoing.remainingMinutes > 0L) "剩 ${ongoing.remainingMinutes} 分钟" else "即将下课",
          subtitle = "${ongoing.session.courseName} · $room",
          progress = ongoing.progress,
        )
      }
      upcoming != null -> {
        val room = stripCampusName(upcoming.session.locationDisplay).ifBlank { "地点待定" }
        val isToday = upcoming.startDateTime.toLocalDate() == today
        TguMochiSheetHeroStage(
          eyebrow = "${weekdayLabel(upcoming.session.dayOfWeek)} ${upcoming.startTimeText}",
          eyebrowTone = TguMochiTone.NEUTRAL,
          headline = if (isToday) {
            formatCourseCountdown(now, upcoming.startDateTime)
          } else {
            "${weekdayLabel(upcoming.session.dayOfWeek)} ${upcoming.startTimeText}"
          },
          subtitle = "${upcoming.session.courseName} · $room",
        )
      }
    }

    if (todaySessions.isEmpty()) {
      TguMochiEmptyState(
        title = "今日无课",
        message = "第 ${state.currentWeek} 周 ${weekdayLabel(today.dayOfWeek.value)}暂无排课。",
        iconName = TguIconNames.TIMETABLE,
      )
    } else {
      TguMochiListSection(header = "今日课表（共 ${todaySessions.size} 节）") {
        todaySessions.forEach { session ->
          val startTime = bellByPeriod[session.startPeriod]?.startTime.orEmpty()
          val endTime = bellByPeriod[session.endPeriod]?.endTime.orEmpty()
          val endParsed = runCatching { LocalTime.parse(endTime) }.getOrNull()
          val isCurrent = ongoing?.session == session
          val isEnded = !isCurrent && endParsed != null && nowTime.isAfter(endParsed)
          val room = stripCampusName(session.locationDisplay).ifBlank { "地点待定" }
          val timeRange = when {
            startTime.isNotBlank() && endTime.isNotBlank() -> "$startTime-$endTime"
            startTime.isNotBlank() -> startTime
            else -> "第 ${session.startPeriod}-${session.endPeriod} 节"
          }
          TguMochiListRow(
            title = session.courseName,
            subtitle = room,
            value = if (isCurrent) null else timeRange,
            status = if (isCurrent) {
              { TguMochiStatusChip(text = "进行中", tone = TguMochiTone.PRIMARY) }
            } else {
              null
            },
            enabled = !isEnded,
          )
        }
      }
    }

    MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
      MochiButton(
        onClick = onOpenTimetable,
        style = MochiButtonStyle.Filled,
        modifier = Modifier.weight(1f),
      ) {
        Text("完整课表", maxLines = 1, softWrap = false)
      }
      MochiButton(
        onClick = onOpenJwxs,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.weight(1f),
      ) {
        Text("教务系统", maxLines = 1, softWrap = false)
      }
    }
  }
}

@Composable
private fun CampusCardPeekSheet(
  state: TguHubUiState,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onOpenFullCard: () -> Unit,
) {
  val wallet = state.wallet
  val elec = state.savedElectricity
  val recentTx = remember(state.transactions) { state.transactions.take(4) }
  val elecText = elec?.summaryValue?.let(::formatElectricityKwh)
  val subtitleSummary = listOfNotNull(
    elecText?.let { "宿舍电费 $it" },
    state.monthlyStats?.let { "本月支出 ${it.expenses.formatYuan()}" },
  ).joinToString(" · ").ifBlank { null }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    TguMochiSheetHeroStage(
      eyebrow = "一卡通总资产",
      headline = wallet?.totalAssets?.formatYuan() ?: "未同步",
      subtitle = subtitleSummary,
    )

    TguMochiListSection(header = "账户明细") {
      TguMochiListRow(
        title = "宿舍电费",
        subtitle = elec?.roomLabel?.takeIf { it.isNotBlank() },
        value = elecText ?: "未绑定房间",
      )
      state.monthlyStats?.let { stats ->
        TguMochiListRow(
          title = "本月消费",
          value = stats.expenses.formatYuan(),
        )
      }
    }

    if (recentTx.isNotEmpty()) {
      TguMochiListSection(header = "最近流水") {
        recentTx.forEach { tx ->
          val sign = if (tx.isIncome) "+" else "-"
          TguMochiListRow(
            title = tx.merchantName.ifBlank { tx.typeName.ifBlank { "校园消费" } },
            subtitle = tx.occurredAt.takeIf { it.isNotBlank() },
            value = "$sign${tx.amount.formatYuan()}",
          )
        }
      }
    }

    MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
      MochiButton(
        onClick = onOpenPayCode,
        style = MochiButtonStyle.Filled,
        modifier = Modifier.weight(1f),
      ) {
        Text("付款码", maxLines = 1, softWrap = false)
      }
      MochiButton(
        onClick = onOpenAuthCode,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.weight(1f),
      ) {
        Text("身份码", maxLines = 1, softWrap = false)
      }
      MochiButton(
        onClick = onOpenFullCard,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.weight(1f),
      ) {
        Text("一卡通", maxLines = 1, softWrap = false)
      }
    }
  }
}

@Composable
private fun GpaPeekSheet(
  state: TguHubUiState,
  onOpenJwxs: () -> Unit,
) {
  val summary = state.gpaSummary
  val latestGrades = remember(state.jwxsAcademic.grades) { state.jwxsAcademic.grades.take(5) }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    if (summary == null && latestGrades.isEmpty()) {
      TguMochiEmptyState(
        title = "暂无绩点与成绩数据",
        message = "进入教务工作台同步后可查看历年成绩与 GPA 走势。",
        iconName = TguIconNames.JWXS,
      )
    } else {
      if (summary != null) {
        TguMochiSheetHeroStage(
          eyebrow = JwxsScheduleParser.sanitizeGpaName(summary.gpaName),
          eyebrowTone = TguMochiTone.PRIMARY,
          headline = "%.2f".format(summary.gpa),
          subtitle = "已通过 ${summary.passedCourses} / ${summary.totalCourses} 门课程",
        )
      }
      if (latestGrades.isNotEmpty()) {
        TguMochiListSection(header = "近期成绩") {
          latestGrades.forEach { g ->
            val rawScore = g.scoreText.trim()
            val displayScore = when {
              rawScore.isNotBlank() &&
                !rawScore.equals("null", ignoreCase = true) &&
                !(rawScore.equals("n", ignoreCase = true) && g.scoreNumeric == null) -> rawScore
              g.gpa != null -> "%.1f".format(g.gpa)
              else -> "未出分"
            }
            TguMochiListRow(
              title = g.courseName,
              subtitle = g.termName.takeIf { it.isNotBlank() },
              value = displayScore,
            )
          }
        }
      }
    }

    MochiButton(
      onClick = onOpenJwxs,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("进入教务工作台")
    }
  }
}

@Composable
private fun LaundryPeekSheet(
  state: TguHubUiState,
  nowEpochMs: Long,
  onQuickScan: () -> Unit,
  onOpenFullUjing: () -> Unit,
) {
  val active = state.activeUjingSession.takeIf { isUjingSessionActiveForToday(it, nowEpochMs) }
  val slots = state.ujingHub.storeDevices
  val idleTotal = remember(slots) {
    slots.sumOf { slot -> if (slot.idleCount > 0) slot.idleCount else if (slot.isIdle) 1 else 0 }
  }
  val balanceHint = state.ujingBalance?.totalBalance?.formatYuan()?.let { "U 净可用余额 $it" }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    if (active != null) {
      val remain = active.remainingMinutesAt(nowEpochMs)
      TguMochiSheetHeroStage(
        eyebrow = if (remain > 0) "正在运行" else "洗衣已结束",
        eyebrowTone = if (remain > 0) TguMochiTone.PRIMARY else TguMochiTone.WARNING,
        headline = if (remain > 0) "约剩 $remain 分钟" else "已到时",
        subtitle = listOf(
          active.deviceLabel.ifBlank { "洗衣机" },
          active.modeName,
        ).filter { it.isNotBlank() }.joinToString(" · "),
        progress = computeUjingSessionProgress(active, nowEpochMs),
      )
    } else if (slots.isNotEmpty()) {
      TguMochiSheetHeroStage(
        eyebrow = state.ujingPreferredStoreName.ifBlank { "常用洗衣房" },
        eyebrowTone = if (idleTotal > 0) TguMochiTone.SUCCESS else TguMochiTone.NEUTRAL,
        headline = if (idleTotal > 0) "空闲 $idleTotal 台" else "暂无空闲",
        subtitle = balanceHint,
      )
    }

    // Stable always-mounted store container for cold-start hydrated slots
    TguMochiListSection(
      header = state.ujingPreferredStoreName.ifBlank { "常用洗衣房" },
      footer = if (active != null || slots.isEmpty()) balanceHint else null,
    ) {
      if (slots.isEmpty()) {
        TguMochiListRow(
          title = if (state.ujingHub.isAuthenticated) "暂无缓存机型状态" else "尚未登录 U 净",
          subtitle = "进入 U 净工作台选择常用洗衣房即可即时查看空闲状态",
        )
      } else {
        slots.take(6).forEach { slot ->
          val (statusText, statusTone) = when {
            slot.totalCount > 0 -> {
              "空闲 ${slot.idleCount} / ${slot.totalCount}" to if (slot.idleCount > 0) {
                TguMochiTone.SUCCESS
              } else {
                TguMochiTone.NEUTRAL
              }
            }
            slot.isIdle -> "空闲" to TguMochiTone.SUCCESS
            slot.remainMinutes > 0 -> "约剩 ${slot.remainMinutes} 分" to TguMochiTone.PRIMARY
            slot.isOnline -> "使用中" to TguMochiTone.NEUTRAL
            else -> "离线" to TguMochiTone.NEUTRAL
          }
          TguMochiListRow(
            title = slot.deviceName.ifBlank { slot.deviceTypeName.ifBlank { "设备" } },
            subtitle = slot.deviceNo.takeIf { it.isNotBlank() && slot.totalCount <= 0 },
            value = if (statusTone == TguMochiTone.NEUTRAL) statusText else null,
            status = if (statusTone != TguMochiTone.NEUTRAL) {
              { TguMochiStatusChip(text = statusText, tone = statusTone) }
            } else {
              null
            },
          )
        }
      }
    }

    MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
      MochiButton(
        onClick = onQuickScan,
        style = MochiButtonStyle.Filled,
        modifier = Modifier.weight(1f),
      ) {
        Text("扫码启动", maxLines = 1, softWrap = false)
      }
      MochiButton(
        onClick = onOpenFullUjing,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.weight(1f),
      ) {
        Text("进入 U 净", maxLines = 1, softWrap = false)
      }
    }
  }
}

@Composable
private fun ChaoxingPeekSheet(
  state: TguHubUiState,
  now: LocalDateTime,
  nowEpochMs: Long,
  onOpenFullChaoxing: () -> Unit,
) {
  val allPending = remember(state.chaoxingTodos) {
    state.chaoxingTodos
      .filter { it.isPending }
      .sortedBy { it.deadlineEpochMs ?: Long.MAX_VALUE }
  }
  val visiblePending = remember(allPending) { allPending.take(6) }
  val nearest = allPending.firstOrNull()

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    if (visiblePending.isEmpty()) {
      TguMochiEmptyState(
        title = if (state.isChaoxingAuthenticated) "暂无待交作业" else "尚未登录学习通",
        message = if (state.isChaoxingAuthenticated) "所有近期作业均已完成。" else "进入学习通绑定账号以同步作业与签到。",
        iconName = TguIconNames.CHAOXING_TODO,
      )
    } else {
      val urgentCount = remember(allPending, nowEpochMs) {
        allPending.count { todo ->
          val dl = todo.deadlineEpochMs
          todo.isOverdue || (dl != null && dl in nowEpochMs..(nowEpochMs + PEEK_URGENT_WINDOW_MS))
        }
      }
      TguMochiSheetHeroStage(
        eyebrow = if (urgentCount > 0) "$urgentCount 项临近截止" else "学习通待办",
        eyebrowTone = if (urgentCount > 0) TguMochiTone.WARNING else TguMochiTone.NEUTRAL,
        headline = "${allPending.size} 项待交",
        subtitle = nearest?.let { todo ->
          listOf(todo.courseName, todo.title).filter { it.isNotBlank() }.joinToString(" · ")
        },
      )

      TguMochiListSection(header = "临近截止") {
        visiblePending.forEach { todo ->
          val dl = todo.deadlineEpochMs
          val isUrgent = todo.isOverdue || (dl != null && dl in nowEpochMs..(nowEpochMs + PEEK_URGENT_WINDOW_MS))
          val deadlineLabel = when {
            todo.isOverdue -> "已超时"
            dl != null && dl in nowEpochMs..(nowEpochMs + PEEK_URGENT_WINDOW_MS) -> formatDeadlineUrgency(now, dl)
            else -> formatPeekDeadline(dl)
          }
          TguMochiListRow(
            title = todo.title,
            subtitle = todo.courseName.takeIf { it.isNotBlank() },
            value = if (!isUrgent) deadlineLabel else null,
            status = if (isUrgent) {
              { TguMochiStatusChip(text = deadlineLabel, tone = TguMochiTone.WARNING) }
            } else {
              null
            },
          )
        }
      }
    }

    MochiButton(
      onClick = onOpenFullChaoxing,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("进入学习通")
    }
  }
}

@Composable
private fun ParcelPeekSheet(
  state: TguHubUiState,
  onShowBanner: (String) -> Unit,
  onOpenFullParcel: () -> Unit,
) {
  val context = LocalContext.current
  val allPending = remember(state.parcelPickupItems) {
    state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
  }
  val visiblePending = remember(allPending) { allPending.take(6) }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    if (visiblePending.isEmpty()) {
      TguMochiEmptyState(
        title = "暂无待取快递",
        message = "进入校园快递可管理取件码、展示身份活码与追踪物流。",
        iconName = TguIconNames.PARCEL,
      )
    } else {
      TguMochiSheetHeroStage(
        eyebrow = "待取快递",
        eyebrowTone = TguMochiTone.WARNING,
        headline = "${allPending.size} 件待取",
        subtitle = "点击任意条目即可一键复制取件码",
      )

      TguMochiListSection(header = "取件码清单") {
        visiblePending.forEach { item ->
          TguMochiListRow(
            title = item.pickupCode,
            subtitle = item.stationName,
            value = item.campusZone.takeIf { it.isNotBlank() },
            trailing = {
              TguIcon(
                name = TguIconNames.COPY,
                contentDescription = "复制取件码",
                size = 16.dp,
                tint = MochiTheme.colorScheme.onSurfaceVariant,
              )
            },
            onClick = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              cm?.setPrimaryClip(ClipData.newPlainText("取件码", item.pickupCode))
              onShowBanner("已复制取件码 ${item.pickupCode}")
            },
          )
        }
      }
    }

    MochiButton(
      onClick = onOpenFullParcel,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("进入校园快递")
    }
  }
}

private fun formatPeekDeadline(deadlineEpochMs: Long?): String {
  if (deadlineEpochMs == null || deadlineEpochMs <= 0L) return "无截止"
  return runCatching {
    Instant.ofEpochMilli(deadlineEpochMs).atZone(PEEK_CHINA_ZONE).format(PEEK_TIME_FMT)
  }.getOrDefault("待定")
}
