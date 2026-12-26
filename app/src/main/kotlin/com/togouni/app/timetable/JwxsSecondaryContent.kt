package com.togouni.app.timetable

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.app.hub.TguJwxsActions
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.extractChaoxingExamNoticeHint
import com.togouni.core.model.protocol.JwxsScheduleParser
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal enum class ExamCenterSourceTab {
  JWXS,
  CHAOXING,
}

@Immutable
internal data class ExamCardItem(
  val id: String,
  val title: String,
  val courseCode: String = "",
  val batchLabel: String = "",
  val timeText: String,
  val rawTimeText: String = "",
  val placeText: String,
  val seatText: String = "",
  val admissionTicket: String = "",
  val examNotice: String = "",
  val courseMeta: String = "",
  val detailBody: String = "",
  val detailUrl: String = "",
  val publishedAt: String = "",
  val sourceLabel: String,
  val isChaoxing: Boolean,
  val countdownText: String?,
  val isEnded: Boolean,
  val sortEpochMs: Long,
)

@Immutable
internal data class ExamCenterPartitions(
  val upcoming: List<ExamCardItem>,
  val ended: List<ExamCardItem>,
) {
  val totalCount: Int get() = upcoming.size + ended.size
}

/**
 * Pure Mochi 4-tab immersive secondary workbench for Tiangong University JWXS:
 * 0 = 概览 (Term Hero, Segmented Exam Center, Selection & Evaluation Summary)
 * 1 = 成绩 (Term GPA trend, Score distribution, GPA simulator, Grade details)
 * 2 = 方案 (Curriculum credit completion sector chart & module progress)
 * 3 = 教室 (One-tap "此刻有空" & filtered free classroom lookup)
 */
@Composable
fun JwxsSecondaryContent(
  state: TguHubUiState,
  pagerState: PagerState,
  bottomContentPadding: Dp,
  jwxsActions: TguJwxsActions,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit = {},
) {
  LaunchedEffect(pagerState) {
    snapshotFlow { pagerState.isScrollInProgress to pagerState.currentPage }
      .filter { (scrolling, _) -> !scrolling }
      .distinctUntilChanged()
      .collect { (_, page) ->
        jwxsActions.onSelectJwxsSection(page)
      }
  }

  LaunchedEffect(Unit) {
    jwxsActions.onPrewarmFreeClassrooms()
  }

  HorizontalPager(
    state = pagerState,
    beyondViewportPageCount = 0,
    modifier = Modifier.fillMaxSize(),
  ) { page ->
    when (page) {
      0 -> JwxsOverviewSection(
        state = state,
        bottomContentPadding = bottomContentPadding,
        onTriggerSync = jwxsActions.onTriggerJwxsSync,
        onToggleKeepAlive = jwxsActions.onToggleJwxsKeepAlive,
        onJumpToTimetable = onJumpToTimetable,
        onOpenChaoxingUrl = onOpenChaoxingUrl,
      )
      1 -> JwxsGradesSection(
        state = state,
        bottomContentPadding = bottomContentPadding,
        onSyncExpansion = jwxsActions.onSyncJwxsAcademicExpansion,
      )
      2 -> JwxsPlanSection(
        state = state,
        bottomContentPadding = bottomContentPadding,
        onSyncExpansion = jwxsActions.onSyncJwxsAcademicExpansion,
      )
      else -> JwxsFreeClassroomSection(
        state = state,
        bottomContentPadding = bottomContentPadding,
        onQueryNow = jwxsActions.onQueryFreeClassroomsNow,
        onQueryFiltered = jwxsActions.onQueryFreeClassrooms,
        onForceRefresh = jwxsActions.onForceRefreshFreeClassrooms,
        onSetDefaultZone = jwxsActions.onSetDefaultFreeZone,
        onTriggerSync = jwxsActions.onTriggerJwxsSync,
      )
    }
  }

  TguMochiPayloadSheet(
    value = state.jwxsAcademic.diagReport,
    title = { "教务数据连接检测报告" },
    onDismiss = jwxsActions.onDismissJwxsDiagReport,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Large,
    actions = { report ->
      val context = LocalContext.current
      var copied by remember(report) { mutableStateOf(false) }
      MochiBarButton(
        text = if (copied) "已复制" else "复制",
        onClick = {
          val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni URP Diag", report))
          copied = true
        },
      )
    },
  ) { report ->
    val lines = remember(report) { report.lines().toImmutableList() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(
        text = "已自动隐藏学号与会话令牌，可安全分享给开发者定位问题。",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiLogView(
        lines = lines,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 180.dp, max = 380.dp),
      )
    }
  }
}

@Composable
private fun JwxsOverviewSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onTriggerSync: () -> Unit,
  onToggleKeepAlive: (Boolean) -> Unit,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  val view = LocalView.current
  val weekProgress = (state.currentWeek.toFloat() / state.totalWeeks.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
  val academic = state.jwxsAcademic

  val jwxsExams = remember(state.savedJwxsExams) {
    buildJwxsExamPartitions(state.savedJwxsExams)
  }
  val chaoxingExams = remember(state.chaoxingTodos, state.chaoxingNotices) {
    buildChaoxingExamPartitions(state.chaoxingTodos, state.chaoxingNotices)
  }
  var selectedExamSource by remember { mutableStateOf(ExamCenterSourceTab.JWXS) }
  var showEndedJwxsExams by remember { mutableStateOf(false) }
  var showEndedChaoxingExams by remember { mutableStateOf(false) }
  var inspectedExam by remember { mutableStateOf<ExamCardItem?>(null) }
  var examInspectSeq by remember { mutableStateOf(0) }
  val activePartitions = if (selectedExamSource == ExamCenterSourceTab.JWXS) jwxsExams else chaoxingExams
  val showEndedActive = if (selectedExamSource == ExamCenterSourceTab.JWXS) showEndedJwxsExams else showEndedChaoxingExams

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // 1. Unboxed Mochi Academic Term & GPA Hero Stage
    item(key = "jwxs_hero_stage") {
      val gpaSubtitle = state.gpaSummary?.let { gpa ->
        "${JwxsScheduleParser.sanitizeGpaName(gpa.gpaName)} ${"%.2f".format(gpa.gpa)} · 已过 ${gpa.passedCourses}/${gpa.totalCourses} 门"
      } ?: if (academic.grades.isNotEmpty()) {
        "已缓存 ${academic.grades.size} 门成绩 · ${academic.planModules.size} 项方案模块"
      } else if (state.courses.isNotEmpty()) {
        "已同步 ${state.courses.size} 节课程 · 点击同步更新成绩"
      } else {
        "尚未同步本学期课表与学业数据"
      }
      val progressMeta = "学期进度 ${(weekProgress * 100).toInt()}%"

      TguMochiHeroStage(
        eyebrow = state.termCode.ifBlank { "天工大教务" },
        eyebrowTone = TguMochiTone.NEUTRAL,
        headline = "第 ${state.currentWeek} / ${state.totalWeeks} 周",
        subtitle = gpaSubtitle,
        meta = progressMeta,
        progress = weekProgress,
        actions = {
          MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onTriggerSync()
              },
              enabled = !state.jwxsLoading,
              modifier = Modifier.weight(1f),
            ) {
              if (state.jwxsLoading) {
                MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("同步中…", maxLines = 1, softWrap = false)
              } else {
                Text("同步教务", maxLines = 1, softWrap = false)
              }
            }
            MochiButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onJumpToTimetable()
              },
              style = MochiButtonStyle.Tonal,
              modifier = Modifier.weight(1f),
            ) {
              Text("查看课表", maxLines = 1, softWrap = false)
            }
          }
        },
      )
    }

    // 2. Session Keep-Alive & Academic Alerts in a single Mochi list section
    item(key = "jwxs_session_and_alerts") {
      val footerText = if (academic.selections.isNotEmpty()) {
        val totalSelCredits = academic.selections.sumOf { it.credit }
        "本学期已选 ${academic.selections.size} 门课程（共 ${"%.1f".format(totalSelCredits)} 学分），仅供核对，选退课请前往教务官网。"
      } else {
        null
      }
      TguMochiListSection(
        header = "会话与教务状态",
        footer = footerText,
      ) {
        TguMochiListRow(
          title = "教务登录状态自动保持",
          subtitle = "切回前台时自动检测登录态与考试安排，减少重复验证码",
          trailing = {
            MochiSwitch(
              checked = state.jwxsKeepAliveEnabled,
              onCheckedChange = onToggleKeepAlive,
            )
          },
        )
        if (academic.evaluationStatus.hasPending || academic.selections.isNotEmpty()) {
          val pending = academic.evaluationStatus.hasPending
          TguMochiListRow(
            title = "教学评教",
            subtitle = if (pending) {
              "待评：${academic.evaluationStatus.pendingCourseNames.take(4).joinToString("、")}"
            } else {
              "暂无待完成评教任务"
            },
            value = if (!pending) "评教正常" else null,
            status = if (pending) {
              { TguMochiStatusChip(text = "待评 ${academic.evaluationStatus.pendingCount} 门", tone = TguMochiTone.WARNING) }
            } else {
              null
            },
          )
        }
      }
    }

    // 3. Segmented Exam Center (Strict Source Isolation: JWXS Official | Chaoxing)
    item(key = "jwxs_exam_controls") {
      val examTabs = remember(jwxsExams.totalCount, chaoxingExams.totalCount) {
        persistentListOf(
          if (jwxsExams.totalCount > 0) "教务考试（${jwxsExams.totalCount}）" else "教务考试",
          if (chaoxingExams.totalCount > 0) "学习通考试（${chaoxingExams.totalCount}）" else "学习通考试",
        )
      }
      MochiSegmentedControl(
        selectedIndex = if (selectedExamSource == ExamCenterSourceTab.JWXS) 0 else 1,
        onSelect = { idx ->
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          selectedExamSource = if (idx == 0) ExamCenterSourceTab.JWXS else ExamCenterSourceTab.CHAOXING
        },
        items = examTabs,
        modifier = Modifier.fillMaxWidth(),
      )
    }

    item(key = "jwxs_exam_content") {
      TguMochiSegmentContent(
        targetState = selectedExamSource,
        direction = if (selectedExamSource == ExamCenterSourceTab.CHAOXING) 1 else -1,
        label = "jwxs_exam_source_switch",
      ) { sourceTab ->
        val tabPartitions = if (sourceTab == ExamCenterSourceTab.JWXS) jwxsExams else chaoxingExams
        val tabShowEnded = if (sourceTab == ExamCenterSourceTab.JWXS) showEndedJwxsExams else showEndedChaoxingExams
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
          if (tabPartitions.totalCount == 0) {
            TguMochiEmptyState(
              title = if (sourceTab == ExamCenterSourceTab.JWXS) "暂无教务官方考试" else "暂无学习通考试通知",
              message = if (sourceTab == ExamCenterSourceTab.JWXS) {
                "若学校已发布考试时间轴，同步教务即可自动识别考场与倒计时。"
              } else {
                "学习通线上考试或课程考试通知将归档在此，与教务正式考试分开展示。"
              },
              iconName = TguIconNames.EXAM,
              actionLabel = if (sourceTab == ExamCenterSourceTab.JWXS) {
                if (state.jwxsLoading) "正在同步…" else "同步教务考试安排"
              } else {
                null
              },
              onAction = if (sourceTab == ExamCenterSourceTab.JWXS && !state.jwxsLoading) {
                {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onTriggerSync()
                }
              } else {
                null
              },
            )
          } else {
            if (tabPartitions.upcoming.isNotEmpty()) {
              TguMochiListSection(
                header = if (sourceTab == ExamCenterSourceTab.JWXS) {
                  "教务待考（${tabPartitions.upcoming.size} 场）"
                } else {
                  "学习通待考（${tabPartitions.upcoming.size} 项）"
                },
              ) {
                tabPartitions.upcoming.forEach { exam ->
                  ExamCenterListRow(
                    exam = exam,
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      examInspectSeq++
                      inspectedExam = exam
                    },
                  )
                }
              }
            }

            if (tabPartitions.ended.isNotEmpty()) {
              val autoShowEnded = tabPartitions.upcoming.isEmpty()
              val expanded = autoShowEnded || tabShowEnded
              val chevronRotation = rememberTguChevronRotation(expanded)
              TguMochiListSection(
                header = if (autoShowEnded) "近期暂无待考" else null,
              ) {
                if (!autoShowEnded) {
                  TguMochiListRow(
                    title = "已结束（${tabPartitions.ended.size}）",
                    value = if (expanded) "收起" else "展开",
                    trailing = {
                      TguIcon(
                        name = TguIconNames.CHEVRON_DOWN,
                        contentDescription = null,
                        size = 18.dp,
                        tint = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.rotate(chevronRotation),
                      )
                    },
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      if (sourceTab == ExamCenterSourceTab.JWXS) {
                        showEndedJwxsExams = !showEndedJwxsExams
                      } else {
                        showEndedChaoxingExams = !showEndedChaoxingExams
                      }
                    },
                  )
                }
                TguMochiExpandable(
                  visible = expanded,
                  label = "jwxs_ended_exams_${sourceTab.name}",
                ) {
                  Column(modifier = Modifier.fillMaxWidth()) {
                    tabPartitions.ended.forEach { exam ->
                      ExamCenterListRow(
                        exam = exam,
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          examInspectSeq++
                          inspectedExam = exam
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
  }

  ExamDetailBottomSheet(
    exam = inspectedExam,
    requestKey = examInspectSeq,
    onDismiss = { inspectedExam = null },
    onJumpToTimetable = onJumpToTimetable,
    onOpenChaoxingUrl = onOpenChaoxingUrl,
  )
}

@Composable
private fun ExamCenterListRow(
  exam: ExamCardItem,
  onClick: () -> Unit,
) {
  val venueParts = if (exam.isChaoxing) {
    listOf(exam.timeText.ifBlank { "时间待定" }, exam.placeText).filter { it.isNotBlank() }
  } else {
    listOfNotNull(
      exam.timeText.ifBlank { "时间待定" },
      exam.placeText.takeIf { it.isNotBlank() },
      exam.seatText.takeIf { it.isNotBlank() }?.let { "座 $it" },
    )
  }
  val badge = exam.countdownText ?: exam.sourceLabel
  val isUrgent = !exam.isEnded && (badge == "进行中" || badge.startsWith("今天") || badge.startsWith("明天"))

  TguMochiListRow(
    title = exam.title,
    subtitle = venueParts.joinToString(" · "),
    value = if (exam.isEnded || !isUrgent) badge else null,
    status = if (isUrgent) {
      {
        TguMochiStatusChip(
          text = badge,
          tone = if (badge == "进行中") TguMochiTone.PRIMARY else TguMochiTone.WARNING,
        )
      }
    } else {
      null
    },
    leadingStyle = MochiListLeadingStyle.Symbol,
    leading = {
      TguIcon(
        name = TguIconNames.EXAM,
        contentDescription = null,
        size = 20.dp,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
      )
    },
    enabled = !exam.isEnded,
    chevron = true,
    onClick = onClick,
  )
}

@Composable
private fun ExamDetailBottomSheet(
  exam: ExamCardItem?,
  requestKey: Int,
  onDismiss: () -> Unit,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit,
) {
  TguMochiPayloadSheet(
    value = exam,
    requestKey = requestKey,
    title = { item -> if (item.isChaoxing) "学习通考务详情" else "教务考务详情" },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
    initialDetent = MochiSheetDetent.Medium,
  ) { item ->
    val context = LocalContext.current
    val view = LocalView.current
    var copied by remember(item.id) { mutableStateOf(false) }

    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      val heroSubtitle = listOfNotNull(
        item.batchLabel.takeIf { it.isNotBlank() },
        item.countdownText?.takeIf { it.isNotBlank() },
        item.courseCode.takeIf { it.isNotBlank() },
      ).joinToString(" · ").ifBlank { null }

      TguMochiSheetHeroStage(
        eyebrow = item.sourceLabel,
        eyebrowTone = if (item.isEnded) TguMochiTone.NEUTRAL else TguMochiTone.PRIMARY,
        headline = item.title,
        subtitle = heroSubtitle,
      )

      TguMochiListSection(header = "考务信息") {
        if (!item.isChaoxing) {
          TguMochiListRow(
            title = "考试时间",
            value = item.rawTimeText.ifBlank { item.timeText.ifBlank { "暂未公布" } },
          )
          TguMochiListRow(
            title = "考场地点",
            value = item.placeText.ifBlank { "暂未公布" },
          )
          TguMochiListRow(
            title = "座位号",
            value = item.seatText.ifBlank { "暂未分配" },
          )
          TguMochiListRow(
            title = "准考证号",
            value = item.admissionTicket.ifBlank { "暂未公布" },
          )
          TguMochiListRow(
            title = "考试提示",
            subtitle = item.examNotice.ifBlank { "无特殊提示，请提前 15 分钟携带有效证件入场" },
          )
        } else {
          if (item.courseMeta.isNotBlank()) {
            TguMochiListRow(title = "所属课程", value = item.courseMeta)
          }
          TguMochiListRow(
            title = if (item.sourceLabel == "线上考试") "截止时间" else "考试时间",
            value = item.rawTimeText.ifBlank { item.timeText.ifBlank { "详见通知正文" } },
          )
          if (item.placeText.isNotBlank()) {
            TguMochiListRow(title = "考场 / 地点", value = item.placeText)
          }
          if (item.publishedAt.isNotBlank()) {
            TguMochiListRow(title = "发布时间", value = item.publishedAt)
          }
        }
      }

      if (item.isChaoxing && item.detailBody.isNotBlank()) {
        TguMochiListSection(header = "通知全文") {
          SelectionContainer {
            Text(
              text = item.detailBody,
              style = MochiTheme.textStyles.body,
              color = MochiTheme.colorScheme.onSurface,
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            )
          }
        }
      }

      MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
        MochiButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val copyText = buildExamCopySummary(item)
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Exam Info", copyText))
            copied = true
          },
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.weight(1f),
        ) {
          Text(if (copied) "已复制" else "复制信息", maxLines = 1, softWrap = false)
        }
        if (!item.isChaoxing) {
          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDismiss()
              onJumpToTimetable()
            },
            modifier = Modifier.weight(1f),
          ) {
            Text("查看课表", maxLines = 1, softWrap = false)
          }
        } else {
          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onDismiss()
              onOpenChaoxingUrl(item.detailUrl.takeIf { it.isNotBlank() })
            },
            modifier = Modifier.weight(1f),
          ) {
            Text("前往学习通", maxLines = 1, softWrap = false)
          }
        }
      }
    }
  }
}

internal fun buildExamCopySummary(exam: ExamCardItem): String = buildString {
  append(exam.title)
  if (exam.batchLabel.isNotBlank()) append("（${exam.batchLabel}）")
  append('\n')
  append("时间：").append(exam.rawTimeText.ifBlank { exam.timeText.ifBlank { "待定" } })
  if (exam.placeText.isNotBlank()) {
    append('\n').append("地点：").append(exam.placeText)
  }
  if (exam.seatText.isNotBlank()) {
    append(" · 座位 ").append(exam.seatText)
  }
  if (exam.examNotice.isNotBlank()) {
    append('\n').append("提示：").append(exam.examNotice)
  }
}

private val EXAM_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

internal fun buildJwxsExamPartitions(
  exams: List<JwxsExamItem>,
  today: LocalDate = LocalDate.now(EXAM_CHINA_ZONE),
  nowEpochMs: Long = System.currentTimeMillis(),
): ExamCenterPartitions {
  val items = exams.map { exam ->
    val startMs = exam.startEpochMs
    val examDate = startMs?.let {
      Instant.ofEpochMilli(it).atZone(EXAM_CHINA_ZONE).toLocalDate()
    } ?: parseExamLocalDate(exam.timeText)
    val endMs = parseExamEndEpochMs(exam.timeText, examDate)
    val effectiveEndMs = endMs ?: startMs
    val isInProgress = startMs != null && endMs != null && nowEpochMs in startMs..endMs
    val isEnded = when {
      isInProgress -> false
      effectiveEndMs != null -> effectiveEndMs < nowEpochMs
      examDate != null -> examDate.isBefore(today)
      else -> false
    }
    val startClock = extractStartClock(exam.timeText)
    val countdown = when {
      isInProgress -> "进行中"
      isEnded -> "已结束"
      examDate != null && examDate == today && startClock.isNotBlank() -> "今天 $startClock"
      else -> formatDateCountdown(examDate, today)
    }
    val displayTime = formatCardExamTimeText(rawTimeText = exam.timeText, examDate = examDate)
    val sortMs = startMs
      ?: examDate?.atStartOfDay(EXAM_CHINA_ZONE)?.toInstant()?.toEpochMilli()
      ?: Long.MAX_VALUE
    ExamCardItem(
      id = "jwxs_${exam.id.ifBlank { "${exam.courseName}_${exam.timeText}_${exam.place}" }}",
      title = exam.courseName,
      courseCode = exam.courseCode,
      batchLabel = exam.examName,
      timeText = displayTime,
      rawTimeText = exam.timeText.ifBlank { displayTime },
      placeText = exam.place,
      seatText = exam.seat,
      admissionTicket = exam.admissionTicket,
      examNotice = exam.examNotice,
      sourceLabel = "教务官方",
      isChaoxing = false,
      countdownText = countdown,
      isEnded = isEnded,
      sortEpochMs = sortMs,
    )
  }
  val (ended, upcoming) = items.partition { it.isEnded }
  return ExamCenterPartitions(
    upcoming = upcoming.sortedBy { it.sortEpochMs },
    ended = ended.sortedByDescending { it.sortEpochMs },
  )
}

internal fun buildChaoxingExamPartitions(
  todos: List<ChaoxingTodoItem>,
  notices: List<ChaoxingNotice>,
  today: LocalDate = LocalDate.now(EXAM_CHINA_ZONE),
  nowEpochMs: Long = System.currentTimeMillis(),
): ExamCenterPartitions {
  val result = mutableListOf<ExamCardItem>()

  todos
    .filter { it.isExam && !it.isCompleted }
    .forEach { todo ->
      val ddlMs = todo.deadlineEpochMs
      val ddlDate = ddlMs?.let {
        Instant.ofEpochMilli(it).atZone(EXAM_CHINA_ZONE).toLocalDate()
      } ?: parseExamLocalDate(todo.deadlineText)
      val isEnded = todo.isOverdue ||
        (ddlMs != null && ddlMs < nowEpochMs) ||
        (ddlMs == null && ddlDate != null && ddlDate.isBefore(today))
      val countdown = ddlDate?.let { target ->
        val days = ChronoUnit.DAYS.between(today, target)
        when {
          days < 0L || isEnded -> "已截止"
          days == 0L -> "今天截止"
          days == 1L -> "明天截止"
          else -> "剩 ${days} 天"
        }
      } ?: if (isEnded) "已截止" else null
      val sortMs = ddlMs
        ?: ddlDate?.atStartOfDay(EXAM_CHINA_ZONE)?.toInstant()?.toEpochMilli()
        ?: Long.MAX_VALUE
      val rawDdl = todo.deadlineText.ifBlank { todo.displayStatusLabel }
      result += ExamCardItem(
        id = "cx_todo_${todo.id}",
        title = listOf(todo.courseName, todo.title).filter { it.isNotBlank() }.distinct().joinToString(" · "),
        timeText = if (todo.deadlineText.isNotBlank()) "截止 ${todo.deadlineText}" else todo.displayStatusLabel,
        rawTimeText = rawDdl,
        placeText = "学习通线上考试/测验",
        courseMeta = todo.courseName,
        detailBody = listOfNotNull(
          todo.title.takeIf { it.isNotBlank() },
          todo.displayStatusLabel.takeIf { it.isNotBlank() }?.let { "当前状态：$it" },
        ).joinToString("\n"),
        detailUrl = todo.detailUrl,
        sourceLabel = "线上考试",
        isChaoxing = true,
        countdownText = countdown,
        isEnded = isEnded,
        sortEpochMs = sortMs,
      )
    }

  val staleCutoffMs = nowEpochMs - 45L * 86_400_000L
  val noticeCards = notices
    .filter { it.isExamRelated }
    .mapNotNull { notice ->
      val hint = extractChaoxingExamNoticeHint(
        title = notice.title,
        preview = notice.preview,
        publishedAt = notice.publishedAt,
        nowEpochMs = nowEpochMs,
      )
      val extractedDate = hint.examDateIso.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
      val pubMs = notice.publishedEpochMs(nowEpochMs)
      if (pubMs != null && pubMs < staleCutoffMs && (extractedDate == null || extractedDate.isBefore(today))) {
        return@mapNotNull null
      }
      val isEnded = extractedDate != null && extractedDate.isBefore(today)
      val countdown = formatDateCountdown(extractedDate, today)
      val placeLine = listOf(
        notice.courseName.takeIf { it.isNotBlank() },
        hint.examPlaceText.takeIf { it.isNotBlank() },
      ).filterNotNull().joinToString(" · ").ifBlank { notice.preview.take(40) }
      val sortMs = extractedDate?.atStartOfDay(EXAM_CHINA_ZONE)?.toInstant()?.toEpochMilli()
        ?: pubMs
        ?: Long.MAX_VALUE
      val cardTime = when {
        hint.examTimeText.isNotBlank() -> formatCardExamTimeText(hint.examTimeText, extractedDate)
        notice.publishedAt.isNotBlank() -> "发布于 ${notice.publishedAt}"
        else -> "点击查看通知全文"
      }
      ExamCardItem(
        id = "cx_notice_${notice.id}",
        title = notice.title,
        timeText = cardTime,
        rawTimeText = hint.examTimeText.ifBlank { notice.publishedAt },
        placeText = placeLine,
        courseMeta = notice.courseName,
        detailBody = notice.preview.ifBlank { notice.title },
        detailUrl = notice.detailUrl,
        publishedAt = notice.publishedAt,
        sourceLabel = "课程通知",
        isChaoxing = true,
        countdownText = countdown,
        isEnded = isEnded,
        sortEpochMs = sortMs,
      )
    }
  val (endedNotices, upcomingNotices) = noticeCards.partition { it.isEnded }
  result += upcomingNotices
  result += endedNotices.sortedByDescending { it.sortEpochMs }.take(10)

  val (ended, upcoming) = result.partition { it.isEnded }
  return ExamCenterPartitions(
    upcoming = upcoming.sortedBy { it.sortEpochMs },
    ended = ended.sortedByDescending { it.sortEpochMs },
  )
}

private val EXAM_DATE_REGEX = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""")
private val EXAM_WEEK_TAG_REGEX = Regex("""第?\s*(\d{1,2})\s*周""")
private val EXAM_CLOCK_RANGE_REGEX = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)\s*[-–—~～至]\s*([01]?\d|2[0-3]):([0-5]\d)(?!\d)""")
private val EXAM_SINGLE_CLOCK_REGEX = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)""")
private val EXAM_END_CLOCK_REGEX = Regex("""\d{1,2}:\d{2}\s*[-–—~～至]\s*([01]?\d|2[0-3]):([0-5]\d)""")

internal fun formatCardExamTimeText(rawTimeText: String, examDate: LocalDate?): String {
  val trimmed = rawTimeText.trim()
  val rangeMatch = EXAM_CLOCK_RANGE_REGEX.find(trimmed)
  val clockDisplay = when {
    rangeMatch != null -> {
      val sh = rangeMatch.groupValues[1].padStart(2, '0')
      val sm = rangeMatch.groupValues[2]
      val eh = rangeMatch.groupValues[3].padStart(2, '0')
      val em = rangeMatch.groupValues[4]
      "$sh:$sm–$eh:$em"
    }
    else -> EXAM_SINGLE_CLOCK_REGEX.find(trimmed)?.let { m ->
      "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
    }.orEmpty()
  }
  val weekTag = EXAM_WEEK_TAG_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { "第${it}周" }.orEmpty()

  if (examDate != null) {
    val weekday = when (examDate.dayOfWeek.value) {
      1 -> "周一"
      2 -> "周二"
      3 -> "周三"
      4 -> "周四"
      5 -> "周五"
      6 -> "周六"
      else -> "周日"
    }
    val dateLabel = "${examDate.monthValue}月${examDate.dayOfMonth}日 $weekday"
    return buildString {
      append(dateLabel)
      if (clockDisplay.isNotBlank()) {
        append(' ').append(clockDisplay)
      } else {
        append(" · 时段待公布")
      }
      if (weekTag.isNotBlank()) {
        append(" · ").append(weekTag)
      }
    }
  }

  return trimmed.ifBlank { "时间待定" }
}

private fun extractStartClock(timeText: String): String =
  EXAM_SINGLE_CLOCK_REGEX.find(timeText)?.let { m ->
    "${m.groupValues[1].padStart(2, '0')}:${m.groupValues[2]}"
  }.orEmpty()

private fun parseExamEndEpochMs(timeText: String, examDate: LocalDate?): Long? {
  val date = examDate ?: return null
  val m = EXAM_END_CLOCK_REGEX.find(timeText) ?: return null
  val hour = m.groupValues[1].toIntOrNull() ?: return null
  val minute = m.groupValues[2].toIntOrNull() ?: return null
  return runCatching {
    date.atTime(hour, minute).atZone(EXAM_CHINA_ZONE).toInstant().toEpochMilli()
  }.getOrNull()
}

private fun parseExamLocalDate(raw: String): LocalDate? {
  val m = EXAM_DATE_REGEX.find(raw) ?: return null
  val y = m.groupValues[1].toIntOrNull() ?: return null
  val mo = m.groupValues[2].toIntOrNull() ?: return null
  val d = m.groupValues[3].toIntOrNull() ?: return null
  return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
}

private fun formatDateCountdown(target: LocalDate?, today: LocalDate): String? {
  if (target == null) return null
  val days = ChronoUnit.DAYS.between(today, target)
  return when {
    days < 0L -> "已结束"
    days == 0L -> "今天"
    days == 1L -> "明天"
    else -> "剩 ${days} 天"
  }
}
