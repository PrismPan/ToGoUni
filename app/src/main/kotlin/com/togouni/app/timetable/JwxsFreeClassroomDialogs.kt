package com.togouni.app.timetable

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.BellSlot
import com.togouni.core.model.JwxsFreeClassroom
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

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
  TguMochiListCard(showDividers = false) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TguIcon(
            name = TguIconNames.HOME_BUILDING,
            contentDescription = null,
            tint = MochiTheme.colorScheme.primary,
            size = 17.dp,
          )
          Text(
            text = "${campusName.ifBlank { "全部" }}教学楼（${buildingCounts.size} 栋）",
            style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.onSurface,
          )
        }
        MochiButton(
          onClick = {
            if (selectedBuilding.isNotBlank()) onSelect("") else onClose()
          },
          enabled = enabled,
          style = MochiButtonStyle.Text,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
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
                  selected -> MochiTheme.colorScheme.primaryContainer
                  isMutedEmpty -> MochiTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
                  else -> MochiTheme.colorScheme.surfaceContainerLow
                },
                label = "dir_bg_$building",
              )
              val contentColor by animateColorAsState(
                targetValue = when {
                  selected -> MochiTheme.colorScheme.onPrimaryContainer
                  isMutedEmpty -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                  else -> MochiTheme.colorScheme.onSurface
                },
                label = "dir_fg_$building",
              )
              MochiSurface(
                shape = MochiRoundedRectangle(12.dp),
                color = containerColor,
                contentColor = contentColor,
                enabled = enabled,
                onClick = { onSelect(building) },
                modifier = Modifier.weight(1f),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = building,
                    style = MochiTheme.textStyles.labelMedium.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  if (count > 0 || hasQueried) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                      text = "${count}间",
                      style = MochiTheme.textStyles.labelSmall,
                      color = when {
                        selected -> MochiTheme.colorScheme.primary
                        count == 0 -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.52f)
                        else -> MochiTheme.colorScheme.onSurfaceVariant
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
  TguMochiListCard(showDividers = false) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      MochiSurface(
        shape = MochiRoundedRectangle(18.dp),
        color = if (isAfterHoursNotice) {
          MochiTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        } else {
          MochiTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        },
        contentColor = if (isAfterHoursNotice) {
          MochiTheme.colorScheme.onSecondaryContainer
        } else {
          MochiTheme.colorScheme.primary
        },
        modifier = Modifier.size(52.dp),
      ) {
        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
        ) {
          TguMochiSegmentContent(
            targetState = iconState,
            direction = 0,
            allowScale = true,
            label = "empty_room_icon",
          ) { stateKey ->
            when (stateKey) {
              "loading" -> MochiProgressRing(progress = null, size = 24.dp, strokeWidth = 2.5.dp)
              "night" -> TguIcon(name = TguIconNames.MOON, contentDescription = null, size = 26.dp)
              else -> TguIcon(name = TguIconNames.FREE_CLASSROOM, contentDescription = null, size = 26.dp)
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
        style = MochiTheme.textStyles.titleSmall.copy(
          fontWeight = FontWeight.SemiBold,
          textAlign = TextAlign.Center,
        ),
        color = MochiTheme.colorScheme.onSurface,
      )

      Text(
        text = when {
          loading -> "正在同步 URP 官方校区与楼栋空闲状态，请稍候"
          hasAnyLoaded -> "可清空搜索词或切换「全部」查看已加载的 $totalLoaded 间空闲教室"
          !noticeMessage.isNullOrBlank() -> noticeMessage
          hasQueried -> "所选校区或教学楼在当前节次暂未返回空闲教室，可切换其他楼栋或节次"
          else -> "可先选择上方校区，点击「此刻有空」即可查看当下至晚间连空教室"
        },
        style = MochiTheme.textStyles.bodySmall.copy(textAlign = TextAlign.Center),
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )

      if (!loading) {
        MochiButtonGroup {
          when {
            hasAnyLoaded -> {
              MochiButton(onClick = onClearFilters, style = MochiButtonStyle.Tonal) {
                Text("重置筛选", maxLines = 1, softWrap = false)
              }
            }
            hasQueried && selectedBuilding.isNotBlank() -> {
              MochiButton(onClick = onClearFilters, style = MochiButtonStyle.Tonal) {
                Text("查看全校区", maxLines = 1, softWrap = false)
              }
              MochiButton(onClick = onRetryCurrent) {
                Text("重新刷新", maxLines = 1, softWrap = false)
              }
            }
            hasQueried -> {
              MochiButton(onClick = onRetryCurrent, style = MochiButtonStyle.Tonal) {
                Text("重新刷新", maxLines = 1, softWrap = false)
              }
              MochiButton(onClick = onExpandTimePicker, style = MochiButtonStyle.Tonal) {
                Text("切换节次", maxLines = 1, softWrap = false)
              }
            }
            else -> {
              MochiButton(onClick = onRetryCurrent) {
                Text("此刻有空", maxLines = 1, softWrap = false)
              }
              MochiButton(onClick = onExpandTimePicker, style = MochiButtonStyle.Tonal) {
                Text("自选节次", maxLines = 1, softWrap = false)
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
  room: JwxsFreeClassroom?,
  slotLabel: String,
  bellSlots: List<BellSlot>,
  currentPeriod: Int?,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val tier = LocalTguPerformanceTier.current
  val semantic = MochiTheme.tguSemanticColors
  var copied by remember(room) { mutableStateOf(false) }

  TguMochiPayloadSheet(
    value = room,
    title = { it.classroomName },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium),
    initialDetent = MochiSheetDetent.Medium,
    actions = { activeRoom ->
      MochiBarButton(
        text = if (copied) "已复制" else "复制",
        onClick = {
          val copyText = listOf(activeRoom.campusName, activeRoom.buildingName, activeRoom.classroomName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
          val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          clipboard?.setPrimaryClip(ClipData.newPlainText("ToGoUni Classroom", copyText))
          copied = true
        },
      )
    },
  ) { activeRoom ->
    val meta = remember(activeRoom) { resolveRoomVisualMeta(activeRoom) }
    val locationLine = listOf(activeRoom.campusName, activeRoom.buildingName)
      .filter { it.isNotBlank() }
      .distinct()
      .joinToString(" ")
      .ifBlank { "教学区" }
    val bellTimeHint = remember(meta.freePeriods, bellSlots) {
      val first = meta.freePeriods.firstOrNull() ?: return@remember ""
      val last = meta.freePeriods.lastOrNull() ?: first
      val startStr = bellSlots.firstOrNull { it.period == first }?.startTime.orEmpty()
      val endStr = bellSlots.firstOrNull { it.period == last }?.endTime.orEmpty()
      if (startStr.isNotBlank() && endStr.isNotBlank()) "$startStr–$endStr" else ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
      val scheduleSubtitle = listOf(activeRoom.roomType.ifBlank { slotLabel }, bellTimeHint)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
      TguMochiSheetHeroStage(
        eyebrow = meta.periodRangeLabel.ifBlank { locationLine },
        eyebrowTone = if (meta.isLongFree) TguMochiTone.SUCCESS else TguMochiTone.PRIMARY,
        headline = locationLine,
        subtitle = scheduleSubtitle.takeIf { it.isNotBlank() },
      )

      TguMochiListSection(header = "教室概况") {
        TguMochiListRow(
          title = "所在楼层",
          value = meta.floor?.let { "${it}F" } ?: "—",
          leading = {
            TguIcon(
              name = TguIconNames.LAYERS,
              contentDescription = null,
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
        )
        TguMochiListRow(
          title = "座位容量",
          value = if (activeRoom.seatCount > 0) "${activeRoom.seatCount} 座" else "未标注",
          leading = {
            TguIcon(
              name = TguIconNames.SEAT,
              contentDescription = null,
              tint = MochiTheme.colorScheme.onSurfaceVariant,
              size = 18.dp,
            )
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "今日 1–10 节空闲状态",
            style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.onSurface,
          )
          if (meta.periodRangeLabel.isNotBlank()) {
            TguMochiStatusChip(
              text = meta.periodRangeLabel,
              tone = if (meta.isLongFree) TguMochiTone.SUCCESS else TguMochiTone.PRIMARY,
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
                revealAlpha.animateTo(1f, animationSpec = TguMochiMotion.fadeIn)
              }
            }
            val tileColor = when {
              isCurrent && isFree -> MochiTheme.colorScheme.primary
              isCurrent -> MochiTheme.colorScheme.secondary
              isFree && meta.isLongFree -> semantic.success.copy(alpha = 0.22f)
              isFree -> MochiTheme.colorScheme.primaryContainer
              else -> MochiTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
            }
            val tileFg = when {
              isCurrent -> MochiTheme.colorScheme.onPrimary
              isFree && meta.isLongFree -> semantic.success
              isFree -> MochiTheme.colorScheme.primary
              else -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            }
            MochiSurface(
              shape = MochiRoundedRectangle(8.dp),
              color = tileColor,
              contentColor = tileFg,
              modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = revealAlpha.value },
            ) {
              Text(
                text = "$p",
                style = MochiTheme.textStyles.labelSmall.copy(
                  fontWeight = if (isFree || isCurrent) FontWeight.Bold else FontWeight.Normal,
                  textAlign = TextAlign.Center,
                ),
                color = tileFg,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 7.dp),
              )
            }
          }
        }
        if (currentPeriod != null && currentPeriod in 1..10) {
          Text(
            text = "深色高亮格标注当前第 $currentPeriod 节",
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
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
