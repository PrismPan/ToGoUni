package com.togouni.app.timetable

import android.view.HapticFeedbackConstants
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.charts.TguMochiBarChart
import com.togouni.core.designsystem.charts.TguMochiLineChart
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import androidx.compose.ui.draw.rotate
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsGradeItem
import com.togouni.core.model.protocol.JwxsScheduleParser
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure Mochi JWXS Grades & GPA Analytics tab:
 * - Term GPA & weighted average trend chart ([TguMochiLineChart])
 * - Score distribution bar chart ([TguMochiBarChart])
 * - Term & course property filters
 * - Interactive client-side GPA simulator with [MochiSlider] & [MochiSwitch]
 * - Expandable course score details
 */
@Composable
fun JwxsGradesSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onSyncExpansion: () -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  val view = LocalView.current
  val grades = remember(state.jwxsAcademic.grades) {
    JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(state.jwxsAcademic.grades)
  }
  val isLoading = state.jwxsAcademic.expansionLoading || state.jwxsLoading

  var trendMode by remember { mutableIntStateOf(0) } // 0 = GPA, 1 = 加权均分
  var selectedTerm by remember { mutableStateOf("") }
  var propertyFilter by remember { mutableIntStateOf(0) } // 0 = 全部, 1 = 必修, 2 = 选修
  var simulatorExpanded by remember { mutableStateOf(false) }
  var excludeElectives by remember { mutableStateOf(false) }
  val excludedIds = remember { mutableStateMapOf<String, Boolean>() }
  val scoreOverrides = remember { mutableStateMapOf<String, Double>() }
  var expandedGradeId by remember { mutableStateOf<String?>(null) }

  val termOptions = remember(grades) {
    grades
      .map { it.termCode.ifBlank { it.displayTermLabel } to it.displayTermLabel }
      .filter { it.first.isNotBlank() || it.second.isNotBlank() }
      .distinctBy { it.first }
      .sortedByDescending { it.first }
  }

  val filteredGrades = remember(grades, selectedTerm, propertyFilter) {
    grades.filter { g ->
      val key = g.termCode.ifBlank { g.displayTermLabel }
      val matchTerm = selectedTerm.isBlank() || key == selectedTerm
      val matchProp = when (propertyFilter) {
        1 -> g.courseProperty.contains("必修")
        2 -> g.courseProperty.contains("选修") || g.courseProperty.contains("任选")
        else -> true
      }
      matchTerm && matchProp
    }
  }
  val unpublishedCount = remember(grades) { grades.count { !it.hasPublishedScore } }
  val publishedFilteredCount = remember(filteredGrades) { filteredGrades.count { it.hasPublishedScore } }

  val termTrends = remember(grades) { JwxsAcademicAnalyzer.computeTermGpaTrends(grades) }
  val scoreBuckets = remember(filteredGrades) { JwxsAcademicAnalyzer.computeScoreDistribution(filteredGrades) }

  val effectiveExcludedIds = remember(
    grades,
    excludeElectives,
    excludedIds.keys.toList(),
    excludedIds.values.toList(),
  ) {
    buildSet {
      excludedIds.forEach { (id, excluded) -> if (excluded) add(id) }
      if (excludeElectives) {
        grades.filter { it.courseProperty.contains("选修") || it.courseProperty.contains("任选") }
          .forEach { add(it.id) }
      }
    }
  }

  val simResult = remember(
    grades,
    effectiveExcludedIds,
    scoreOverrides.entries.toList(),
  ) {
    JwxsAcademicAnalyzer.simulateGpa(
      grades = grades,
      excludedIds = effectiveExcludedIds,
      scoreOverrides = scoreOverrides.toMap(),
    )
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    if (grades.isEmpty()) {
      item {
        TguMochiEmptyState(
          title = "尚未同步成绩明细",
          message = state.jwxsAcademic.expansionError?.takeIf { it.isNotBlank() }
            ?: "同步教务扩展数据后，将自动缓存历年及本学期成绩，生成学期 GPA 走势并支持本地模拟。",
          iconName = TguIconNames.TREND,
          actionLabel = if (isLoading) "同步成绩中…" else "同步成绩与培养方案",
          onAction = if (!isLoading) onSyncExpansion else null,
        )
      }
      return@LazyColumn
    }

    // 1. Unboxed Mochi GPA Hero Stage
    item(key = "grades_hero") {
      val displayGpa = if (simulatorExpanded) simResult.weightedGpa else (state.gpaSummary?.gpa ?: simResult.baselineGpa)
      val displayAvg = simResult.weightedAvgScore
      val pendingSuffix = if (unpublishedCount > 0) " · ${unpublishedCount} 门待出分" else ""
      val deltaMeta = if (simulatorExpanded && abs(simResult.deltaGpa) >= 0.0005) {
        val sign = if (simResult.deltaGpa > 0) "+" else ""
        "模拟变化 $sign${"%.3f".format(simResult.deltaGpa)} · 基准 ${"%.3f".format(simResult.baselineGpa)}"
      } else {
        "统计 ${simResult.includedCourses} 门（${"%.1f".format(simResult.totalCredits)} 学分）$pendingSuffix"
      }
      val heroEyebrow = if (simulatorExpanded) {
        "GPA 模拟测算（仅本地）"
      } else {
        state.gpaSummary?.let { JwxsScheduleParser.sanitizeGpaName(it.gpaName) } ?: "加权学业总览"
      }

      TguMochiHeroStage(
        eyebrow = heroEyebrow,
        eyebrowTone = if (simulatorExpanded) TguMochiTone.PRIMARY else TguMochiTone.NEUTRAL,
        headline = "%.3f".format(displayGpa),
        subtitle = "加权均分 ${"%.1f".format(displayAvg)}",
        meta = deltaMeta,
        actions = {
          MochiButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              simulatorExpanded = !simulatorExpanded
            },
            style = if (simulatorExpanded) MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
          ) {
            Text(if (simulatorExpanded) "收起 GPA 模拟" else "开启 GPA 模拟", maxLines = 1, softWrap = false)
          }
        },
      )
    }

    item(key = "grades_simulator_controls") {
      TguMochiExpandable(
        visible = simulatorExpanded,
        label = "grades_simulator_panel",
      ) {
        TguMochiListSection(
          header = "模拟条件",
          footer = "点击下方任意课程展开后，可单独拖动模拟分数或将其从测算中剔除。",
        ) {
          TguMochiListRow(
            title = "排除全部选修课测算",
            trailing = {
              MochiSwitch(checked = excludeElectives, onCheckedChange = { excludeElectives = it })
            },
          )
          TguMochiExpandable(
            visible = excludeElectives || excludedIds.isNotEmpty() || scoreOverrides.isNotEmpty(),
            label = "grades_simulator_reset",
          ) {
            TguMochiListRow(
              title = "重置模拟条件",
              destructive = true,
              onClick = {
                excludeElectives = false
                excludedIds.clear()
                scoreOverrides.clear()
              },
            )
          }
        }
      }
    }

    // 2. Term GPA / Weighted Average Trend Chart
    if (termTrends.isNotEmpty()) {
      item(key = "grades_trend") {
        TguMochiListSection(header = "学期走势") {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            MochiSegmentedControl(
              selectedIndex = trendMode,
              onSelect = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                trendMode = it
              },
              items = persistentListOf("GPA 走势", "加权均分"),
              modifier = Modifier.fillMaxWidth(),
            )
            TguMochiSegmentContent(
              targetState = trendMode,
              direction = if (trendMode == 1) 1 else -1,
              label = "grades_trend_chart",
            ) { mode ->
              val points = remember(termTrends, mode) {
                termTrends.map { pt ->
                  MochiChartPoint(
                    label = pt.termLabel,
                    value = if (mode == 0) pt.weightedGpa.toFloat() else pt.weightedAvgScore.toFloat(),
                  )
                }.toImmutableList()
              }
              TguMochiLineChart(
                points = points,
                color = if (mode == 0) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.tertiary,
                includeZero = false,
                valueFormatter = { v -> if (mode == 0) "%.2f".format(v) else "%.1f".format(v) },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(180.dp),
              )
            }
          }
        }
      }
    }

    // 3. Score Distribution Bar Chart
    if (scoreBuckets.any { it.count > 0 }) {
      item(key = "grades_distribution") {
        val barPoints = remember(scoreBuckets) {
          scoreBuckets.map { bucket ->
            MochiChartPoint(label = bucket.label, value = bucket.count.toFloat())
          }.toImmutableList()
        }
        TguMochiListSection(header = "成绩分布（${publishedFilteredCount} 门已出分）") {
          Box(modifier = Modifier.padding(16.dp)) {
            TguMochiBarChart(
              points = barPoints,
              color = MochiTheme.colorScheme.primary,
              valueFormatter = { "${it.roundToInt()} 门" },
              modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            )
          }
        }
      }
    }

    // 4. Filter Chips (Term & Property)
    item(key = "grades_filters") {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val termRowState = rememberLazyListState()
        LazyRow(
          state = termRowState,
          modifier = Modifier
            .fillMaxWidth()
            .mochiScrollFadeMask(termRowState, extent = 16.dp, vertical = false),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          item {
            MochiChip(
              label = "全部学期 (${grades.size})",
              selected = selectedTerm.isBlank(),
              onClick = { selectedTerm = "" },
            )
          }
          items(termOptions, key = { it.first }) { (code, label) ->
            MochiChip(
              label = label,
              selected = selectedTerm == code,
              onClick = { selectedTerm = if (selectedTerm == code) "" else code },
            )
          }
        }
        MochiSegmentedControl(
          selectedIndex = propertyFilter,
          onSelect = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            propertyFilter = it
          },
          items = persistentListOf("全部性质", "必修课", "选修课"),
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }

    // 5. Grouped Mochi Grade List
    item(key = "grades_list") {
      TguMochiSegmentContent(
        targetState = propertyFilter to selectedTerm,
        directionProvider = { from, to -> to.first.compareTo(from.first) },
        label = "grades_filter_stage",
      ) { (activeProp, activeTerm) ->
        val activeGrades = remember(grades, activeTerm, activeProp) {
          grades.filter { g ->
            val key = g.termCode.ifBlank { g.displayTermLabel }
            val matchTerm = activeTerm.isBlank() || key == activeTerm
            val matchProp = when (activeProp) {
              1 -> g.courseProperty.contains("必修")
              2 -> g.courseProperty.contains("选修") || g.courseProperty.contains("任选")
              else -> true
            }
            matchTerm && matchProp
          }
        }
        TguMochiListSection(header = "成绩明细（${activeGrades.size} 门）") {
          activeGrades.forEach { grade ->
            GradeDetailRow(
              grade = grade,
              expanded = expandedGradeId == grade.id,
              simulatorMode = simulatorExpanded,
              isExcluded = grade.id in effectiveExcludedIds,
              overrideScore = scoreOverrides[grade.id],
              onToggleExpand = {
                expandedGradeId = if (expandedGradeId == grade.id) null else grade.id
              },
              onToggleExclude = { excluded ->
                if (excluded) excludedIds[grade.id] = true else excludedIds.remove(grade.id)
              },
              onOverrideScore = { newScore ->
                if (newScore == null) scoreOverrides.remove(grade.id) else scoreOverrides[grade.id] = newScore
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun GradeDetailRow(
  grade: JwxsGradeItem,
  expanded: Boolean,
  simulatorMode: Boolean,
  isExcluded: Boolean,
  overrideScore: Double?,
  onToggleExpand: () -> Unit,
  onToggleExclude: (Boolean) -> Unit,
  onOverrideScore: (Double?) -> Unit,
) {
  val isUnpublished = !grade.hasPublishedScore && overrideScore == null
  val effectiveScore = overrideScore ?: JwxsAcademicAnalyzer.effectiveScore(grade)
  val effectiveGpa = overrideScore?.let { JwxsAcademicAnalyzer.scoreToStandardGpa(it) }
    ?: JwxsAcademicAnalyzer.effectiveGpa(grade)

  val scoreText = overrideScore?.let { "${"%.0f".format(it)}*" }
    ?: if (isUnpublished) "待出分" else grade.scoreText.ifBlank { effectiveScore?.let { "%.1f".format(it) } ?: "--" }
  val meta = listOfNotNull(
    grade.displayTermLabel.takeIf { it.isNotBlank() },
    grade.courseProperty.takeIf { it.isNotBlank() },
    grade.credit.takeIf { it > 0.0 }?.let { "${"%.1f".format(it)} 学分" },
    if (!isUnpublished) effectiveGpa?.let { "GPA ${"%.2f".format(it)}" } else null,
  ).joinToString(" · ")

  val badgeTone = when {
    isExcluded -> TguMochiTone.NEUTRAL
    grade.isRetake || (!grade.isPassed && !isUnpublished) -> TguMochiTone.ERROR
    else -> null
  }
  val badgeLabel = when {
    isExcluded -> "已剔除"
    grade.isRetake -> "重修"
    !grade.isPassed && !isUnpublished -> "未通过"
    else -> null
  }

  val chevronRotation = rememberTguChevronRotation(expanded)
  Column(modifier = Modifier.fillMaxWidth()) {
    TguMochiListRow(
      title = grade.courseName,
      subtitle = meta.ifBlank { null },
      titleTrailing = if (badgeLabel != null && badgeTone != null) {
        { TguMochiStatusChip(text = badgeLabel, tone = badgeTone) }
      } else {
        null
      },
      value = scoreText,
      enabled = !isExcluded,
      trailing = {
        TguIcon(
          name = TguIconNames.CHEVRON_DOWN,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 16.dp,
          modifier = Modifier.rotate(chevronRotation),
        )
      },
      onClick = onToggleExpand,
    )

    TguMochiExpandable(
      visible = expanded,
      label = "grade_detail_${grade.id}",
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        val details = listOfNotNull(
          grade.courseCode.takeIf { it.isNotBlank() }?.let { "课程号 $it" },
          grade.regularScoreText.takeIf { it.isNotBlank() }?.let { "平时 $it" },
          grade.finalScoreText.takeIf { it.isNotBlank() }?.let { "期末 $it" },
          grade.examType.takeIf { it.isNotBlank() }?.let { "考核 $it" },
          grade.examTime.takeIf { it.isNotBlank() }?.let { "时间 $it" },
        ).joinToString(" · ")
        if (details.isNotBlank()) {
          Text(
            text = details,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (simulatorMode) {
          MochiHorizontalDivider()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "纳入 GPA 模拟",
              style = MochiTheme.textStyles.subhead,
              color = MochiTheme.colorScheme.onSurface,
            )
            MochiSwitch(checked = !isExcluded, onCheckedChange = { included -> onToggleExclude(!included) })
          }
          val sliderVal = (overrideScore ?: effectiveScore ?: 80.0).coerceIn(50.0, 100.0).toFloat()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "模拟成绩：${sliderVal.roundToInt()} 分（GPA ${"%.1f".format(JwxsAcademicAnalyzer.scoreToStandardGpa(sliderVal.toDouble()))}）",
              style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"),
              color = MochiTheme.colorScheme.primary,
            )
            if (overrideScore != null) {
              MochiButton(
                onClick = { onOverrideScore(null) },
                style = MochiButtonStyle.Text,
              ) {
                Text("还原")
              }
            }
          }
          MochiSlider(
            value = sliderVal,
            onValueChange = { onOverrideScore(it.roundToInt().toDouble()) },
            valueRange = 50f..100f,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }
  }
}
