package com.togouni.app.timetable

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.BellSlot
import com.togouni.core.model.JwxsFreeClassroom
import kotlinx.coroutines.delay

internal data class RoomVisualMeta(
  val floor: Int?,
  val freePeriods: List<Int>,
  val continuousFreeCount: Int,
  val isLongFree: Boolean,
  val compactSubLabel: String,
  val seatBadgeLabel: String?,
  val periodRangeLabel: String,
)

@Composable
internal fun BuildingDirectoryCard(
  campusName: String,
  buildingCounts: List<Pair<String, Int>>,
  totalCount: Int,
  hasQueried: Boolean,
  selectedBuilding: String,
  enabled: Boolean,
  onSelect: (String) -> Unit,
  onClose: () -> Unit,
) {
  TguBentoCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Rounded.Apartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
        Text(
          text = "${campusName.ifBlank { "全部" }}教学楼（${buildingCounts.size} 栋）",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
      }
      TextButton(
        onClick = {
          if (selectedBuilding.isNotBlank()) onSelect("") else onClose()
        },
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
      ) {
        Text(if (selectedBuilding.isNotBlank()) "全部($totalCount)" else "收起")
      }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      buildingCounts.chunked(2).forEach { pair ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          pair.forEach { (building, count) ->
            val selected = selectedBuilding == building
            val isMutedEmpty = hasQueried && count == 0 && !selected
            val containerColor by animateColorAsState(
              targetValue = when {
                selected -> MaterialTheme.colorScheme.primaryContainer
                isMutedEmpty -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
              },
              animationSpec = TguMotion.effectsFast(),
              label = "dir_bg_$building",
            )
            val contentColor by animateColorAsState(
              targetValue = when {
                selected -> MaterialTheme.colorScheme.onPrimaryContainer
                isMutedEmpty -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.onSurface
              },
              animationSpec = TguMotion.effectsFast(),
              label = "dir_fg_$building",
            )
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = containerColor,
              contentColor = contentColor,
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .tguBounceClick(enabled = enabled, pressedScale = 0.96f) { onSelect(building) },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = building,
                  style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  ),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                if (count > 0 || hasQueried) {
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(
                    text = "${count}间",
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                      selected -> MaterialTheme.colorScheme.primary
                      count == 0 -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f)
                      else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                }
              }
            }
          }
          if (pair.size == 1) {
            Spacer(modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}

@Composable
internal fun EmptyClassroomCard(
  loading: Boolean,
  hasQueried: Boolean,
  hasAnyLoaded: Boolean,
  totalLoaded: Int,
  selectedCampus: String,
  selectedBuilding: String,
  noticeMessage: String?,
  onRetryCurrent: () -> Unit,
  onExpandTimePicker: () -> Unit,
  onClearFilters: () -> Unit,
) {
  val isAfterHoursNotice = noticeMessage?.contains("已结束") == true
  val iconState = when {
    loading -> "loading"
    isAfterHoursNotice -> "night"
    else -> "room"
  }
  TguBentoCard {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isAfterHoursNotice) {
          MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        } else {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        },
        contentColor = if (isAfterHoursNotice) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.primary
        },
        modifier = Modifier.size(52.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          AnimatedContent(
            targetState = iconState,
            transitionSpec = { TguMotion.glyphMorphTransition() },
            label = "empty_room_icon",
          ) { stateKey ->
            when (stateKey) {
              "loading" -> CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
              "night" -> Icon(Icons.Rounded.NightsStay, contentDescription = null, modifier = Modifier.size(26.dp))
              else -> Icon(Icons.Rounded.MeetingRoom, contentDescription = null, modifier = Modifier.size(26.dp))
            }
          }
        }
      }

      Text(
        text = when {
          loading -> "正在检索${selectedCampus.ifBlank { "教务" }}空教室…"
          hasAnyLoaded -> "当前筛选条件下无空闲教室"
          isAfterHoursNotice -> "今日排课节次已结束"
          hasQueried -> "${selectedBuilding.ifBlank { selectedCampus.ifBlank { "当前时段" } }}暂无空闲教室"
          else -> "按天工大校区与教学楼实时查空教室"
        },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        textAlign = TextAlign.Center,
      )

      Text(
        text = when {
          loading -> "正在同步 URP 官方校区与楼栋空闲状态，请稍候"
          hasAnyLoaded -> "可清空搜索词或切换「全部」查看已加载的 $totalLoaded 间空闲教室"
          !noticeMessage.isNullOrBlank() -> noticeMessage
          hasQueried -> "所选校区或教学楼在当前节次暂未返回空闲教室，可切换其他楼栋或节次"
          else -> "可先选择上方校区，点击「此刻有空」即可查看当下至晚间连空教室"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )

      if (!loading) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          when {
            hasAnyLoaded -> {
              FilledTonalButton(onClick = onClearFilters) {
                Text("重置筛选")
              }
            }
            hasQueried && selectedBuilding.isNotBlank() -> {
              FilledTonalButton(onClick = onClearFilters) {
                Text("查看全校区")
              }
              Button(onClick = onRetryCurrent) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("重新刷新")
              }
            }
            hasQueried -> {
              FilledTonalButton(onClick = onRetryCurrent) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("重新刷新")
              }
              FilledTonalButton(onClick = onExpandTimePicker) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("切换节次")
              }
            }
            else -> {
              Button(onClick = onRetryCurrent) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("此刻有空")
              }
              FilledTonalButton(onClick = onExpandTimePicker) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("自选节次")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun ClassroomDetailDialog(
  room: JwxsFreeClassroom,
  slotLabel: String,
  bellSlots: List<BellSlot>,
  currentPeriod: Int?,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val tier = LocalTguPerformanceTier.current
  val semantic = MaterialTheme.tguSemanticColors
  val meta = remember(room) { resolveRoomVisualMeta(room) }
  var copied by remember(room) { mutableStateOf(false) }

  val locationLine = listOf(room.campusName, room.buildingName)
    .filter { it.isNotBlank() }
    .distinct()
    .joinToString(" · ")
    .ifBlank { "教学区" }

  val bellTimeHint = remember(meta.freePeriods, bellSlots) {
    val first = meta.freePeriods.firstOrNull() ?: return@remember ""
    val last = meta.freePeriods.lastOrNull() ?: first
    val startStr = bellSlots.firstOrNull { it.period == first }?.startTime.orEmpty()
    val endStr = bellSlots.firstOrNull { it.period == last }?.endTime.orEmpty()
    if (startStr.isNotBlank() && endStr.isNotBlank()) "$startStr–$endStr" else ""
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = resolveBuildingMonogram(room.buildingName.ifBlank { room.classroomName }),
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            )
          }
        }
        Column {
          Text(
            text = room.classroomName,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          )
          Text(
            text = locationLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          DetailMetricPill(
            icon = Icons.Rounded.Layers,
            title = "楼层",
            value = meta.floor?.let { "${it}F" } ?: "—",
            modifier = Modifier.weight(1f),
          )
          DetailMetricPill(
            icon = Icons.Rounded.EventSeat,
            title = "容量",
            value = if (room.seatCount > 0) "${room.seatCount} 座" else "未标注",
            modifier = Modifier.weight(1f),
          )
        }

        val scheduleSubtitle = listOf(room.roomType.ifBlank { slotLabel }, bellTimeHint)
          .filter { it.isNotBlank() }
          .joinToString(" · ")
        if (scheduleSubtitle.isNotBlank()) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Schedule,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = scheduleSubtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "今日 1–10 节空闲状态",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            if (meta.periodRangeLabel.isNotBlank()) {
              TguStatusPill(
                label = meta.periodRangeLabel,
                dotColor = if (meta.isLongFree) semantic.success else MaterialTheme.colorScheme.primary,
              )
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            for (p in 1..10) {
              val isFree = p in meta.freePeriods
              val isCurrent = currentPeriod == p
              val revealAlpha = remember(room, p) { Animatable(if (tier == VisualPerformanceTier.HIGH) 0f else 1f) }
              if (tier == VisualPerformanceTier.HIGH) {
                LaunchedEffect(room, p) {
                  delay((p - 1) * 16L)
                  revealAlpha.animateTo(1f, animationSpec = TguMotion.effectsFast())
                }
              }
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isFree) {
                  if (meta.isLongFree) semantic.success.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
                },
                contentColor = if (isFree) {
                  if (meta.isLongFree) semantic.success else MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                },
                border = if (isCurrent) BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier
                  .weight(1f)
                  .graphicsLayer { alpha = revealAlpha.value },
              ) {
                Text(
                  text = "$p",
                  style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isFree || isCurrent) FontWeight.Bold else FontWeight.Normal,
                  ),
                  textAlign = TextAlign.Center,
                  modifier = Modifier.padding(vertical = 6.dp),
                )
              }
            }
          }
          if (currentPeriod != null && currentPeriod in 1..10) {
            Text(
              text = "实线框标注当前第 $currentPeriod 节",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    },
    dismissButton = {
      TextButton(
        onClick = {
          val copyText = listOf(room.campusName, room.buildingName, room.classroomName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
          val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Classroom", copyText))
          copied = true
        },
      ) {
        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(if (copied) "已复制" else "复制位置")
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("知道了") }
    },
  )
}

@Composable
private fun DetailMetricPill(
  icon: ImageVector,
  title: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor = MaterialTheme.colorScheme.onSurface,
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
      Column {
        Text(
          text = title,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = value,
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          maxLines = 1,
        )
      }
    }
  }
}

private val TIANGONG_FLOOR_CODE_REGEX = Regex("""^[1-9][A-Za-z](\d)\d{2}[A-Za-z]?$""")
private val LETTER_FLOOR_CODE_REGEX = Regex("""^[A-Za-z]{1,3}(\d)\d{2}[A-Za-z]?$""")
private val NUMERIC_FLOOR_CODE_REGEX = Regex("""(\d)\d{2}[A-Za-z]?$""")
private val FLOOR_SEARCH_QUERY_REGEX = Regex("""^([1-9])\s*(?:[Ff层楼])?$""")

internal fun inferClassroomFloor(roomName: String): Int? {
  val clean = roomName.trim()
  val digit = TIANGONG_FLOOR_CODE_REGEX.find(clean)?.groupValues?.getOrNull(1)
    ?: LETTER_FLOOR_CODE_REGEX.find(clean)?.groupValues?.getOrNull(1)
    ?: NUMERIC_FLOOR_CODE_REGEX.find(clean)?.groupValues?.getOrNull(1)
    ?: return null
  return digit.toIntOrNull()?.takeIf { it in 1..9 }
}

internal fun parseFloorSearchQuery(query: String): Int? =
  FLOOR_SEARCH_QUERY_REGEX.matchEntire(query.trim())?.groupValues?.getOrNull(1)?.toIntOrNull()

internal fun resolveBuildingMonogram(buildingName: String): String {
  val clean = buildingName.trim()
  if (clean.isBlank()) return "教"
  return when {
    clean.contains("第一公共") -> "一教"
    clean.contains("第二公共") -> "二教"
    clean.startsWith("教学") && clean.length >= 3 -> clean.takeLast(2)
    clean.startsWith("实训") && clean.length >= 3 -> clean.takeLast(2)
    clean.contains("软件园") -> "软园"
    clean.contains("图书馆") -> "图书"
    clean.contains("工程训练") -> "工训"
    clean.contains("国际教育") -> "国教"
    clean.contains("艺缘") -> "艺缘"
    clean.contains("体育") -> "体育"
    clean.length >= 2 -> clean.take(2)
    else -> clean
  }
}

internal fun shortBuildingLabel(buildingName: String): String {
  val clean = buildingName.trim()
  return when {
    clean == "第一公共教学楼" -> "一教"
    clean == "第二公共教学楼" -> "二教"
    clean.endsWith("学院楼") -> clean.removeSuffix("学院楼") + "楼"
    clean.endsWith("活动中心") -> clean.removeSuffix("活动中心")
    else -> clean
  }
}

internal fun shortCampusLabel(campusName: String): String = when {
  campusName.contains("师范大学") -> "师大校区"
  else -> campusName
}

internal fun resolveRoomVisualMeta(room: JwxsFreeClassroom): RoomVisualMeta {
  val floor = inferClassroomFloor(room.classroomName)
  val freePeriods = buildList {
    room.freePeriodsMask.forEachIndexed { idx, ch ->
      if (ch == '1' && idx < 10) add(idx + 1)
    }
  }
  val periodRange = when {
    freePeriods.isEmpty() -> ""
    freePeriods.size == 1 -> "第${freePeriods.first()}节空"
    freePeriods.last() == 10 && freePeriods.size >= 4 -> "${freePeriods.first()}节起连空"
    else -> "${freePeriods.first()}–${freePeriods.last()}节空"
  }
  val isLongFree = freePeriods.size >= 3
  val seatBadge = if (room.seatCount > 0) "${room.seatCount}座" else null
  val compactSub = when {
    periodRange.isNotBlank() -> periodRange
    room.roomType.isNotBlank() -> room.roomType.substringBefore('·').take(6)
    else -> "空闲"
  }
  return RoomVisualMeta(
    floor = floor,
    freePeriods = freePeriods,
    continuousFreeCount = freePeriods.size,
    isLongFree = isLongFree,
    compactSubLabel = compactSub,
    seatBadgeLabel = seatBadge,
    periodRangeLabel = periodRange,
  )
}
