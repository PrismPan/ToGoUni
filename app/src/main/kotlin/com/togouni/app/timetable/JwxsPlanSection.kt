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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.TguHubUiState
import com.togouni.core.designsystem.charts.TguDonutChart
import com.togouni.core.designsystem.charts.TguDonutSlice
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.JwxsAcademicAnalyzer
import com.togouni.core.model.JwxsPlanModule

private data class PlanRootNode(
  val module: JwxsPlanModule,
  val descendants: List<JwxsPlanModule>,
)

/**
 * V1.5 JWXS Curriculum Plan Completion — redesigned Material You Bento UI:
 * - Tonal Hero graduation donut + 3-column credit metric strip
 * - Zero-LazyRow 3-segment status filter (`全部 / 待补齐 / 已达标`)
 * - True hierarchical `parentId` root→descendant accordion cards (no flat parent/child duplication)
 */
@Composable
fun JwxsPlanSection(
  state: TguHubUiState,
  bottomContentPadding: Dp,
  onSyncExpansion: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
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
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (modules.isEmpty()) {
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
                if (isLoading) {
                  CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                } else {
                  Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(26.dp))
                }
              }
            }
            Text(
              text = "尚未同步培养方案进度",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = "同步后自动归类通识必修、专业必修、选修与实践环节学分，一目了然掌握毕业缺口。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            state.jwxsAcademic.expansionError?.takeIf { it.isNotBlank() }?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
              )
            }
            Button(
              onClick = onSyncExpansion,
              enabled = !isLoading,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (isLoading) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("同步培养方案中…")
              } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("立即同步培养方案")
              }
            }
          }
        }
      }
      return@LazyColumn
    }

    // 1. Tonal Hero Graduation Progress Card
    item {
      val remainingGap = (totalDeficit - totalInProgress).coerceAtLeast(0.0)
      val slices = listOfNotNull(
        TguDonutSlice(
          label = "已获学分",
          value = totalEarned.toFloat(),
          valueText = "${"%.1f".format(totalEarned)} 分",
          color = semantic.success,
        ).takeIf { totalEarned > 0.0 },
        TguDonutSlice(
          label = "在修学分",
          value = totalInProgress.toFloat(),
          valueText = "${"%.1f".format(totalInProgress)} 分",
          color = MaterialTheme.colorScheme.primary,
        ).takeIf { totalInProgress > 0.0 },
        TguDonutSlice(
          label = "待修缺口",
          value = remainingGap.toFloat(),
          valueText = "${"%.1f".format(remainingGap)} 分",
          color = MaterialTheme.colorScheme.outlineVariant,
        ).takeIf { remainingGap > 0.0 },
      )
      val pct = if (totalRequired > 0.0) ((totalEarned / totalRequired) * 100.0).toInt().coerceIn(0, 100) else 0

      TguBentoCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "培养方案总进度",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
            Text(
              text = "共 ${rootNodes.size} 项主模块 · 已达标 $doneCount 项",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          val allDone = totalRequired > 0.0 && totalDeficit <= 0.05
          TguStatusPill(
            label = when {
              totalRequired <= 0.0 -> "待核对学分"
              allDone -> "已全部达标"
              else -> "还差 ${"%.1f".format(totalDeficit)} 分"
            },
            dotColor = if (allDone) semantic.success else MaterialTheme.colorScheme.primary,
          )
        }

        Spacer(modifier = Modifier.height(12.dp))

        TguDonutChart(
          slices = slices,
          centerTitle = "总完成度",
          centerValue = "$pct%",
          emptyText = "暂无学分统计数据",
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 3-Column Credit KPI Strip
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PlanKpiTile(
            label = "已获学分",
            value = "%.1f".format(totalEarned),
            accent = semantic.success,
            modifier = Modifier.weight(1f),
          )
          PlanKpiTile(
            label = "应修总分",
            value = "%.1f".format(totalRequired),
            accent = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
          )
          val allDoneKpi = totalRequired > 0.0 && totalDeficit <= 0.05
          PlanKpiTile(
            label = if (totalInProgress > 0.0 && allDoneKpi) "在修学分" else "待修缺口",
            value = "%.1f".format(if (totalInProgress > 0.0 && allDoneKpi) totalInProgress else totalDeficit),
            accent = if (allDoneKpi) semantic.success else MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    // 2. Dimensionless drawBehind 3-Segment Status Filter Bar (zero LazyRow)
    item {
      val tabs = listOf(
        "全部 (${rootNodes.size})",
        "待补齐 ($deficitCount)",
        "已达标 ($doneCount)",
      )
      val filterPos = animateFloatAsState(
        targetValue = statusFilter.toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "jwxsPlanStatusFilter",
      )
      val pillColor = MaterialTheme.colorScheme.primary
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
              val segW = size.width / tabs.size
              drawRoundRect(
                color = pillColor,
                topLeft = Offset(filterPos.value * segW, 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
              )
            },
        ) {
          tabs.forEachIndexed { idx, label ->
            val selected = statusFilter == idx
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .clickable {
                  if (statusFilter != idx) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    statusFilter = idx
                  }
                }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            ) {
              Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                  fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }

    // 3. Hierarchical Root -> Child Module Cards
    if (visibleNodes.isEmpty()) {
      item {
        TguBentoCard {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = semantic.success, modifier = Modifier.size(18.dp))
            Text(
              text = if (statusFilter == 1) "所有主模块学分均已达标！" else "暂无符合筛选条件的培养模块",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      items(visibleNodes, key = { it.module.id }) { node ->
        PlanHierarchyCard(
          node = node,
          expanded = expandedId == node.module.id,
          onToggle = { expandedId = if (expandedId == node.module.id) null else node.module.id },
        )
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
  Surface(
    shape = RoundedCornerShape(13.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.74f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = accent,
        maxLines = 1,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun PlanHierarchyCard(
  node: PlanRootNode,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  val semantic = MaterialTheme.tguSemanticColors
  val module = node.module
  val isDone = isPlanModuleDone(module)
  val accentColor = when {
    isDone -> semantic.success
    module.completionRatio >= 0.6f -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.tertiary
  }
  val monogram = remember(module.categoryTag, module.moduleName) {
    resolvePlanMonogram(module.categoryTag.ifBlank { module.moduleName })
  }
  val pct = (module.completionRatio * 100f).toInt().coerceIn(0, 100)

  TguBentoCard(contentPadding = 14.dp, onClick = onToggle) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = accentColor.copy(alpha = 0.16f),
          contentColor = accentColor,
          modifier = Modifier.size(38.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = monogram,
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              maxLines = 1,
            )
          }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = module.moduleName,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val subParts = buildList {
            if (isDone) add("已达标") else add("缺 ${"%.1f".format(module.deficitCredits)} 分")
            if (node.descendants.isNotEmpty()) add("含 ${node.descendants.size} 项子模块")
            else if (module.totalCourses > 0) add("已过 ${module.passedCourses}/${module.totalCourses} 门")
          }
          Text(
            text = subParts.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = if (isDone) semantic.success else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Spacer(modifier = Modifier.width(8.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = if (module.requiredCredits > 0.0) {
              "${"%.1f".format(module.earnedCredits)}/${"%.1f".format(module.requiredCredits)}"
            } else {
              "${"%.1f".format(module.earnedCredits)} 分"
            },
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
          )
          Text(
            text = "$pct%",
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
          )
        }
        Icon(
          imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    // Slim 6dp tonal progress track
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(6.dp)
        .clip(RoundedCornerShape(999.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(module.completionRatio.coerceIn(0f, 1f))
          .fillMaxHeight()
          .clip(RoundedCornerShape(999.dp))
          .background(accentColor),
      )
    }

    if (expanded) {
      Spacer(modifier = Modifier.height(10.dp))
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
      Spacer(modifier = Modifier.height(8.dp))

      if (node.descendants.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          node.descendants.forEach { child ->
            val childDone = isPlanModuleDone(child)
            val childColor = if (childDone) semantic.success else MaterialTheme.colorScheme.primary
            Surface(
              shape = RoundedCornerShape(11.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
              contentColor = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = child.moduleName,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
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
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (child.requiredCredits <= 0.0 && child.earnedCredits <= 0.0) {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                      childColor
                    },
                  )
                }
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                  Box(
                    modifier = Modifier
                      .fillMaxWidth(child.completionRatio.coerceIn(0f, 1f))
                      .fillMaxHeight()
                      .clip(RoundedCornerShape(999.dp))
                      .background(childColor),
                  )
                }
              }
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
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
