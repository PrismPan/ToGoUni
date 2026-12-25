package com.togouni.app.timetable

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.charts.TguBarChart
import com.togouni.core.designsystem.charts.TguBarEntry
import com.togouni.core.designsystem.charts.TguChartPoint
import com.togouni.core.designsystem.charts.TguLineTrendChart
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsGradeItem
import kotlin.math.roundToInt

/**
 * V1.5 JWXS Grades & GPA Analytics tab:
 * - Term GPA & weighted average trend chart
 * - Score distribution bar chart
 * - Term & course property filters
 * - Interactive client-side GPA simulator
 * - Expandable course score details
 */
@Composable
fun JwxsGradesSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onSyncExpansion: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val view = LocalView.current
  val grades = remember(state.jwxsAcademic.grades) {
    JwxsAcademicAnalyzer.deduplicateAndNormalizeGrades(state.jwxsAcademic.grades)
  }
  val isLoading = state.jwxsAcademic.expansionLoading || state.jwxsLoading

  var trendMode by remember { mutableIntStateOf(0) } // 0 = GPA, 1 = 加权均分
  var selectedTerm by remember { mutableStateOf("") } // "" = all terms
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
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (grades.isEmpty()) {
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
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
              contentColor = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(52.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoGraph, contentDescription = null, modifier = Modifier.size(26.dp))
              }
            }
            Text(
              text = "尚未同步成绩明细",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = "同步教务扩展数据后，将自动缓存历年及本学期成绩，生成学期 GPA 走势图、成绩分布并支持本地 GPA 模拟。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            state.jwxsAcademic.expansionError?.takeIf { it.isNotBlank() }?.let { err ->
              Text(text = err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            Button(
              onClick = onSyncExpansion,
              enabled = !isLoading,
              shape = RoundedCornerShape(16.dp),
              contentPadding = PaddingValues(vertical = 12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(6.dp))
                Text("同步成绩中…", fontWeight = FontWeight.SemiBold)
              } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("同步成绩与培养方案", fontWeight = FontWeight.SemiBold)
              }
            }
          }
        }
      }
      return@LazyColumn
    }

    // 1. Overall GPA & Average Hero + Simulator Toggle
    item {
      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
              text = if (simulatorExpanded) "GPA 模拟结果（仅本地测算）" else "加权学业总览",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
            val displayGpa = if (simulatorExpanded) simResult.weightedGpa else (state.gpaSummary?.gpa ?: simResult.baselineGpa)
            val displayAvg = simResult.weightedAvgScore
            Row(
              verticalAlignment = Alignment.Bottom,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "%.3f".format(displayGpa),
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
              )
              if (simulatorExpanded && kotlin.math.abs(simResult.deltaGpa) >= 0.0005) {
                val sign = if (simResult.deltaGpa > 0) "+" else ""
                TguStatusPill(
                  label = "$sign${"%.3f".format(simResult.deltaGpa)}",
                  dotColor = if (simResult.deltaGpa >= 0) semantic.success else MaterialTheme.colorScheme.error,
                )
              }
            }
            val pendingSuffix = if (unpublishedCount > 0) " · $unpublishedCount 门待出分" else ""
            Text(
              text = "加权均分 ${"%.1f".format(displayAvg)} · 统计 ${simResult.includedCourses} 门 · ${"%.1f".format(simResult.totalCredits)} 学分$pendingSuffix",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              simulatorExpanded = !simulatorExpanded
            },
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(if (simulatorExpanded) "收起模拟" else "GPA 模拟", maxLines = 1, softWrap = false)
          }
        }

        if (simulatorExpanded) {
          Spacer(modifier = Modifier.height(10.dp))
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("排除全部选修课测算", style = MaterialTheme.typography.labelLarge)
                  Text(
                    "展开下方任意课程可单独调整模拟分数或剔除该课",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Switch(checked = excludeElectives, onCheckedChange = { excludeElectives = it })
              }
              if (excludeElectives || excludedIds.isNotEmpty() || scoreOverrides.isNotEmpty()) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.End,
                ) {
                  TextButton(
                    onClick = {
                      excludeElectives = false
                      excludedIds.clear()
                      scoreOverrides.clear()
                    },
                  ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("重置模拟条件")
                  }
                }
              }
            }
          }
        }
      }
    }

    // 2. Term GPA / Weighted Average Trend Chart
    if (termTrends.isNotEmpty()) {
      item {
        TguBentoCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(Icons.Rounded.AutoGraph, contentDescription = null, modifier = Modifier.size(18.dp))
                }
              }
              Text("学期走势", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
            val trendPos = animateFloatAsState(
              targetValue = trendMode.toFloat(),
              animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
              label = "jwxsTrendMode",
            )
            val trendPillColor = MaterialTheme.colorScheme.primary
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
              Row(
                modifier = Modifier
                  .padding(3.dp)
                  .drawBehind {
                    val segW = size.width / 2f
                    drawRoundRect(
                      color = trendPillColor,
                      topLeft = Offset(trendPos.value * segW, 0f),
                      size = Size(segW, size.height),
                      cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    )
                  },
              ) {
                listOf("GPA", "均分").forEachIndexed { idx, label ->
                  val selected = trendMode == idx
                  Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                      .width(54.dp)
                      .clip(CircleShape)
                      .clickable {
                        if (trendMode != idx) {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          trendMode = idx
                        }
                      }
                      .padding(vertical = 6.dp),
                  ) {
                    Text(
                      text = label,
                      style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                      ),
                      color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          val points = remember(termTrends, trendMode) {
            termTrends.map { pt ->
              if (trendMode == 0) {
                TguChartPoint(
                  label = pt.termLabel,
                  value = pt.weightedGpa.toFloat(),
                  valueText = "GPA ${"%.2f".format(pt.weightedGpa)}",
                )
              } else {
                TguChartPoint(
                  label = pt.termLabel,
                  value = pt.weightedAvgScore.toFloat(),
                  valueText = "${"%.1f".format(pt.weightedAvgScore)} 分",
                )
              }
            }
          }
          TguLineTrendChart(
            points = points,
            lineColor = if (trendMode == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            includeZero = false,
            valueFormatter = { v -> if (trendMode == 0) "%.2f".format(v) else "%.1f".format(v) },
          )
        }
      }
    }

    // 3. Score Distribution Bar Chart
    if (scoreBuckets.any { it.count > 0 }) {
      item {
        val barEntries = scoreBuckets.mapIndexed { idx, bucket ->
          val barColor = when (idx) {
            0 -> MaterialTheme.colorScheme.error
            1 -> MaterialTheme.colorScheme.outline
            2 -> MaterialTheme.colorScheme.secondary
            3 -> MaterialTheme.colorScheme.primary
            else -> semantic.success
          }
          TguBarEntry(
            label = bucket.label,
            value = bucket.count.toFloat(),
            valueText = "${bucket.count} 门",
            color = barColor,
          )
        }
        TguBentoCard {
          Text(
            text = "成绩分段分布（${publishedFilteredCount} 门已出分）",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          )
          Spacer(modifier = Modifier.height(8.dp))
          TguBarChart(
            entries = barEntries,
            valueFormatter = { "${it.roundToInt()} 门" },
          )
        }
      }
    }

    // 4. Filter Chips (Term & Property)
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          item {
            FilterChip(
              selected = selectedTerm.isBlank(),
              onClick = { selectedTerm = "" },
              label = { Text("全部学期 (${grades.size})") },
            )
          }
          items(termOptions, key = { it.first }) { (code, label) ->
            FilterChip(
              selected = selectedTerm == code,
              onClick = { selectedTerm = if (selectedTerm == code) "" else code },
              label = { Text(label) },
            )
          }
        }
        val propPos = animateFloatAsState(
          targetValue = propertyFilter.toFloat(),
          animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
          label = "jwxsGradePropFilter",
        )
        val propPillColor = MaterialTheme.colorScheme.primary
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(3.dp)
              .drawBehind {
                val segW = size.width / 3f
                drawRoundRect(
                  color = propPillColor,
                  topLeft = Offset(propPos.value * segW, 0f),
                  size = Size(segW, size.height),
                  cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
              },
          ) {
            listOf("全部性质", "必修课", "选修课").forEachIndexed { idx, label ->
              val selected = propertyFilter == idx
              Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                  .weight(1f)
                  .clip(CircleShape)
                  .clickable {
                    if (propertyFilter != idx) {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      propertyFilter = idx
                    }
                  }
                  .padding(vertical = 8.dp),
              ) {
                Text(
                  text = label,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                  ),
                  color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                )
              }
            }
          }
        }
      }
    }

    // 5. Grade List Cards (Expandable details + per-course simulator controls)
    items(filteredGrades, key = { it.id }) { grade ->
      GradeDetailCard(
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

@Composable
private fun GradeDetailCard(
  grade: JwxsGradeItem,
  expanded: Boolean,
  simulatorMode: Boolean,
  isExcluded: Boolean,
  overrideScore: Double?,
  onToggleExpand: () -> Unit,
  onToggleExclude: (Boolean) -> Unit,
  onOverrideScore: (Double?) -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val isUnpublished = !grade.hasPublishedScore && overrideScore == null
  val effectiveScore = overrideScore ?: JwxsAcademicAnalyzer.effectiveScore(grade)
  val effectiveGpa = overrideScore?.let { JwxsAcademicAnalyzer.scoreToStandardGpa(it) }
    ?: JwxsAcademicAnalyzer.effectiveGpa(grade)
  val scoreColor = when {
    isExcluded || isUnpublished -> MaterialTheme.colorScheme.outline
    !grade.isPassed && overrideScore == null -> MaterialTheme.colorScheme.error
    (effectiveScore ?: 0.0) >= 90.0 -> semantic.success
    (effectiveScore ?: 0.0) >= 80.0 -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurface
  }

  TguBentoCard(
    modifier = Modifier.clickable(onClick = onToggleExpand),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(IntrinsicSize.Min),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier
          .width(3.5.dp)
          .fillMaxHeight()
          .clip(CircleShape)
          .background(scoreColor),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = grade.courseName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (grade.isRetake) {
            TguStatusPill(label = "重修", dotColor = MaterialTheme.colorScheme.error)
          }
          if (isExcluded) {
            TguStatusPill(label = "已剔除", dotColor = MaterialTheme.colorScheme.outline)
          }
        }
        val meta = listOfNotNull(
          grade.displayTermLabel.takeIf { it.isNotBlank() },
          grade.courseProperty.takeIf { it.isNotBlank() },
          grade.credit.takeIf { it > 0.0 }?.let { "${"%.1f".format(it)} 学分" },
        ).joinToString(" · ")
        Text(
          text = meta,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.width(8.dp))
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = overrideScore?.let { "${"%.0f".format(it)}*" }
            ?: if (isUnpublished) "待出分" else grade.scoreText.ifBlank { effectiveScore?.let { "%.1f".format(it) } ?: "--" },
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = scoreColor,
        )
        if (isUnpublished) {
          Text(
            text = "尚未录入",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          effectiveGpa?.let { gpa ->
            Text(
              text = "绩点 ${"%.2f".format(gpa)}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      Spacer(modifier = Modifier.width(4.dp))
      Icon(
        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }

    if (expanded) {
      Spacer(modifier = Modifier.height(10.dp))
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
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (simulatorMode) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("纳入 GPA 模拟", style = MaterialTheme.typography.labelMedium)
          Switch(checked = !isExcluded, onCheckedChange = { included -> onToggleExclude(!included) })
        }
        val sliderVal = (overrideScore ?: effectiveScore ?: 80.0).coerceIn(50.0, 100.0).toFloat()
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "模拟成绩：${sliderVal.roundToInt()} 分（GPA ${"%.1f".format(JwxsAcademicAnalyzer.scoreToStandardGpa(sliderVal.toDouble()))}）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
          if (overrideScore != null) {
            TextButton(onClick = { onOverrideScore(null) }) { Text("还原") }
          }
        }
        Slider(
          value = sliderVal,
          onValueChange = { onOverrideScore(it.roundToInt().toDouble()) },
          valueRange = 50f..100f,
        )
      }
    }
  }
}
