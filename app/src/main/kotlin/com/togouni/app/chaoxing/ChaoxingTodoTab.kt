package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.sortChaoxingNoticesByTime

// ============================================================================
// Tab 0: 学习通学业看板 (Dual-Column Bento KPI + 待交作业 / 课程通知)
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
  val view = LocalView.current
  var activeWorkTodo by remember { mutableStateOf<ChaoxingTodoItem?>(null) }

  BackHandler(enabled = isSecondaryHost && activeWorkTodo != null) {
    activeWorkTodo = null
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
    AnimatedContent(
      targetState = activeWorkTodo,
      transitionSpec = {
        val enteringDetail = targetState != null
        val dir = if (enteringDetail) 1 else -1
        (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 4 } +
          fadeIn(tween(180, easing = FastOutSlowInEasing)))
          .togetherWith(
            slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -dir * it / 5 } +
              fadeOut(tween(150, easing = FastOutSlowInEasing)),
          )
      },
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
  showOverdueUnsubmitted: Boolean,
  isSecondaryHost: Boolean,
  todoSubTab: Int,
  onSelectTodoSubTab: (Int) -> Unit,
  showCompleted: Boolean,
  onToggleShowCompleted: () -> Unit,
  showOlderNotices: Boolean,
  onToggleOlderNotices: () -> Unit,
  bottomContentPadding: Dp,
  onInspectTodo: (ChaoxingTodoItem) -> Unit,
  onInspectNotice: (ChaoxingNotice) -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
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

  val animatedPending by animateIntAsState(
    targetValue = pendingCount,
    animationSpec = tween(360),
    label = "todo_pending_kpi",
  )
  val animatedNotices by animateIntAsState(
    targetValue = notices.size,
    animationSpec = tween(360),
    label = "todo_notices_kpi",
  )

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (isSecondaryHost) {
      // Dual-Column Bento KPI Cards (Pending Todos + Course Notices)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        val todoAccent = if (urgent48hCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        TguBentoCard(
          containerColor = if (urgent48hCount > 0) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.50f)
          } else if (todoSubTab == 0) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
          } else {
            MaterialTheme.colorScheme.surfaceContainerLow
          },
          contentPadding = 14.dp,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onSelectTodoSubTab(0)
          },
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 104.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "待交作业",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
              shape = CircleShape,
              color = todoAccent.copy(alpha = 0.14f),
              contentColor = todoAccent,
              modifier = Modifier.size(28.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.AssignmentTurnedIn,
                  contentDescription = null,
                  modifier = Modifier.size(15.dp),
                )
              }
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "$animatedPending",
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
            color = if (urgent48hCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = when {
              urgent48hCount > 0 -> "48h 内紧急 $urgent48hCount 项"
              pendingCount > 0 -> "点击查看截止时间"
              else -> "暂无进行中作业"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (urgent48hCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        val noticeAccent = MaterialTheme.colorScheme.secondary
        TguBentoCard(
          containerColor = if (todoSubTab == 1) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.52f)
          } else {
            MaterialTheme.colorScheme.surfaceContainerLow
          },
          contentPadding = 14.dp,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onSelectTodoSubTab(1)
          },
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 104.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "课程通知",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
              shape = CircleShape,
              color = noticeAccent.copy(alpha = 0.14f),
              contentColor = noticeAccent,
              modifier = Modifier.size(28.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.Campaign,
                  contentDescription = null,
                  modifier = Modifier.size(15.dp),
                )
              }
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "$animatedNotices",
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = if (recentNoticeCount > 0) "近 3 天新通知 $recentNoticeCount 条" else "近 3 天暂无新通知",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    AnimatedContent(
      targetState = if (isSecondaryHost && todoSubTab == 1) 1 else 0,
      transitionSpec = {
        val dir = if (targetState > initialState) 1 else -1
        (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { dir * it / 6 } +
          fadeIn(tween(180, easing = FastOutSlowInEasing)))
          .togetherWith(
            slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -dir * it / 6 } +
              fadeOut(tween(140, easing = FastOutSlowInEasing)),
          )
      },
      label = "todo_subtab_transition",
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f),
    ) { activeSub ->
      if (activeSub == 1) {
        ChaoxingNoticesFeed(
          notices = notices,
          isLoading = isLoading,
          showOlderNotices = showOlderNotices,
          onToggleOlderNotices = onToggleOlderNotices,
          bottomContentPadding = bottomContentPadding,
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

        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          // Level 1: 大分类（进行中 / 已截止）Sliding Pill Switcher
          val periodOptions = listOf(
            TodoPeriodFilter.ONGOING to "进行中 · ${ongoingTodos.size}",
            TodoPeriodFilter.EXPIRED to "已截止 · ${expiredTodos.size}",
          )
          val selectedPeriodIndex = if (periodFilter == TodoPeriodFilter.ONGOING) 0 else 1
          val periodFractionState = animateFloatAsState(
            targetValue = selectedPeriodIndex.toFloat(),
            animationSpec = spring(
              dampingRatio = Spring.DampingRatioNoBouncy,
              stiffness = Spring.StiffnessMedium,
            ),
            label = "todo_period_slide",
          )
          val pillIndicatorColor = MaterialTheme.colorScheme.primaryContainer
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
                .drawBehind {
                  val segWidth = size.width / periodOptions.size
                  val radius = size.height / 2f
                  drawRoundRect(
                    color = pillIndicatorColor,
                    topLeft = Offset(segWidth * periodFractionState.value, 0f),
                    size = Size(segWidth, size.height),
                    cornerRadius = CornerRadius(radius, radius),
                  )
                },
            ) {
              periodOptions.forEach { (period, label) ->
                val selected = periodFilter == period
                Box(
                  contentAlignment = Alignment.Center,
                  modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable {
                      if (periodFilter != period) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        periodFilter = period
                        statusFilter = TodoStatusFilter.ALL
                      }
                    }
                    .padding(vertical = 9.dp),
                ) {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                  )
                }
              }
            }
          }

          // Level 2: 小分类（全部 / 未提交 / 待批阅 / 已完成）等宽四列胶囊，与上方分段栏左右对齐不裁切
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            listOf(
              Triple(TodoStatusFilter.ALL, "全部", periodTodos.size),
              Triple(TodoStatusFilter.UNSUBMITTED, "未提交", unsubmittedCount),
              Triple(TodoStatusFilter.PENDING_REVIEW, "待批阅", pendingReviewCount),
              Triple(TodoStatusFilter.COMPLETED, "已完成", completedCount),
            ).forEach { (filter, title, count) ->
              val selected = statusFilter == filter
              val bg by animateColorAsState(
                targetValue = if (selected) {
                  MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.surface
                },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "todo_sub_bg_${filter.name}",
              )
              val fg by animateColorAsState(
                targetValue = if (selected) {
                  MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "todo_sub_fg_${filter.name}",
              )
              Surface(
                shape = CircleShape,
                color = bg,
                contentColor = fg,
                border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                  .weight(1f)
                  .clip(CircleShape)
                  .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    statusFilter = filter
                  },
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(
                    text = "$title $count",
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }

          if (visibleTodos.isEmpty()) {
            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
              TguBentoCard(
                contentPadding = 16.dp,
                modifier = Modifier.fillMaxWidth(),
              ) {
                if (isLoading) {
                  LinearProgressIndicator(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(2.dp)
                      .clip(RoundedCornerShape(1.dp)),
                  )
                  Spacer(modifier = Modifier.height(10.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                      text = "正在同步学习通课程作业…",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  } else {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = semantic.success)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                      text = when {
                        periodFilter == TodoPeriodFilter.ONGOING && statusFilter == TodoStatusFilter.UNSUBMITTED ->
                          "当前没有进行中的未提交作业，真棒！"
                        periodFilter == TodoPeriodFilter.ONGOING ->
                          "当前分类下暂无进行中作业"
                        else ->
                          "当前分类下暂无已截止作业"
                      },
                      style = MaterialTheme.typography.bodyMedium,
                    )
                  }
                }
              }
            }
          } else {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
              contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              items(visibleTodos, key = { it.id }) { item ->
                val itemStatus = classifyTodoStatus(item)
                val isUrgent24h = itemStatus == TodoStatusFilter.UNSUBMITTED &&
                  item.deadlineEpochMs != null &&
                  (item.deadlineEpochMs!! - nowMs) in 0L..(24L * 3_600_000L)
                val badgeColor = when {
                  itemStatus == TodoStatusFilter.COMPLETED -> semantic.success
                  itemStatus == TodoStatusFilter.PENDING_REVIEW -> MaterialTheme.colorScheme.primary
                  item.isOverdueUnsubmitted || isUrgent24h -> MaterialTheme.colorScheme.error
                  else -> semantic.warning
                }
                val cardColor = when {
                  isUrgent24h -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                  itemStatus == TodoStatusFilter.COMPLETED -> MaterialTheme.colorScheme.surfaceContainerLowest
                  else -> MaterialTheme.colorScheme.surfaceContainerLow
                }
            val hasLocalDraft = item.id in draftWorkIds

            TguBentoCard(
              containerColor = cardColor,
              contentPadding = 14.dp,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onInspectTodo(item)
              },
              modifier = Modifier
                .fillMaxWidth()
                .animateItem(
                  fadeInSpec = tween(180, easing = FastOutSlowInEasing),
                  fadeOutSpec = tween(140, easing = FastOutSlowInEasing),
                  placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ),
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.Top,
                ) {
                  Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  if (isUrgent24h) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TguStatusPill(
                      label = "24h 紧急",
                      dotColor = MaterialTheme.colorScheme.error,
                      containerColor = MaterialTheme.colorScheme.errorContainer,
                      contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                  }
                  if (hasLocalDraft) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TguStatusPill(
                      label = "草稿",
                      dotColor = semantic.success,
                      containerColor = semantic.successContainer,
                      contentColor = semantic.onSuccessContainer,
                    )
                  }
                  if (item.isExam) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TguStatusPill(label = "考试", dotColor = MaterialTheme.colorScheme.primary)
                  }
                }
                if (item.courseName.isNotBlank()) {
                  Text(
                    text = item.courseName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val timeDisplay = formatChaoxingLiveDeadline(
                    deadlineText = item.deadlineText,
                    deadlineEpochMs = item.deadlineEpochMs,
                    isOverdue = item.isOverdue,
                    nowMs = nowMs,
                  )
                  val isLiveOverdue = !item.isCompleted && (
                    item.isOverdue || (item.deadlineEpochMs != null && item.deadlineEpochMs!! < nowMs)
                  )
                  val effectiveStatusLabel = if (isLiveOverdue) "已截止 · 未提交" else item.displayStatusLabel
                  val effectiveBadgeColor = if (isLiveOverdue) MaterialTheme.colorScheme.error else badgeColor
                  if (timeDisplay.isNotBlank()) {
                    Row(
                      modifier = Modifier.weight(1f),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = effectiveBadgeColor,
                        modifier = Modifier.size(13.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = timeDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        color = effectiveBadgeColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  } else {
                    Spacer(modifier = Modifier.weight(1f))
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  TguStatusPill(label = effectiveStatusLabel, dotColor = effectiveBadgeColor)
                }
              }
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
  // Completed items without a live countdown ("剩余...") belong to 已截止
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

  if (sortedNotices.isEmpty()) {
    Column(modifier = modifier) {
      TguBentoCard(
        contentPadding = 16.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(10.dp))
          }
          Text(
            text = if (isLoading) "正在同步课程通知…" else "暂无课程通知",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  } else {
    LazyColumn(
      modifier = modifier,
      contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (recentNotices.isEmpty()) {
        item(key = "empty_recent_notices") {
          TguBentoCard(
            contentPadding = 14.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "近 3 天暂无新通知",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      } else {
        items(recentNotices, key = { it.id }) { notice ->
          ChaoxingNoticeCard(
            notice = notice,
            onClick = { onInspectNotice(notice) },
          )
        }
      }

      if (olderNotices.isNotEmpty()) {
        item(key = "toggle_older_notices") {
          TextButton(
            onClick = onToggleOlderNotices,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (showOlderNotices) {
                "收起更早通知 (${olderNotices.size})"
              } else {
                "展开更早通知 (${olderNotices.size})"
              },
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }
        if (showOlderNotices) {
          items(olderNotices, key = { "older_${it.id}" }) { notice ->
            ChaoxingNoticeCard(
              notice = notice,
              onClick = { onInspectNotice(notice) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ChaoxingNoticeCard(
  notice: ChaoxingNotice,
  onClick: () -> Unit,
) {
  val isSignIn = notice.isSignInRelated
  TguBentoCard(
    containerColor = if (isSignIn) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
      MaterialTheme.colorScheme.surfaceContainerLow
    },
    contentPadding = 14.dp,
    onClick = onClick,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (isSignIn) {
            Icon(
              imageVector = Icons.Rounded.NotificationsActive,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
          }
          Text(
            text = notice.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (isSignIn) {
          Spacer(modifier = Modifier.width(6.dp))
          TguStatusPill(label = "签到提醒", dotColor = MaterialTheme.colorScheme.primary)
        }
      }
      if (notice.preview.isNotBlank()) {
        Text(
          text = notice.preview,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      val meta = listOfNotNull(
        notice.senderName.takeIf(String::isNotBlank),
        notice.publishedAt.takeIf(String::isNotBlank),
      ).joinToString(" · ")
      if (meta.isNotBlank()) {
        Text(
          text = meta,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
