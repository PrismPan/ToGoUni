package com.togouni.app.timetable

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.charts.TguMochiSectorChart
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsPlanModule
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

private data class PlanRootNode(
  val module: JwxsPlanModule,
  val descendants: List<JwxsPlanModule>,
)

/**
 * Pure Mochi JWXS Curriculum Plan Completion:
 * - Hero graduation progress sector chart + 3-column credit KPI strip
 * - 3-segment status filter (`全部 / 待补齐 / 已达标`) via [MochiSegmentedControl]
 * - Hierarchical `parentId` root -> descendant accordion cards
 */
@Composable
fun JwxsPlanSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onSyncExpansion: () -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  val view = LocalView.current
  val modules = state.jwxsAcademic.planModules
  val isLoading = state.jwxsAcademic.expansionLoading || state.jwxsLoading
  var statusFilter by remember { mutableIntStateOf(0) } // 0 = 全部, 1 = 待补齐, 2 = 已达标
  var expandedId by remember { mutableStateOf<String?>(null) }

  val rootNodes = remember(modules) { buildPlanRootNodes(modules) }
  val summaryModules = remember(rootNodes, modules) {
    rootNodes.map { it.module }.ifEmpty { modules }
  }
  val totalRequired = remember(summaryModules) { summaryModules.sumOf { it.requiredCredits.coerceAtLeast(0.0) } }
  val totalEarned = remember(summaryModules) { summaryModules.sumOf { it.earnedCredits.coerceAtLeast(0.0) } }
  val totalInProgress = remember(summaryModules) { summaryModules.sumOf { it.inProgressCredits.coerceAtLeast(0.0) } }
  val totalDeficit = (totalRequired - totalEarned).coerceAtLeast(0.0)

  val deficitCount = remember(rootNodes) { rootNodes.count { !isPlanModuleDone(it.module) } }
  val doneCount = remember(rootNodes) { rootNodes.count { isPlanModuleDone(it.module) } }

  val visibleNodes = remember(rootNodes, statusFilter) {
    when (statusFilter) {
      1 -> rootNodes.filter { !isPlanModuleDone(it.module) }
      2 -> rootNodes.filter { isPlanModuleDone(it.module) }
      else -> rootNodes
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    if (modules.isEmpty()) {
      item {
        TguMochiEmptyState(
          title = "尚未同步培养方案进度",
          message = state.jwxsAcademic.expansionError?.takeIf { it.isNotBlank() }
            ?: "同步后自动归类通识必修、专业必修、选修与实践环节学分，一目了然掌握毕业缺口。",
          iconName = TguIconNames.JWXS,
          actionLabel = if (isLoading) "同步培养方案中…" else "立即同步培养方案",
          onAction = if (!isLoading) onSyncExpansion else null,
        )
      }
      return@LazyColumn
    }

    // 1. Unboxed Mochi Graduation Progress Hero
    item(key = "plan_hero") {
      val allDone = totalRequired > 0.0 && totalDeficit <= 0.05
      val pct = if (totalRequired > 0.0) ((totalEarned / totalRequired) * 100.0).toInt().coerceIn(0, 100) else 0
      val progressFrac = if (totalRequired > 0.0) (totalEarned / totalRequired).toFloat().coerceIn(0f, 1f) else 0f
      val statusMeta = when {
        totalRequired <= 0.0 -> "共 ${rootNodes.size} 项主模块 · 待核对学分"
        allDone -> "共 ${rootNodes.size} 项主模块 · 全部达标"
        else -> "共 ${rootNodes.size} 项主模块 · 已达标 $doneCount 项 · 还差 ${"%.1f".format(totalDeficit)} 分"
      }

      TguMochiHeroStage(
        eyebrow = "培养方案总进度",
        eyebrowTone = if (allDone) TguMochiTone.SUCCESS else TguMochiTone.NEUTRAL,
        headline = "$pct%",
        subtitle = "已获 ${"%.1f".format(totalEarned)} / 应修 ${"%.1f".format(totalRequired)} 学分",
        meta = statusMeta,
        progress = progressFrac,
      )
    }

    // 2. Credit Composition Sector Chart Card
    item(key = "plan_composition") {
      val remainingGap = (totalDeficit - totalInProgress).coerceAtLeast(0.0)
      val sectorPoints = remember(totalEarned, totalInProgress, remainingGap) {
        buildList {
          if (totalEarned > 0.0) add(MochiChartPoint("已获学分", totalEarned.toFloat()))
          if (totalInProgress > 0.0) add(MochiChartPoint("在修学分", totalInProgress.toFloat()))
          if (remainingGap > 0.0) add(MochiChartPoint("待修缺口", remainingGap.toFloat()))
        }.toImmutableList()
      }
      val pct = if (totalRequired > 0.0) ((totalEarned / totalRequired) * 100.0).toInt().coerceIn(0, 100) else 0
      val allDoneKpi = totalRequired > 0.0 && totalDeficit <= 0.05

      TguMochiListSection(header = "学分构成") {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          if (sectorPoints.isNotEmpty()) {
            TguMochiSectorChart(
              points = sectorPoints,
              valueFormatter = { "${"%.1f".format(it)} 分" },
              modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
            ) { selectedIdx ->
              val title = selectedIdx?.let { sectorPoints.getOrNull(it)?.label } ?: "总完成度"
              val value = selectedIdx?.let { sectorPoints.getOrNull(it)?.value }?.let { "${"%.1f".format(it)} 分" }
                ?: "$pct%"
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                  text = title,
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = value,
                  style = MochiTheme.textStyles.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                  ),
                  color = MochiTheme.colorScheme.onSurface,
                )
              }
            }
          }

          MochiHorizontalDivider()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            PlanKpiTile(
              label = "已获学分",
              value = "%.1f".format(totalEarned),
              accent = MochiTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            PlanKpiTile(
              label = "应修总分",
              value = "%.1f".format(totalRequired),
              accent = MochiTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            PlanKpiTile(
              label = if (totalInProgress > 0.0 && allDoneKpi) "在修学分" else "待修缺口",
              value = "%.1f".format(if (totalInProgress > 0.0 && allDoneKpi) totalInProgress else totalDeficit),
              accent = if (allDoneKpi) semantic.success else MochiTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    // 3. 3-Segment Status Filter Bar
    item(key = "plan_filter") {
      MochiSegmentedControl(
        selectedIndex = statusFilter,
        onSelect = {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          statusFilter = it
        },
        items = persistentListOf(
          "全部 (${rootNodes.size})",
          "待补齐 ($deficitCount)",
          "已达标 ($doneCount)",
        ),
        modifier = Modifier.fillMaxWidth(),
      )
    }

    // 4. Hierarchical Root -> Child Module Section
    item(key = "plan_modules_stage") {
      TguMochiSegmentContent(
        targetState = statusFilter,
        directionProvider = { from, to -> to.compareTo(from) },
        label = "plan_status_filter",
      ) { filter ->
        val filteredNodes = remember(rootNodes, filter) {
          when (filter) {
            1 -> rootNodes.filter { !isPlanModuleDone(it.module) }
            2 -> rootNodes.filter { isPlanModuleDone(it.module) }
            else -> rootNodes
          }
        }
        if (filteredNodes.isEmpty()) {
          TguMochiEmptyState(
            title = if (filter == 1) "所有主模块学分均已达标" else "暂无符合条件的模块",
            message = if (filter == 1) "当前培养方案主模块已无学分缺口。" else "切换上方筛选条件查看全部模块。",
            iconName = TguIconNames.CHECK_CIRCLE,
          )
        } else {
          TguMochiListSection(header = "培养模块") {
            filteredNodes.forEach { node ->
              PlanHierarchyRow(
                node = node,
                expanded = expandedId == node.module.id,
                onToggle = { expandedId = if (expandedId == node.module.id) null else node.module.id },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PlanKpiTile(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(vertical = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = value,
      style = MochiTheme.textStyles.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
      ),
      color = accent,
      maxLines = 1,
    )
    Text(
      text = label,
      style = MochiTheme.textStyles.footnote,
      color = MochiTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
    )
  }
}

@Composable
private fun PlanHierarchyRow(
  node: PlanRootNode,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  val semantic = MochiTheme.tguSemanticColors
  val module = node.module
  val isDone = isPlanModuleDone(module)
  val accentColor = if (isDone) semantic.success else MochiTheme.colorScheme.primary
  val creditText = if (module.requiredCredits > 0.0) {
    "${"%.1f".format(module.earnedCredits)} / ${"%.1f".format(module.requiredCredits)}"
  } else {
    "${"%.1f".format(module.earnedCredits)} 分"
  }
  val subParts = buildList {
    if (isDone) add("已达标") else add("缺 ${"%.1f".format(module.deficitCredits)} 分")
    if (node.descendants.isNotEmpty()) {
      add("含 ${node.descendants.size} 项子模块")
    } else if (module.totalCourses > 0) {
      add("已过 ${module.passedCourses}/${module.totalCourses} 门")
    }
  }

  val chevronRotation = rememberTguChevronRotation(expanded)
  Column(modifier = Modifier.fillMaxWidth()) {
    TguMochiListRow(
      title = module.moduleName,
      subtitle = subParts.joinToString(" · "),
      value = creditText,
      trailing = {
        TguIcon(
          name = TguIconNames.CHEVRON_DOWN,
          contentDescription = null,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
          size = 16.dp,
          modifier = Modifier.rotate(chevronRotation),
        )
      },
      onClick = onToggle,
    )

    // Subtle hairline progress indicator directly below row content
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, bottom = if (expanded) 10.dp else 12.dp)
        .height(4.dp)
        .clip(MochiCapsule)
        .background(MochiTheme.colorScheme.surfaceContainerHighest),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(module.completionRatio.coerceIn(0f, 1f))
          .fillMaxHeight()
          .clip(MochiCapsule)
          .background(accentColor),
      )
    }

    TguMochiExpandable(
      visible = expanded,
      label = "plan_module_${module.id}",
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (node.descendants.isNotEmpty()) {
          node.descendants.forEach { child ->
            val childDone = isPlanModuleDone(child)
            val childColor = if (childDone) semantic.success else MochiTheme.colorScheme.primary
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = child.moduleName,
                  style = MochiTheme.textStyles.subhead,
                  color = MochiTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = if (child.requiredCredits > 0.0) {
                    "${"%.1f".format(child.earnedCredits)} / ${"%.1f".format(child.requiredCredits)} 分"
                  } else if (child.earnedCredits > 0.0) {
                    "已修 ${"%.1f".format(child.earnedCredits)} 分"
                  } else {
                    "不限最低分"
                  },
                  style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"),
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
              }
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(3.dp)
                  .clip(MochiCapsule)
                  .background(MochiTheme.colorScheme.surfaceContainerHighest),
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth(child.completionRatio.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(MochiCapsule)
                    .background(childColor),
                )
              }
            }
          }
        } else {
          val extra = buildList {
            if (module.inProgressCredits > 0.0) add("本学期在修 ${"%.1f".format(module.inProgressCredits)} 学分")
            if (module.totalCourses > 0) add("已通过 ${module.passedCourses}/${module.totalCourses} 门")
            if (!isDone) add("还需修读 ${"%.1f".format(module.deficitCredits)} 学分达标")
          }.joinToString(" · ")
          Text(
            text = extra.ifBlank { "已完成该模块全部已同步学分记录" },
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

private fun isPlanModuleDone(module: JwxsPlanModule): Boolean =
  module.requiredCredits > 0.0 && module.deficitCredits <= 0.05

private fun buildPlanRootNodes(modules: List<JwxsPlanModule>): List<PlanRootNode> {
  if (modules.isEmpty()) return emptyList()
  val unique = modules.distinctBy { it.id }
  val childrenByParent = unique.groupBy { it.parentId }
  val roots = JwxsAcademicAnalyzer.resolvePlanRootModules(unique)

  fun collectDescendants(parentId: String, visited: MutableSet<String>): List<JwxsPlanModule> {
    val out = mutableListOf<JwxsPlanModule>()
    for (child in childrenByParent[parentId].orEmpty()) {
      if (!visited.add(child.id)) continue
      out += child
      out += collectDescendants(child.id, visited)
    }
    return out
  }

  return roots.map { root ->
    val visited = hashSetOf(root.id)
    PlanRootNode(
      module = root,
      descendants = collectDescendants(root.id, visited),
    )
  }
}

private fun resolvePlanMonogram(label: String): String = when {
  label.contains("通识") && label.contains("必") -> "通必"
  label.contains("通识") || label.contains("任选") -> "通选"
  label.contains("专业") && label.contains("必") -> "专必"
  label.contains("专业") && label.contains("选") -> "专选"
  label.contains("实践") || label.contains("实验") || label.contains("实习") -> "实践"
  label.contains("学期") || label.contains("学年") -> "学期"
  label.contains("必修") -> "必修"
  label.contains("选修") -> "选修"
  label.length >= 2 -> label.take(2)
  else -> "方案"
}
