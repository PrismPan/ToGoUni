package com.togouni.app.chaoxing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSecondaryTabHost
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingTodoItem
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@Composable
fun ChaoxingHubSheetContent(
  initialSection: Int = 0,
  selectedSection: Int? = null,
  onSectionChanged: (Int) -> Unit = {},
  isSecondaryHost: Boolean = false,
  externalTodoSubTab: Int? = null,
  onExternalTodoSubTabChange: ((Int) -> Unit)? = null,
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
  )
  val pagerScope = rememberCoroutineScope()
  var sectionScrollJob by remember { mutableStateOf<Job?>(null) }
  val latestOnSectionChanged by rememberUpdatedState(onSectionChanged)
  val activeSection = if (isSecondaryHost) {
    (selectedSection ?: initialSection).coerceIn(0, 3)
  } else {
    internalPagerState.targetPage
  }
  fun switchSection(idx: Int) {
    val target = idx.coerceIn(0, 1)
    latestOnSectionChanged(target)
    if (!isSecondaryHost) {
      sectionScrollJob?.cancel()
      sectionScrollJob = pagerScope.launch {
        internalPagerState.animateScrollToPage(target, animationSpec = TguMochiMotion.pagerScroll)
      }
    }
  }
  if (!isSecondaryHost) {
    LaunchedEffect(internalPagerState) {
      snapshotFlow { internalPagerState.isScrollInProgress to internalPagerState.currentPage }
        .distinctUntilChanged()
        .collect { (scrolling, page) ->
          if (!scrolling) {
            latestOnSectionChanged(page)
          }
        }
    }
  }
  var showCompleted by rememberSaveable { mutableStateOf(false) }
  var showOlderNotices by rememberSaveable { mutableStateOf(false) }
  var internalTodoSubTab by rememberSaveable { mutableStateOf(0) }
  val activeTodoSubTab = externalTodoSubTab ?: internalTodoSubTab
  val updateTodoSubTab: (Int) -> Unit = { next ->
    internalTodoSubTab = next
    onExternalTodoSubTabChange?.invoke(next)
  }
  var inspectedTodo by remember { mutableStateOf<ChaoxingTodoItem?>(null) }
  var inspectedNotice by remember { mutableStateOf<ChaoxingNotice?>(null) }
  var codeSignInTarget by remember { mutableStateOf<ChaoxingSignInActivity?>(null) }
  var showLogoutConfirm by remember { mutableStateOf(false) }

  val horizontalPad = if (isSecondaryHost) 16.dp else 0.dp
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(bottom = if (isSecondaryHost) 0.dp else 8.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!errorMessage.isNullOrBlank()) {
      MochiSurface(
        shape = MochiRoundedRectangle(14.dp),
        color = MochiTheme.colorScheme.errorContainer,
        contentColor = MochiTheme.colorScheme.onErrorContainer,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = horizontalPad),
      ) {
        Text(
          text = errorMessage,
          style = MochiTheme.textStyles.bodySmall,
          color = MochiTheme.colorScheme.onErrorContainer,
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        )
      }
    }

    if (!isAuthenticated) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
          .verticalScroll(
            state = rememberScrollState(),
            flingBehavior = MochiScrollDefaults.flingBehavior(),
          )
          .padding(horizontal = horizontalPad),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        TguMochiHeroStage(
          eyebrow = "超星学习通",
          headline = "登录账号",
          subtitle = "同步课程、待交作业、图书馆选座与课堂签到",
        )

        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            MochiTextField(
              value = account,
              onValueChange = { account = it },
              placeholder = "手机号 / 邮箱 / 超星账号",
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
              modifier = Modifier.fillMaxWidth(),
            )
            MochiTextField(
              value = password,
              onValueChange = { password = it },
              placeholder = "登录密码",
              singleLine = true,
              secure = true,
              modifier = Modifier.fillMaxWidth(),
            )
            MochiButton(
              onClick = { onSubmitPasswordLogin(account.trim(), password) },
              enabled = !isLoading && account.isNotBlank() && password.isNotBlank(),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (isLoading) {
                MochiProgressRing(
                  progress = null,
                  size = 16.dp,
                  strokeWidth = 2.dp,
                  color = MochiTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
              }
              Text("安全登录并同步 DDL", style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold))
            }
          }
        }

        MochiButton(
          onClick = onOpenWebLogin,
          enabled = !isLoading,
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("网页登录（统一认证 / 单位号 / 滑块）", maxLines = 1, softWrap = false)
        }

        Text(
          text = "仅同步课程、作业截止时间与通知，不提供代签或刷课功能，账号凭据仅加密保存在本机。",
          style = MochiTheme.textStyles.labelSmall,
          color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        if (bottomContentPadding > 0.dp) {
          Spacer(modifier = Modifier.height(bottomContentPadding))
        }
      }
    } else {
      val pendingCount = remember(todos) { todos.count { it.isPending } }
      val signInNotices = remember(notices) { notices.filter { it.isSignInRelated } }

      if (!isSecondaryHost) {
        val sectionLabels = remember(pendingCount, signInNotices.size, notices.size) {
          persistentListOf(
            "待交作业 ($pendingCount)",
            if (signInNotices.isNotEmpty()) "通知 (${signInNotices.size} 条签到)" else "通知 (${notices.size})",
          )
        }
        MochiSegmentedControl(
          items = sectionLabels,
          selectedIndex = activeSection.coerceIn(0, 1),
          onSelect = { idx -> switchSection(idx) },
          modifier = Modifier.fillMaxWidth(),
        )
      }

      val sectionBody: @Composable (Int) -> Unit = { section ->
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
              todoSubTab = activeTodoSubTab,
              onSelectTodoSubTab = updateTodoSubTab,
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

      if (isSecondaryHost) {
        TguMochiSecondaryTabHost(
          selectedIndex = activeSection,
          pageCount = 4,
          onSelectPage = latestOnSectionChanged,
          swipeEnabled = !hasActiveSubPage,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          content = sectionBody,
        )
      } else {
        HorizontalPager(
          state = internalPagerState,
          beyondViewportPageCount = 1,
          userScrollEnabled = !hasActiveSubPage,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          pageContent = { section -> sectionBody(section) },
        )
      }

      if (!isSecondaryHost) {
        MochiButton(
          onClick = { onOpenOfficialApp(null) },
          style = MochiButtonStyle.Outlined,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("打开官方学习通 App", maxLines = 1, softWrap = false)
        }
      }
    }
  }

  TguMochiConfirmDialog(
    visible = showLogoutConfirm,
    onDismissRequest = { showLogoutConfirm = false },
    title = "确认退出学习通",
    message = "退出后将清除本机学习通登录状态与缓存数据，确认退出吗？",
    confirmLabel = "确认退出",
    destructive = true,
    onConfirm = {
      showLogoutConfirm = false
      onLogout()
    },
  )

  TguMochiPayloadSheet(
    value = inspectedTodo,
    title = { item -> item.title.ifBlank { "作业详情" } },
    onDismiss = { inspectedTodo = null },
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  ) { item ->
    val statusTone = when {
      item.isCompleted -> TguMochiTone.SUCCESS
      item.isOverdueUnsubmitted -> TguMochiTone.ERROR
      else -> TguMochiTone.WARNING
    }
    val deadlineLine = when {
      item.deadlineText.isNotBlank() -> item.deadlineText
      item.isOverdueUnsubmitted -> "已过截止时间"
      else -> "未标明截止时间"
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      TguMochiSheetHeroStage(
        eyebrow = item.displayStatusLabel,
        eyebrowTone = statusTone,
        headline = item.courseName.ifBlank { item.title },
        subtitle = "截止 · $deadlineLine",
      )
      TguMochiListSection(header = "任务信息") {
        if (item.courseName.isNotBlank()) {
          TguMochiListRow(title = "所属课程", value = item.courseName)
        }
        TguMochiListRow(title = "截止时间", value = deadlineLine)
        if (item.isExam) {
          TguMochiListRow(
            title = "任务类型",
            status = { TguMochiStatusChip(text = "在线考试", tone = TguMochiTone.PRIMARY) },
          )
        }
      }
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
      MochiButton(
        onClick = {
          inspectedTodo = null
          onOpenOfficialApp(item.detailUrl)
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("前往学习通")
      }
    }
  }

  TguMochiPayloadSheet(
    value = inspectedNotice,
    title = { notice -> notice.title.ifBlank { "课程通知" } },
    onDismiss = { inspectedNotice = null },
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  ) { notice ->
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      if (notice.isSignInRelated || notice.isExamRelated) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          if (notice.isSignInRelated) {
            TguMochiStatusChip(text = "签到提醒", tone = TguMochiTone.PRIMARY)
          }
          if (notice.isExamRelated) {
            TguMochiStatusChip(text = "考试相关", tone = TguMochiTone.WARNING)
          }
        }
      }
      val metaParts = listOfNotNull(
        notice.courseName.takeIf(String::isNotBlank),
        notice.senderName.takeIf(String::isNotBlank),
        notice.publishedAt.takeIf(String::isNotBlank),
      )
      TguMochiListSection(header = "通知内容") {
        if (metaParts.isNotEmpty()) {
          TguMochiListRow(
            title = metaParts.joinToString(" · "),
          )
        }
        Text(
          text = notice.preview.ifBlank { notice.title },
          style = MochiTheme.textStyles.body,
          color = MochiTheme.colorScheme.onSurface,
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        )
      }
      MochiButton(
        onClick = {
          inspectedNotice = null
          onOpenOfficialApp(notice.detailUrl)
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("打开学习通")
      }
    }
  }

  ChaoxingCodeSignInDialog(
    target = codeSignInTarget?.takeIf { v16Actions != null },
    onDismiss = { codeSignInTarget = null },
    onSubmit = { activeId, code ->
      codeSignInTarget = null
      v16Actions?.onSubmitCodeSignIn(activeId, code)
    },
  )

  TguMochiPayloadSheet(
    value = diagReport,
    title = { "学习通连接检测报告（已脱敏）" },
    onDismiss = onDismissDiagReport,
    detents = listOf(MochiSheetDetent.Large),
    actions = { report ->
      val context = LocalContext.current
      var copied by remember(report) { mutableStateOf(false) }
      MochiBarButton(
        text = if (copied) "已复制" else "复制",
        onClick = {
          val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Chaoxing Diag", report))
          copied = true
        },
      )
    },
  ) { report ->
    val lines = remember(report) { report.lines().toImmutableList() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(
        text = "已自动隐藏账号与会话 Cookie，可安全分享用于排查问题。",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiLogView(
        lines = lines,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 200.dp, max = 420.dp),
      )
    }
  }
}
