package com.togouni.app.chaoxing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.sortChaoxingNoticesByTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun ChaoxingHubSheetContent(
  initialSection: Int = 0,
  onSectionChanged: (Int) -> Unit = {},
  isSecondaryHost: Boolean = false,
  externalPagerState: PagerState? = null,
  bottomContentPadding: Dp = 0.dp,
  isAuthenticated: Boolean,
  accountHint: String,
  courses: List<ChaoxingCourse> = emptyList(),
  todos: List<ChaoxingTodoItem>,
  notices: List<ChaoxingNotice>,
  expansion: ChaoxingExpansionState = ChaoxingExpansionState(),
  v16Actions: TguChaoxingActions? = null,
  showOverdueUnsubmitted: Boolean,
  isLoading: Boolean,
  errorMessage: String?,
  onSubmitPasswordLogin: (account: String, password: String) -> Unit,
  onOpenWebLogin: () -> Unit,
  onRefresh: () -> Unit,
  onLogout: () -> Unit,
  onOpenOfficialApp: (detailUrl: String?) -> Unit,
  diagReport: String? = null,
  onDismissDiagReport: () -> Unit = {},
  hasActiveSubPage: Boolean = false,
  onSubPageHeaderChange: (ChaoxingSubPageHeader?) -> Unit = {},
) {
  var account by rememberSaveable { mutableStateOf(accountHint) }
  var password by remember { mutableStateOf("") }
  val internalPagerState = rememberPagerState(
    initialPage = initialSection.coerceIn(0, 1),
    pageCount = { 2 },
  ) // 0 = 待交作业, 1 = 通知与签到
  val sectionPagerState = externalPagerState ?: internalPagerState
  val pagerScope = rememberCoroutineScope()
  var sectionScrollJob by remember { mutableStateOf<Job?>(null) }
  val latestOnSectionChanged by rememberUpdatedState(onSectionChanged)
  val activeSection = sectionPagerState.targetPage
  fun switchSection(idx: Int) {
    val target = idx.coerceIn(0, 1)
    latestOnSectionChanged(target)
    sectionScrollJob?.cancel()
    sectionScrollJob = pagerScope.launch {
      sectionPagerState.animateScrollToPage(target, animationSpec = tween(200, easing = FastOutSlowInEasing))
    }
  }
  LaunchedEffect(sectionPagerState) {
    snapshotFlow { sectionPagerState.isScrollInProgress to sectionPagerState.currentPage }
      .distinctUntilChanged()
      .collect { (scrolling, page) ->
        if (!scrolling) {
          latestOnSectionChanged(page)
        }
      }
  }
  var showCompleted by rememberSaveable { mutableStateOf(false) }
  var showOlderNotices by rememberSaveable { mutableStateOf(false) }
  var todoSubTab by rememberSaveable { mutableStateOf(0) }
  var inspectedTodo by remember { mutableStateOf<ChaoxingTodoItem?>(null) }
  var inspectedNotice by remember { mutableStateOf<ChaoxingNotice?>(null) }
  var codeSignInTarget by remember { mutableStateOf<ChaoxingSignInActivity?>(null) }
  var showLogoutConfirm by remember { mutableStateOf(false) }
  val semantic = MaterialTheme.tguSemanticColors

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp)
      .padding(bottom = if (isSecondaryHost) 0.dp else 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!isSecondaryHost) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Text("超星学习通", style = MaterialTheme.typography.titleLarge)
            Text(
              text = if (isAuthenticated) {
                listOfNotNull(
                  accountHint.takeIf(String::isNotBlank),
                  "作业截止提醒 · 考试与签到通知",
                ).joinToString(" · ")
              } else {
                "课程作业截止时间 · 考试与签到通知"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        if (isAuthenticated) {
          IconButton(onClick = onRefresh, enabled = !isLoading) {
            if (isLoading) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = "刷新学习通")
            }
          }
          IconButton(onClick = { showLogoutConfirm = true }, enabled = !isLoading) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "退出学习通")
          }
        }
      }
    }

    if (!errorMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = errorMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
      }
    }

    if (!isAuthenticated) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        TguBentoCard {
          Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "手机号 / 账号直登",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            OutlinedTextField(
              value = account,
              onValueChange = { account = it },
              label = { Text("手机号 / 邮箱 / 超星账号") },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = password,
              onValueChange = { password = it },
              label = { Text("登录密码") },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              visualTransformation = PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth(),
            )
            Button(
              onClick = { onSubmitPasswordLogin(account.trim(), password) },
              enabled = !isLoading && account.isNotBlank() && password.isNotBlank(),
              shape = RoundedCornerShape(16.dp),
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
              }
              Text("安全登录并同步 DDL", fontWeight = FontWeight.SemiBold)
            }
          }
        }

        FilledTonalButton(
          onClick = onOpenWebLogin,
          enabled = !isLoading,
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("网页登录（兼容天工大统一认证 / 单位号 / 滑块）", fontWeight = FontWeight.SemiBold)
        }

        Text(
          text = "仅同步课程、作业截止时间与通知，不提供代签或刷课功能，账号凭据仅加密保存在本机。",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (bottomContentPadding > 0.dp) {
          Spacer(modifier = Modifier.height(bottomContentPadding))
        }
      }
    } else {
      val pendingCount = remember(todos) { todos.count { it.isPending } }
      val signInNotices = remember(notices) { notices.filter { it.isSignInRelated } }

      if (!isSecondaryHost) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          FilterChip(
            selected = activeSection == 0,
            onClick = { switchSection(0) },
            label = { Text("待交作业 ($pendingCount)") },
            leadingIcon = {
              Icon(Icons.Rounded.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(16.dp))
            },
          )
          FilterChip(
            selected = activeSection == 1,
            onClick = { switchSection(1) },
            label = {
              Text(
                if (signInNotices.isNotEmpty()) "通知 · ${signInNotices.size} 条签到" else "通知 (${notices.size})",
              )
            },
            leadingIcon = {
              Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
            },
          )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      }

      HorizontalPager(
        state = sectionPagerState,
        beyondViewportPageCount = 0,
        userScrollEnabled = !hasActiveSubPage,
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      ) { section ->
        Column(
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (section == 0) {
            ChaoxingTodoDashboardTab(
              todos = todos,
              notices = notices,
              expansion = expansion,
              isLoading = isLoading,
              showOverdueUnsubmitted = showOverdueUnsubmitted,
              isSecondaryHost = isSecondaryHost,
              todoSubTab = todoSubTab,
              onSelectTodoSubTab = { todoSubTab = it },
              showCompleted = showCompleted,
              onToggleShowCompleted = { showCompleted = !showCompleted },
              showOlderNotices = showOlderNotices,
              onToggleOlderNotices = { showOlderNotices = !showOlderNotices },
              bottomContentPadding = bottomContentPadding,
              v16Actions = v16Actions,
              onSubPageHeaderChange = onSubPageHeaderChange,
              onOpenOfficialApp = onOpenOfficialApp,
              onInspectTodo = { inspectedTodo = it },
              onInspectNotice = { inspectedNotice = it },
            )
          } else if (isSecondaryHost && v16Actions != null && section == 1) {
            ChaoxingLibrarySeatTab(
              expansion = expansion,
              bottomContentPadding = bottomContentPadding,
              actions = v16Actions,
              onSubPageHeaderChange = onSubPageHeaderChange,
            )
          } else if (isSecondaryHost && v16Actions != null && section == 2) {
            ChaoxingCourseChaptersTab(
              courses = courses,
              notices = notices,
              expansion = expansion,
              bottomContentPadding = bottomContentPadding,
              actions = v16Actions,
              onInspectNotice = { inspectedNotice = it },
              onSubPageHeaderChange = onSubPageHeaderChange,
            )
          } else if (isSecondaryHost && v16Actions != null) {
            ChaoxingSignInTab(
              expansion = expansion,
              bottomContentPadding = bottomContentPadding,
              actions = v16Actions,
              onRequestCodeSignIn = { target -> codeSignInTarget = target },
            )
          } else {
        ChaoxingNoticesFeed(
          notices = notices,
          isLoading = isLoading,
          showOlderNotices = showOlderNotices,
          onToggleOlderNotices = { showOlderNotices = !showOlderNotices },
          bottomContentPadding = bottomContentPadding,
          onInspectNotice = { inspectedNotice = it },
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        )
      }
        }
      }

      if (!isSecondaryHost) {
        OutlinedButton(
          onClick = { onOpenOfficialApp(null) },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("打开官方学习通 App（提交作业 / 签到）")
        }
      }
    }
  }

  if (showLogoutConfirm) {
    AlertDialog(
      onDismissRequest = { showLogoutConfirm = false },
      title = { Text("确认退出学习通") },
      text = { Text("退出后将清除本机学习通登录状态与缓存数据，确认退出吗？") },
      confirmButton = {
        Button(
          onClick = {
            showLogoutConfirm = false
            onLogout()
          },
        ) {
          Text("确认退出")
        }
      },
      dismissButton = {
        TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
      },
    )
  }

  // Assignment / Exam Detail Dialog (shows full info before optional handoff to official Chaoxing)
  inspectedTodo?.let { item ->
    val badgeColor = when {
      item.isCompleted -> semantic.success
      item.isOverdueUnsubmitted -> MaterialTheme.colorScheme.error
      else -> semantic.warning
    }
    AlertDialog(
      onDismissRequest = { inspectedTodo = null },
      title = {
        Text(
          text = item.title,
          style = MaterialTheme.typography.titleLarge,
        )
      },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TguStatusPill(label = item.displayStatusLabel, dotColor = badgeColor)
            if (item.isExam) {
              TguStatusPill(label = "在线考试", dotColor = MaterialTheme.colorScheme.primary)
            }
          }
          if (item.courseName.isNotBlank()) {
            Text(
              text = "所属课程：${item.courseName}",
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.primary,
            )
          }
          val deadlineLine = when {
            item.deadlineText.isNotBlank() -> item.deadlineText
            item.isOverdueUnsubmitted -> "已过截止时间"
            else -> "未标明截止时间"
          }
          Text(
            text = "截止时间：$deadlineLine",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (v16Actions != null) {
            val existingDraft = expansion.workDrafts.firstOrNull { it.workId == item.id }
            ChaoxingWorkDraftEditorBlock(
              todo = item,
              existingDraft = existingDraft,
              onSaveDraft = { text ->
                v16Actions.onSaveWorkDraft(
                  item.id,
                  item.courseId,
                  item.courseName,
                  item.title,
                  text,
                  item.detailUrl,
                )
              },
              onDeleteDraft = { v16Actions.onDeleteWorkDraft(item.id) },
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            inspectedTodo = null
            onOpenOfficialApp(item.detailUrl)
          },
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("前往学习通")
        }
      },
      dismissButton = {
        TextButton(onClick = { inspectedTodo = null }) { Text("关闭") }
      },
    )
  }

  // Notice Detail Dialog (full untruncated scrollable content + official Chaoxing button)
  inspectedNotice?.let { notice ->
    AlertDialog(
      onDismissRequest = { inspectedNotice = null },
      title = {
        Text(
          text = notice.title,
          style = MaterialTheme.typography.titleLarge,
        )
      },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (notice.isSignInRelated || notice.isExamRelated) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              if (notice.isSignInRelated) {
                TguStatusPill(label = "签到提醒", dotColor = MaterialTheme.colorScheme.primary)
              }
              if (notice.isExamRelated) {
                TguStatusPill(label = "考试相关", dotColor = semantic.warning)
              }
            }
          }
          val metaParts = listOfNotNull(
            notice.courseName.takeIf(String::isNotBlank),
            notice.senderName.takeIf(String::isNotBlank),
            notice.publishedAt.takeIf(String::isNotBlank),
          )
          if (metaParts.isNotEmpty()) {
            Text(
              text = metaParts.joinToString(" · "),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
          Text(
            text = notice.preview.ifBlank { notice.title },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            inspectedNotice = null
            onOpenOfficialApp(notice.detailUrl)
          },
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("打开学习通")
        }
      },
      dismissButton = {
        TextButton(onClick = { inspectedNotice = null }) { Text("关闭") }
      },
    )
  }

  codeSignInTarget?.let { target ->
    if (v16Actions != null) {
      ChaoxingCodeSignInDialog(
        target = target,
        onDismiss = { codeSignInTarget = null },
        onSubmit = { code ->
          codeSignInTarget = null
          v16Actions.onSubmitCodeSignIn(target.activeId, code)
        },
      )
    }
  }

  diagReport?.let { report ->
    val context = LocalContext.current
    var copied by remember(report) { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = onDismissDiagReport,
      title = { Text("学习通连接检测报告（已隐藏敏感信息）") },
      text = {
        SelectionContainer {
          Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            Text(
              text = report,
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
          }
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Chaoxing Diag", report))
            copied = true
          },
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (copied) "已复制" else "复制报告")
        }
      },
      confirmButton = {
        TextButton(onClick = onDismissDiagReport) { Text("关闭") }
      },
    )
  }
}
