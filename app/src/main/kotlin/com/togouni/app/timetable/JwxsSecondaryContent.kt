package com.togouni.app.timetable

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.app.hub.TguJwxsActions
import com.togouni.core.designsystem.charts.TguProgressRing
import com.togouni.core.designsystem.components.LocalTguSheetDismiss
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingNotice
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.extractChaoxingExamNoticeHint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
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
 * V1.5 4-tab immersive secondary workbench for Tiangong University JWXS:
 * 0 = 概览 (Term Hero, Unified Exam Center, Selection & Evaluation Summary)
 * 1 = 成绩 (Term GPA trend, Score distribution, GPA simulator, Grade details)
 * 2 = 方案 (Curriculum credit completion donut & module progress)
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
  // Unidirectional pager settle sync (never loops back to pagerState)
  LaunchedEffect(pagerState) {
    snapshotFlow { pagerState.isScrollInProgress to pagerState.currentPage }
      .filter { (scrolling, _) -> !scrolling }
      .distinctUntilChanged()
      .collect { (_, page) ->
        jwxsActions.onSelectJwxsSection(page)
      }
  }

  // Silently prewarm `/freeClassroom/index` catalog once entering the JWXS workbench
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
        onSyncExpansion = jwxsActions.onSyncJwxsAcademicExpansion,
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

  state.jwxsAcademic.diagReport?.let { report ->
    val context = LocalContext.current
    var copied by remember(report) { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = jwxsActions.onDismissJwxsDiagReport,
      title = { Text("教务数据连接检测报告（已隐藏敏感信息）") },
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
            clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni URP Diag", report))
            copied = true
          },
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (copied) "已复制" else "复制报告")
        }
      },
      confirmButton = {
        TextButton(onClick = jwxsActions.onDismissJwxsDiagReport) { Text("关闭") }
      },
    )
  }
}

@Composable
private fun JwxsOverviewSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onTriggerSync: () -> Unit,
  onSyncExpansion: () -> Unit,
  onToggleKeepAlive: (Boolean) -> Unit,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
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
  val activePartitions = if (selectedExamSource == ExamCenterSourceTab.JWXS) jwxsExams else chaoxingExams
  val showEndedActive = if (selectedExamSource == ExamCenterSourceTab.JWXS) showEndedJwxsExams else showEndedChaoxingExams

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Academic Term & GPA Hero
    item {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = state.termCode.ifBlank { "当前学期 · 天工大教务" },
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "第 ${state.currentWeek} / ${state.totalWeeks} 周",
              style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
            )
            val gpaLine = state.gpaSummary?.let { gpa ->
              "绩点 ${"%.2f".format(gpa.gpa)} · 已过 ${gpa.passedCourses}/${gpa.totalCourses} 门"
            } ?: if (academic.grades.isNotEmpty()) {
              "已缓存 ${academic.grades.size} 门成绩 · ${academic.planModules.size} 项方案模块"
            } else if (state.courses.isNotEmpty()) {
              "已同步 ${state.courses.size} 节课程 · 点击同步更新成绩"
            } else {
              "尚未同步本学期课表与学业数据"
            }
            Text(
              text = gpaLine,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          TguProgressRing(
            progress = weekProgress,
            centerText = "${(weekProgress * 100).toInt()}%",
            progressColor = MaterialTheme.colorScheme.primary,
          )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onTriggerSync()
            },
            enabled = !state.jwxsLoading,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.weight(1f),
          ) {
            if (state.jwxsLoading) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text("同步中…", fontWeight = FontWeight.SemiBold)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("同步教务", fontWeight = FontWeight.SemiBold)
            }
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onJumpToTimetable()
            },
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("查看课表", fontWeight = FontWeight.SemiBold)
          }
        }
      }
    }

    // 2. Session Keep-Alive Toggle
    item {
      TguBentoCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "教务登录状态自动保持",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = "打开应用或切回前台时自动检查登录状态与考试安排，减少重复输入验证码",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          Switch(
            checked = state.jwxsKeepAliveEnabled,
            onCheckedChange = onToggleKeepAlive,
          )
        }
      }
    }

    // 3. Evaluation Alert & Course Selection Read-only Summary (P2)
    if (academic.evaluationStatus.hasPending || academic.selections.isNotEmpty()) {
      item {
        TguBentoCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = if (academic.evaluationStatus.hasPending) Icons.AutoMirrored.Rounded.FactCheck else Icons.Rounded.TaskAlt,
                contentDescription = null,
                tint = if (academic.evaluationStatus.hasPending) MaterialTheme.colorScheme.tertiary else semantic.success,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("选课与评教提醒", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
            TguStatusPill(
              label = if (academic.evaluationStatus.hasPending) "待评 ${academic.evaluationStatus.pendingCount} 门" else "评教正常",
              dotColor = if (academic.evaluationStatus.hasPending) MaterialTheme.colorScheme.tertiary else semantic.success,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          if (academic.evaluationStatus.hasPending) {
            Text(
              text = "待评课程：${academic.evaluationStatus.pendingCourseNames.take(4).joinToString("、")}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (academic.selections.isNotEmpty()) {
            val totalSelCredits = academic.selections.sumOf { it.credit }
            Text(
              text = "本学期已选 ${academic.selections.size} 门课程（共 ${"%.1f".format(totalSelCredits)} 学分），仅供核对，选退课请前往教务官网。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // 4. Segmented Exam Center (JWXS Official Exams | Chaoxing Exams & Notices)
    item {
      val pillLabel = when (selectedExamSource) {
        ExamCenterSourceTab.JWXS -> when {
          jwxsExams.upcoming.isNotEmpty() -> "教务官方 · ${jwxsExams.upcoming.size} 场待考"
          jwxsExams.ended.isNotEmpty() -> "教务官方 · ${jwxsExams.ended.size} 场已结束"
          else -> "教务官方 · 暂无"
        }
        ExamCenterSourceTab.CHAOXING -> when {
          chaoxingExams.upcoming.isNotEmpty() -> "学习通 · ${chaoxingExams.upcoming.size} 项待考"
          chaoxingExams.ended.isNotEmpty() -> "学习通 · ${chaoxingExams.ended.size} 项已结束"
          else -> "学习通 · 暂无"
        }
      }
      val pillDotColor = when (selectedExamSource) {
        ExamCenterSourceTab.JWXS -> if (jwxsExams.upcoming.isNotEmpty()) semantic.success else MaterialTheme.colorScheme.outline
        ExamCenterSourceTab.CHAOXING -> if (chaoxingExams.upcoming.isNotEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
      }
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.EventNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "考试中心",
              style = MaterialTheme.typography.titleMedium,
            )
          }
          TguStatusPill(
            label = pillLabel,
            dotColor = pillDotColor,
          )
        }
        ExamSourceSegmentedBar(
          selected = selectedExamSource,
          jwxsCount = jwxsExams.totalCount,
          chaoxingCount = chaoxingExams.totalCount,
          onSelect = { tab ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectedExamSource = tab
          },
        )
      }
    }

    if (activePartitions.totalCount == 0) {
      item {
        TguBentoCard(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(48.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.EventNote, contentDescription = null, modifier = Modifier.size(24.dp))
              }
            }
            Text(
              text = if (selectedExamSource == ExamCenterSourceTab.JWXS) {
                "当前暂无教务官方考试安排。若学校已发布考试时间轴，点击下方同步教务即可自动识别考场与倒计时。"
              } else {
                "当前暂无学习通线上考试或课程考试通知。学习通相关通知将归档在此，与教务正式考试分开展示。"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            if (selectedExamSource == ExamCenterSourceTab.JWXS) {
              FilledTonalButton(
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onTriggerSync()
                },
                enabled = !state.jwxsLoading,
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(if (state.jwxsLoading) "正在同步教务考试…" else "同步教务考试安排")
              }
            }
          }
        }
      }
    } else {
      items(activePartitions.upcoming, key = { it.id }) { exam ->
        ExamCenterCard(
          exam = exam,
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            inspectedExam = exam
          },
        )
      }

      if (activePartitions.ended.isNotEmpty()) {
        val autoShowEnded = activePartitions.upcoming.isEmpty()
        val expanded = autoShowEnded || showEndedActive
        item(key = "ended_toggle_${selectedExamSource.name}") {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable(enabled = !autoShowEnded) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (selectedExamSource == ExamCenterSourceTab.JWXS) {
                  showEndedJwxsExams = !showEndedJwxsExams
                } else {
                  showEndedChaoxingExams = !showEndedChaoxingExams
                }
              },
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (autoShowEnded) {
                  "近期暂无待考 · 已结束记录（${activePartitions.ended.size}）"
                } else {
                  "已结束（${activePartitions.ended.size}）"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (!autoShowEnded) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
        }
        if (expanded) {
          items(activePartitions.ended, key = { it.id }) { exam ->
            ExamCenterCard(
              exam = exam,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                inspectedExam = exam
              },
            )
          }
        }
      }
    }
  }

  inspectedExam?.let { exam ->
    ExamDetailBottomSheet(
      exam = exam,
      onDismiss = { inspectedExam = null },
      onJumpToTimetable = onJumpToTimetable,
      onOpenChaoxingUrl = onOpenChaoxingUrl,
    )
  }
}

@Composable
private fun ExamSourceSegmentedBar(
  selected: ExamCenterSourceTab,
  jwxsCount: Int,
  chaoxingCount: Int,
  onSelect: (ExamCenterSourceTab) -> Unit,
) {
  val tier = LocalTguPerformanceTier.current
  val selectedIdx = if (selected == ExamCenterSourceTab.JWXS) 0 else 1
  val motionSpec = remember(tier) {
    if (tier == VisualPerformanceTier.LITE) tween<Float>(durationMillis = 1) else TguMotion.spatialSnappy()
  }
  val animIndex = animateFloatAsState(targetValue = selectedIdx.toFloat(), animationSpec = motionSpec, label = "exam_source_seg")
  val indicatorColor = if (selected == ExamCenterSourceTab.JWXS) {
    MaterialTheme.colorScheme.primary
  } else {
    MaterialTheme.colorScheme.tertiary
  }
  val gap = 3.dp

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .padding(3.dp)
        .height(36.dp)
        .drawBehind {
          val gapPx = gap.toPx()
          val segW = ((size.width - gapPx) / 2f).coerceAtLeast(0f)
          val leftPx = (segW + gapPx) * animIndex.value
          val radiusPx = 11.dp.toPx()
          drawRoundRect(
            color = indicatorColor,
            topLeft = Offset(leftPx, 0f),
            size = Size(segW, size.height),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
          )
        },
    ) {
      Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val tabs = listOf(
          Triple(ExamCenterSourceTab.JWXS, if (jwxsCount > 0) "教务考试（$jwxsCount）" else "教务考试", MaterialTheme.colorScheme.onPrimary),
          Triple(ExamCenterSourceTab.CHAOXING, if (chaoxingCount > 0) "学习通考试（$chaoxingCount）" else "学习通考试", MaterialTheme.colorScheme.onTertiary),
        )
        tabs.forEach { (tab, label, activeTextColor) ->
          val isSelected = tab == selected
          val textColor by animateColorAsState(
            targetValue = if (isSelected) activeTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
            animationSpec = if (tier == VisualPerformanceTier.LITE) tween(durationMillis = 1) else TguMotion.effectsFast(),
            label = "exam_tab_txt_${tab.name}",
          )
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
              .clip(RoundedCornerShape(11.dp))
              .clickable { if (!isSelected) onSelect(tab) },
          ) {
            Text(
              text = label,
              style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
              ),
              color = textColor,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ExamCenterCard(
  exam: ExamCardItem,
  onClick: () -> Unit,
) {
  val accentColor = when {
    exam.isEnded -> MaterialTheme.colorScheme.outline
    exam.isChaoxing -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.primary
  }
  TguBentoCard(
    containerColor = if (exam.isEnded) {
      MaterialTheme.colorScheme.surfaceContainerLow
    } else {
      MaterialTheme.colorScheme.surfaceContainerLowest
    },
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min),
    ) {
      Box(
        modifier = Modifier
          .width(4.dp)
          .fillMaxHeight()
          .clip(CircleShape)
          .background(accentColor),
      )
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = exam.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (exam.isEnded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TguStatusPill(
              label = exam.countdownText ?: exam.sourceLabel,
              dotColor = accentColor,
            )
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = "查看考务详情",
              tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
              modifier = Modifier.size(18.dp),
            )
          }
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = if (exam.isEnded) MaterialTheme.colorScheme.onSurfaceVariant else accentColor,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = exam.timeText.ifBlank { "时间待定" },
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (exam.isEnded) MaterialTheme.colorScheme.onSurfaceVariant else accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        val venueParts = if (exam.isChaoxing) {
          listOf(exam.sourceLabel, exam.placeText).filter { it.isNotBlank() }
        } else {
          listOfNotNull(
            exam.placeText.takeIf { it.isNotBlank() },
            exam.seatText.takeIf { it.isNotBlank() }?.let { "座位 $it" },
            exam.batchLabel.takeIf { it.isNotBlank() && exam.placeText.isBlank() },
          )
        }
        val metaLine = venueParts.joinToString(" · ")
        if (metaLine.isNotBlank()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector = if (exam.isChaoxing) Icons.Rounded.Info else Icons.Rounded.LocationOn,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = metaLine,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        if (!exam.isChaoxing && exam.examNotice.isNotBlank()) {
          Text(
            text = "提示：${exam.examNotice}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamDetailBottomSheet(
  exam: ExamCardItem,
  onDismiss: () -> Unit,
  onJumpToTimetable: () -> Unit,
  onOpenChaoxingUrl: (String?) -> Unit,
) {
  TguModalBottomSheet(
    onDismissRequest = onDismiss,
    heightMode = TguSheetHeightMode.COMPACT_CONTENT,
  ) {
    val dismissSheet = LocalTguSheetDismiss.current ?: onDismiss
    val context = LocalContext.current
    val view = LocalView.current
    var copied by remember(exam.id) { mutableStateOf(false) }
    val accentColor = when {
      exam.isEnded -> MaterialTheme.colorScheme.outline
      exam.isChaoxing -> MaterialTheme.colorScheme.tertiary
      else -> MaterialTheme.colorScheme.primary
    }

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Sheet header row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = if (exam.isChaoxing) "学习通考务详情" else "教务考务详情",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        IconButton(onClick = dismissSheet, modifier = Modifier.size(32.dp)) {
          Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      // Hero summary card
      TguBentoCard(
        containerColor = if (exam.isChaoxing) {
          MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)
        } else {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        },
        contentPadding = 16.dp,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = exam.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            TguStatusPill(label = exam.sourceLabel, dotColor = accentColor)
            if (exam.batchLabel.isNotBlank()) {
              TguStatusPill(label = exam.batchLabel, dotColor = MaterialTheme.colorScheme.secondary)
            }
            if (!exam.countdownText.isNullOrBlank()) {
              TguStatusPill(label = exam.countdownText, dotColor = accentColor)
            }
            if (exam.courseCode.isNotBlank()) {
              TguStatusPill(label = exam.courseCode, dotColor = MaterialTheme.colorScheme.outline)
            }
          }
        }
      }

      // Detailed structured fields
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentPadding = 16.dp,
      ) {
        if (!exam.isChaoxing) {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExamDetailFieldRow(
              icon = Icons.Rounded.Schedule,
              label = "考试时间",
              value = exam.rawTimeText.ifBlank { exam.timeText.ifBlank { "暂未公布" } },
              emphasize = !exam.isEnded,
              accentColor = accentColor,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ExamDetailFieldRow(
              icon = Icons.Rounded.LocationOn,
              label = "考场地点",
              value = exam.placeText.ifBlank { "暂未公布" },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ExamDetailFieldRow(
              icon = Icons.Rounded.EventSeat,
              label = "座位号",
              value = exam.seatText.ifBlank { "暂未分配" },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ExamDetailFieldRow(
              icon = Icons.Rounded.ConfirmationNumber,
              label = "准考证号",
              value = exam.admissionTicket.ifBlank { "暂未公布" },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ExamDetailFieldRow(
              icon = Icons.Rounded.Info,
              label = "考试提示信息",
              value = exam.examNotice.ifBlank { "无特殊提示，请提前 15 分钟携带有效证件入场" },
              emphasize = exam.examNotice.isNotBlank(),
              accentColor = MaterialTheme.colorScheme.tertiary,
            )
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (exam.courseMeta.isNotBlank()) {
              ExamDetailFieldRow(
                icon = Icons.Rounded.School,
                label = "所属课程",
                value = exam.courseMeta,
              )
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            ExamDetailFieldRow(
              icon = Icons.Rounded.Schedule,
              label = if (exam.sourceLabel == "线上考试") "截止时间" else "考试时间",
              value = exam.rawTimeText.ifBlank { exam.timeText.ifBlank { "详见通知正文" } },
              emphasize = !exam.isEnded,
              accentColor = accentColor,
            )
            if (exam.placeText.isNotBlank()) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
              ExamDetailFieldRow(
                icon = Icons.Rounded.LocationOn,
                label = "考场 / 地点",
                value = exam.placeText,
              )
            }
            if (exam.publishedAt.isNotBlank()) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
              ExamDetailFieldRow(
                icon = Icons.Rounded.Badge,
                label = "发布时间",
                value = exam.publishedAt,
              )
            }
            if (exam.detailBody.isNotBlank()) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                  text = "通知全文",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                  Text(
                    text = exam.detailBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
        }
      }

      // Action buttons
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        FilledTonalButton(
          onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val copyText = buildExamCopySummary(exam)
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Exam Info", copyText))
            copied = true
          },
          shape = RoundedCornerShape(16.dp),
          contentPadding = PaddingValues(vertical = 12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(if (copied) "已复制" else "复制信息", fontWeight = FontWeight.SemiBold)
        }
        if (!exam.isChaoxing) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              dismissSheet()
              onJumpToTimetable()
            },
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("查看课表", fontWeight = FontWeight.SemiBold)
          }
        } else {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              dismissSheet()
              onOpenChaoxingUrl(exam.detailUrl.takeIf { it.isNotBlank() })
            },
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("前往学习通", fontWeight = FontWeight.SemiBold)
          }
        }
      }
      Spacer(modifier = Modifier.height(10.dp))
    }
  }
}

@Composable
private fun ExamDetailFieldRow(
  icon: ImageVector,
  label: String,
  value: String,
  emphasize: Boolean = false,
  accentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = if (emphasize) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier
        .padding(top = 2.dp)
        .size(18.dp),
    )
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium.copy(
          fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
        ),
        color = if (emphasize) accentColor else MaterialTheme.colorScheme.onSurface,
      )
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
