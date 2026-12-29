package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiFilterTabBar
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiLazyColumn
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.tguMochiListSection
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.TguMochiSubPageTransition
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.sortChaoxingNoticesByTime
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Tab 0: 学习通学业看板 (Unboxed Hero Stage + Segmented 待交作业 / 课程通知)
// ============================================================================

@Composable
internal fun ChaoxingTodoDashboardTab(
  todos: List<ChaoxingTodoItem>,
  notices: List<ChaoxingNotice>,
  expansion: ChaoxingExpansionState,
  isLoading: Boolean,
  showOverdueUnsubmitted: Boolean,
  isSecondaryHost: Boolean,
  todoSubTab: Int,
  onSelectTodoSubTab: (Int) -> Unit,
  showCompleted: Boolean,
  onToggleShowCompleted: () -> Unit,
  showOlderNotices: Boolean,
  onToggleOlderNotices: () -> Unit,
  bottomContentPadding: Dp,
  v16Actions: TguChaoxingActions? = null,
  onSubPageHeaderChange: (ChaoxingSubPageHeader?) -> Unit = {},
  onOpenOfficialApp: (String?) -> Unit = {},
  onInspectTodo: (ChaoxingTodoItem) -> Unit,
  onInspectNotice: (ChaoxingNotice) -> Unit,
) {
  var activeWorkTodo by remember { mutableStateOf<ChaoxingTodoItem?>(null) }

  BackHandler(enabled = isSecondaryHost && activeWorkTodo != null) {
    activeWorkTodo = null
    onSubPageHeaderChange(null)
    v16Actions?.onClearWorkDetail?.invoke()
  }

  LaunchedEffect(isSecondaryHost, activeWorkTodo, expansion.workDetailLoading) {
    if (!isSecondaryHost) return@LaunchedEffect
    val work = activeWorkTodo
    if (work != null && v16Actions != null) {
      onSubPageHeaderChange(
        ChaoxingSubPageHeader(
          title = work.title,
          subtitle = work.courseName.ifBlank { work.displayStatusLabel },
          onBack = {
            activeWorkTodo = null
            onSubPageHeaderChange(null)
            v16Actions.onClearWorkDetail()
          },
          onRefresh = { v16Actions.onLoadWorkDetail(work) },
          refreshBusy = expansion.workDetailLoading,
          onOpenWeb = if (work.detailUrl.isNotBlank()) {
            { v16Actions.onOpenAuthenticatedWeb(work.detailUrl, work.title, "已复用学习通登录态") }
          } else {
            null
          },
        ),
      )
    } else {
      onSubPageHeaderChange(null)
    }
  }

  DisposableEffect(Unit) {
    onDispose { onSubPageHeaderChange(null) }
  }

  if (isSecondaryHost && v16Actions != null) {
    TguMochiSubPageTransition(
      targetState = activeWorkTodo,
      isForward = { _, target -> target != null },
      label = "work_detail_level_transition",
      modifier = Modifier.fillMaxSize(),
    ) { selectedWork ->
      if (selectedWork != null) {
        ChaoxingWorkDetailView(
          todo = selectedWork,
          expansion = expansion,
          actions = v16Actions,
          onOpenExternalApp = onOpenOfficialApp,
        )
      } else {
        ChaoxingTodoDashboardBody(
          todos = todos,
          notices = notices,
          expansion = expansion,
          isLoading = isLoading,
          showOverdueUnsubmitted = showOverdueUnsubmitted,
          isSecondaryHost = true,
          todoSubTab = todoSubTab,
          onSelectTodoSubTab = onSelectTodoSubTab,
          showCompleted = showCompleted,
          onToggleShowCompleted = onToggleShowCompleted,
          showOlderNotices = showOlderNotices,
          onToggleOlderNotices = onToggleOlderNotices,
          bottomContentPadding = bottomContentPadding,
          onInspectTodo = { item ->
            activeWorkTodo = item
            v16Actions.onLoadWorkDetail(item)
          },
          onInspectNotice = onInspectNotice,
        )
      }
    }
    return
  }

  ChaoxingTodoDashboardBody(
    todos = todos,
    notices = notices,
    expansion = expansion,
    isLoading = isLoading,
    showOverdueUnsubmitted = showOverdueUnsubmitted,
    isSecondaryHost = isSecondaryHost,
    todoSubTab = todoSubTab,
    onSelectTodoSubTab = onSelectTodoSubTab,
    showCompleted = showCompleted,
    onToggleShowCompleted = onToggleShowCompleted,
    showOlderNotices = showOlderNotices,
    onToggleOlderNotices = onToggleOlderNotices,
    bottomContentPadding = bottomContentPadding,
    onInspectTodo = onInspectTodo,
    onInspectNotice = onInspectNotice,
  )
}

@Composable
private fun ChaoxingTodoDashboardBody(
  todos: List<ChaoxingTodoItem>,
  notices: List<ChaoxingNotice>,
  expansion: ChaoxingExpansionState,
  isLoading: Boolean,
  @Suppress("UNUSED_PARAMETER") showOverdueUnsubmitted: Boolean,
  isSecondaryHost: Boolean,
  todoSubTab: Int,
  onSelectTodoSubTab: (Int) -> Unit,
  @Suppress("UNUSED_PARAMETER") showCompleted: Boolean,
  @Suppress("UNUSED_PARAMETER") onToggleShowCompleted: () -> Unit,
  showOlderNotices: Boolean,
  onToggleOlderNotices: () -> Unit,
  bottomContentPadding: Dp,
  onInspectTodo: (ChaoxingTodoItem) -> Unit,
  onInspectNotice: (ChaoxingNotice) -> Unit,
) {
  val view = LocalView.current
  val nowMs = remember(todos, notices) { System.currentTimeMillis() }

  val pendingCount = remember(todos) { todos.count { it.isPending } }
  val urgent48hCount = remember(todos, nowMs) {
    todos.count { item ->
      item.isPending && item.deadlineEpochMs != null && (item.deadlineEpochMs!! - nowMs) in 0L..(48L * 3_600_000L)
    }
  }
  val recentNoticeCount = remember(notices, nowMs) {
    val cutoff = nowMs - 3L * 86_400_000L
    notices.count { notice ->
      val ts = notice.publishedEpochMs(nowMs)
      ts != null && ts >= cutoff
    }
  }
  val draftWorkIds = remember(expansion.workDrafts) {
    expansion.workDrafts.map { it.workId }.toSet()
  }

  val horizontalPad = if (isSecondaryHost) 16.dp else 0.dp
  val activeTodoSub = if (isSecondaryHost && todoSubTab == 1) 1 else 0
  TguMochiSegmentContent(
    targetState = activeTodoSub,
    direction = if (activeTodoSub == 1) 1 else -1,
    label = "todo_subtab_transition",
    modifier = Modifier.fillMaxSize(),
  ) { activeSub ->
    if (activeSub == 1) {
      ChaoxingNoticesFeed(
        notices = notices,
        isLoading = isLoading,
        showOlderNotices = showOlderNotices,
        onToggleOlderNotices = onToggleOlderNotices,
        bottomContentPadding = bottomContentPadding,
        horizontalPadding = horizontalPad,
        showHeroStage = isSecondaryHost,
        pendingTodoCount = pendingCount,
        onSwitchToTodos = if (isSecondaryHost) {
          {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onSelectTodoSubTab(0)
          }
        } else {
          null
        },
        onInspectNotice = onInspectNotice,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
        var periodFilter by remember { mutableStateOf(TodoPeriodFilter.ONGOING) }
        var statusFilter by remember { mutableStateOf(TodoStatusFilter.ALL) }

        val ongoingTodos = remember(todos, nowMs) { todos.filter { !isTodoExpired(it, nowMs) } }
        val expiredTodos = remember(todos, nowMs) { todos.filter { isTodoExpired(it, nowMs) } }
        val periodTodos = if (periodFilter == TodoPeriodFilter.ONGOING) ongoingTodos else expiredTodos

        val unsubmittedCount = remember(periodTodos) { periodTodos.count { classifyTodoStatus(it) == TodoStatusFilter.UNSUBMITTED } }
        val pendingReviewCount = remember(periodTodos) { periodTodos.count { classifyTodoStatus(it) == TodoStatusFilter.PENDING_REVIEW } }
        val completedCount = remember(periodTodos) { periodTodos.count { classifyTodoStatus(it) == TodoStatusFilter.COMPLETED } }

        val visibleTodos = remember(periodTodos, statusFilter) {
          if (statusFilter == TodoStatusFilter.ALL) {
            periodTodos
          } else {
            periodTodos.filter { classifyTodoStatus(it) == statusFilter }
          }
        }

        val periodLabels = remember(ongoingTodos.size, expiredTodos.size) {
          persistentListOf(
            "进行中 (${ongoingTodos.size})",
            "已截止 (${expiredTodos.size})",
          )
        }

        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(
            start = horizontalPad,
            end = horizontalPad,
            top = 12.dp,
            bottom = bottomContentPadding + 16.dp,
          ),
          verticalArrangement = Arrangement.spacedBy(14.dp),
          flingBehavior = MochiScrollDefaults.flingBehavior(),
        ) {
          if (isSecondaryHost) {
            item(key = "todo_hero_stage") {
              TguMochiHeroStage(
                eyebrow = when {
                  urgent48hCount > 0 -> "48h 内紧急 $urgent48hCount 项"
                  pendingCount > 0 -> "学习通待办"
                  else -> "学业状态"
                },
                eyebrowTone = if (urgent48hCount > 0) TguMochiTone.ERROR else TguMochiTone.NEUTRAL,
                headline = if (pendingCount > 0) "$pendingCount 项待交" else "暂无待交",
                subtitle = "进行中 ${ongoingTodos.size} 项 · 已截止 ${expiredTodos.size} 项",
                actions = {
                  MochiButton(
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      onSelectTodoSubTab(1)
                    },
                    style = MochiButtonStyle.Tonal,
                  ) {
                    TguIcon(
                      name = TguIconNames.BELL,
                      contentDescription = null,
                      size = 16.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                      text = if (recentNoticeCount > 0) {
                        "课程通知 · 近3天 $recentNoticeCount 条"
                      } else {
                        "课程通知 (${notices.size})"
                      },
                      maxLines = 1,
                      softWrap = false,
                    )
                  }
                },
              )
            }
          }

          if (isLoading) {
            item(key = "todo_loading_bar") {
              MochiWavyProgressBar(
                progress = null,
                active = true,
                strokeWidth = 2.dp,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }

          item(key = "todo_period_and_status_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              MochiSegmentedControl(
                items = periodLabels,
                selectedIndex = if (periodFilter == TodoPeriodFilter.ONGOING) 0 else 1,
                onSelect = { idx ->
                  val next = if (idx == 0) TodoPeriodFilter.ONGOING else TodoPeriodFilter.EXPIRED
                  if (periodFilter != next) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    periodFilter = next
                    statusFilter = TodoStatusFilter.ALL
                  }
                },
                modifier = Modifier.fillMaxWidth(),
              )

              val statusFilters = remember {
                listOf(
                  TodoStatusFilter.ALL,
                  TodoStatusFilter.UNSUBMITTED,
                  TodoStatusFilter.PENDING_REVIEW,
                  TodoStatusFilter.COMPLETED,
                )
              }
              val statusLabels = remember(periodTodos.size, unsubmittedCount, pendingReviewCount, completedCount) {
                persistentListOf(
                  "全部 ${periodTodos.size}",
                  "未提交 $unsubmittedCount",
                  "待批阅 $pendingReviewCount",
                  "已完成 $completedCount",
                )
              }
              TguMochiFilterTabBar(
                items = statusLabels,
                selectedIndex = statusFilters.indexOf(statusFilter).coerceAtLeast(0),
                onSelect = { idx ->
                  statusFilters.getOrNull(idx)?.let { statusFilter = it }
                },
              )
            }
          }

          item(key = "todo_filtered_stage") {
            TguMochiSegmentContent(
              targetState = periodFilter to statusFilter,
              directionProvider = { from, to ->
                val periodCmp = to.first.ordinal.compareTo(from.first.ordinal)
                if (periodCmp != 0) periodCmp else to.second.ordinal.compareTo(from.second.ordinal)
              },
              label = "chaoxing_todo_filter_stage",
            ) { (activePeriod, activeStatus) ->
              val activePeriodList = if (activePeriod == TodoPeriodFilter.ONGOING) ongoingTodos else expiredTodos
              val activeList = remember(activePeriodList, activeStatus) {
                if (activeStatus == TodoStatusFilter.ALL) {
                  activePeriodList
                } else {
                  activePeriodList.filter { classifyTodoStatus(it) == activeStatus }
                }
              }
              if (activeList.isEmpty()) {
                TguMochiEmptyState(
                  title = if (isLoading) "正在同步课程作业" else "当前分类暂无作业",
                  message = when {
                    isLoading -> "正在从学习通拉取各科作业与考试截止时间…"
                    activePeriod == TodoPeriodFilter.ONGOING && activeStatus == TodoStatusFilter.UNSUBMITTED ->
                      "当前没有进行中的未提交作业。"
                    activePeriod == TodoPeriodFilter.ONGOING ->
                      "当前筛选下暂无进行中作业。"
                    else ->
                      "当前筛选下暂无已截止作业。"
                  },
                  iconName = if (isLoading) TguIconNames.CHAOXING_TODO else TguIconNames.CHECK_CIRCLE,
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                )
              } else {
                val sectionHeader = if (activePeriod == TodoPeriodFilter.ONGOING) {
                  "进行中 · ${activeList.size}"
                } else {
                  "已截止 · ${activeList.size}"
                }
                TguMochiListSection(header = sectionHeader) {
                  activeList.forEach { item ->
                    val itemStatus = classifyTodoStatus(item)
                    val isUrgent24h = itemStatus == TodoStatusFilter.UNSUBMITTED &&
                      item.deadlineEpochMs != null &&
                      (item.deadlineEpochMs!! - nowMs) in 0L..(24L * 3_600_000L)
                    val timeDisplay = formatChaoxingLiveDeadline(
                      deadlineText = item.deadlineText,
                      deadlineEpochMs = item.deadlineEpochMs,
                      isOverdue = item.isOverdue,
                      nowMs = nowMs,
                    )
                    val isLiveOverdue = !item.isCompleted && (
                      item.isOverdue || (item.deadlineEpochMs != null && item.deadlineEpochMs!! < nowMs)
                    )
                    val effectiveStatusLabel = if (isLiveOverdue) "已截止未提交" else item.displayStatusLabel
                    val hasLocalDraft = item.id in draftWorkIds

                    val subtitleText = listOfNotNull(
                      item.courseName.takeIf(String::isNotBlank),
                      timeDisplay.takeIf(String::isNotBlank),
                      if (hasLocalDraft) "草稿" else null,
                      if (item.isExam) "考试" else null,
                    ).joinToString(" · ")

                    val statusSlot: @Composable () -> Unit = when {
                      isUrgent24h -> {
                        { TguMochiStatusChip(text = "24h 紧急", tone = TguMochiTone.ERROR) }
                      }
                      isLiveOverdue -> {
                        { TguMochiStatusChip(text = "已截止", tone = TguMochiTone.ERROR) }
                      }
                      itemStatus == TodoStatusFilter.UNSUBMITTED -> {
                        { TguMochiStatusChip(text = effectiveStatusLabel, tone = TguMochiTone.WARNING) }
                      }
                      itemStatus == TodoStatusFilter.PENDING_REVIEW -> {
                        { TguMochiStatusChip(text = effectiveStatusLabel, tone = TguMochiTone.PRIMARY) }
                      }
                      else -> {
                        { TguMochiStatusChip(text = effectiveStatusLabel, tone = TguMochiTone.NEUTRAL) }
                      }
                    }

                    TguMochiListRow(
                      title = item.title,
                      subtitle = subtitleText.takeIf { it.isNotBlank() },
                      status = statusSlot,
                      chevron = true,
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onInspectTodo(item)
                      },
                    )
                  }
                }
              }
            }
          }
        }
      }
  }
}

private val SCORE_GARBAGE_DEADLINE_REGEX = Regex("""^\d+(?:\.\d+)?\s*分$""")

internal fun formatChaoxingLiveDeadline(
  deadlineText: String,
  deadlineEpochMs: Long?,
  isOverdue: Boolean,
  nowMs: Long = System.currentTimeMillis(),
): String {
  val trimmed = deadlineText.trim()
  if (deadlineEpochMs != null) {
    val diffMs = deadlineEpochMs - nowMs
    if (diffMs <= 0L) return "已截止"
    if (trimmed.isBlank() || trimmed.contains("剩余") || trimmed.contains("还有")) {
      val totalMinutes = (diffMs / 60_000L).coerceAtLeast(1L)
      val days = totalMinutes / (24L * 60L)
      val hours = (totalMinutes % (24L * 60L)) / 60L
      val minutes = totalMinutes % 60L
      return when {
        days >= 1L -> if (hours > 0L) "剩余 ${days}天${hours}小时" else "剩余 ${days}天"
        hours >= 1L -> if (minutes > 0L) "剩余 ${hours}小时${minutes}分钟" else "剩余 ${hours}小时"
        else -> "剩余 ${minutes}分钟"
      }
    }
    return trimmed
  }
  if (isOverdue) return "已截止"
  if (SCORE_GARBAGE_DEADLINE_REGEX.matches(trimmed)) return ""
  return trimmed
}

private enum class TodoPeriodFilter {
  ONGOING,
  EXPIRED,
}

private enum class TodoStatusFilter {
  ALL,
  UNSUBMITTED,
  PENDING_REVIEW,
  COMPLETED,
}

private fun isTodoExpired(item: ChaoxingTodoItem, nowMs: Long): Boolean {
  if (item.isOverdue) return true
  val epoch = item.deadlineEpochMs
  if (epoch != null) return epoch <= nowMs
  return item.isCompleted && !item.deadlineText.contains("剩余") && !item.deadlineText.contains("还有")
}

private fun classifyTodoStatus(item: ChaoxingTodoItem): TodoStatusFilter {
  if (!item.isCompleted) return TodoStatusFilter.UNSUBMITTED
  val label = item.statusLabel
  return if (
    label.contains("待批阅") ||
    label.contains("待评分") ||
    label.contains("未批阅") ||
    label.contains("批阅中")
  ) {
    TodoStatusFilter.PENDING_REVIEW
  } else {
    TodoStatusFilter.COMPLETED
  }
}

@Composable
internal fun ChaoxingNoticesFeed(
  notices: List<ChaoxingNotice>,
  isLoading: Boolean,
  showOlderNotices: Boolean,
  onToggleOlderNotices: () -> Unit,
  bottomContentPadding: Dp,
  onInspectNotice: (ChaoxingNotice) -> Unit,
  modifier: Modifier = Modifier,
  horizontalPadding: Dp = 0.dp,
  showHeroStage: Boolean = false,
  pendingTodoCount: Int = 0,
  onSwitchToTodos: (() -> Unit)? = null,
) {
  val nowMs = remember(notices) { System.currentTimeMillis() }
  val sortedNotices = remember(notices, nowMs) { sortChaoxingNoticesByTime(notices, nowMs) }
  val recentCutoffMs = nowMs - 3L * 86_400_000L
  val (recentNotices, olderNotices) = remember(sortedNotices, recentCutoffMs, nowMs) {
    sortedNotices.partition { notice ->
      val ts = notice.publishedEpochMs(nowMs)
      ts != null && ts >= recentCutoffMs
    }
  }

  TguMochiLazyColumn(
    modifier = modifier,
    contentPadding = PaddingValues(
      start = horizontalPadding,
      end = horizontalPadding,
      top = 12.dp,
      bottom = bottomContentPadding + 16.dp,
    ),
    itemSpacing = 14.dp,
  ) {
    if (showHeroStage) {
      item(key = "notices_hero_stage") {
        TguMochiHeroStage(
          eyebrow = "课程通知",
          eyebrowTone = if (recentNotices.isNotEmpty()) TguMochiTone.PRIMARY else TguMochiTone.NEUTRAL,
          headline = if (sortedNotices.isNotEmpty()) "${sortedNotices.size} 条通知" else "暂无通知",
          subtitle = "近 3 天新增 ${recentNotices.size} 条 · 更早 ${olderNotices.size} 条",
          actions = onSwitchToTodos?.let { switchBack ->
            {
              MochiButton(
                onClick = switchBack,
                style = MochiButtonStyle.Tonal,
              ) {
                TguIcon(
                  name = TguIconNames.CHAOXING_TODO,
                  contentDescription = null,
                  size = 16.dp,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = if (pendingTodoCount > 0) "返回待交作业 ($pendingTodoCount)" else "返回待交作业",
                  maxLines = 1,
                  softWrap = false,
                )
              }
            }
          },
        )
      }
    }
    if (isLoading) {
      item(key = "notices_loading_bar") {
        MochiWavyProgressBar(
          progress = null,
          active = true,
          strokeWidth = 2.dp,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }

    if (sortedNotices.isEmpty()) {
      item(key = "notices_empty") {
        TguMochiEmptyState(
          title = if (isLoading) "正在同步课程通知" else "暂无课程通知",
          message = if (isLoading) "正在拉取各门课程最新公告与签到消息…" else "教师发布课程公告后会同步展示于此。",
          iconName = TguIconNames.CAMPAIGN,
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        )
      }
    } else {
      tguMochiListSection(
        key = "recent_notices_section",
        header = "近 3 天通知 · ${recentNotices.size}",
      ) {
        if (recentNotices.isEmpty()) {
          row(key = "recent_notices_none") {
            TguMochiListRow(title = "近 3 天暂无新通知")
          }
        } else {
          rows(
            count = recentNotices.size,
            key = { idx -> "recent_notice_${recentNotices[idx].id}_$idx" },
          ) { idx ->
            val notice = recentNotices[idx]
            ChaoxingNoticeRow(
              notice = notice,
              onClick = { onInspectNotice(notice) },
            )
          }
        }
      }

      if (olderNotices.isNotEmpty()) {
        tguMochiListSection(
          key = "older_notices_section",
          header = "更早通知",
        ) {
          row(key = "older_notices_toggle") {
            TguMochiListRow(
              title = if (showOlderNotices) "收起更早通知" else "展开更早通知",
              value = "${olderNotices.size} 条",
              trailing = {
                TguIcon(
                  name = if (showOlderNotices) TguIconNames.CHEVRON_UP else TguIconNames.CHEVRON_DOWN,
                  contentDescription = null,
                  tint = MochiTheme.colorScheme.onSurfaceVariant,
                  size = 18.dp,
                )
              },
              onClick = onToggleOlderNotices,
            )
          }
          if (showOlderNotices) {
            rows(
              count = olderNotices.size,
              key = { idx -> "older_notice_${olderNotices[idx].id}_$idx" },
            ) { idx ->
              val notice = olderNotices[idx]
              ChaoxingNoticeRow(
                notice = notice,
                onClick = { onInspectNotice(notice) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ChaoxingNoticeRow(
  notice: ChaoxingNotice,
  onClick: () -> Unit,
) {
  val subtitleParts = listOfNotNull(
    notice.courseName.takeIf(String::isNotBlank),
    notice.preview.takeIf(String::isNotBlank),
    notice.publishedAt.takeIf(String::isNotBlank),
  ).joinToString(" · ")

  TguMochiListRow(
    title = notice.title,
    subtitle = subtitleParts.takeIf { it.isNotBlank() },
    leading = if (notice.isSignInRelated) {
      {
        TguIcon(
          name = TguIconNames.BELL,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 18.dp,
        )
      }
    } else {
      null
    },
    leadingStyle = MochiListLeadingStyle.Symbol,
    status = when {
      notice.isSignInRelated -> {
        { TguMochiStatusChip(text = "签到提醒", tone = TguMochiTone.PRIMARY) }
      }
      notice.isExamRelated -> {
        { TguMochiStatusChip(text = "考试相关", tone = TguMochiTone.WARNING) }
      }
      else -> null
    },
    chevron = true,
    onClick = onClick,
  )
}
