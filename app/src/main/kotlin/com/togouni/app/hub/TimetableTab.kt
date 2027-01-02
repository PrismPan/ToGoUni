package com.togouni.app.hub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.timetable.TimetableCourseOverrideDialog
import com.togouni.app.timetable.TimetableCustomCourseDialog
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.components.TguMochiSheet
import com.togouni.core.designsystem.components.TguMochiSheetHeroStage
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.TguTabReselectHandler
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiNumericText
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.TguMochiTextSwap
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiPressDeform
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CourseSession
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.TimetableCourseLinkIndex
import com.togouni.core.model.stripCampusName
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.LocalMochiSegmentedLists
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

private val TIMETABLE_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private val DAY_SHORT_LABELS = persistentListOf("一", "二", "三", "四", "五", "六", "日")
private val VIEW_MODE_LABELS = persistentListOf("周网格", "日时间轴")

private data class CourseOverlapCluster(
  val sessions: List<CourseSession>,
  val minStartPeriod: Int,
  val maxEndPeriod: Int,
)

private fun groupOverlappingSessions(daySessions: List<CourseSession>): List<CourseOverlapCluster> {
  if (daySessions.isEmpty()) return emptyList()
  val sorted = daySessions.sortedWith(compareBy<CourseSession>({ it.startPeriod }, { it.endPeriod }, { it.courseName }))
  val clusters = mutableListOf<CourseOverlapCluster>()
  var currentGroup = mutableListOf(sorted.first())
  var curStart = sorted.first().startPeriod
  var curEnd = sorted.first().endPeriod
  for (i in 1 until sorted.size) {
    val s = sorted[i]
    if (s.startPeriod <= curEnd) {
      currentGroup.add(s)
      if (s.endPeriod > curEnd) curEnd = s.endPeriod
    } else {
      clusters += CourseOverlapCluster(currentGroup.toList(), curStart, curEnd)
      currentGroup = mutableListOf(s)
      curStart = s.startPeriod
      curEnd = s.endPeriod
    }
  }
  clusters += CourseOverlapCluster(currentGroup.toList(), curStart, curEnd)
  return clusters
}

/**
 * Pure Mochi-native Timetable tab preserving single-pass `drawBehind` week grid rendering,
 * overlapping-course cluster inspection, linked homework/exam notices, week calibration,
 * and local custom/reschedule course overrides.
 */
@Composable
fun TimetableTab(
  state: TguHubUiState,
  layoutMode: TguLayoutMode,
  contentPadding: PaddingValues,
  onSelectWeek: (Int) -> Unit,
  onCalibrateCurrentWeek: (Int) -> Unit,
  onSelectViewMode: (isGrid: Boolean) -> Unit,
  onRequestImport: () -> Unit,
  onSaveCourseOverride: (JwxsCourseOverride) -> Unit = {},
  onDeleteCourseOverride: (String) -> Unit = {},
  onRestoreOfficialCourse: (String) -> Unit = {},
  onWeekPickerOpenChange: (Boolean) -> Unit = {},
) {
  val totalWeeks = state.totalWeeks.coerceAtLeast(19)
  val weekCourses = remember(state.courses, state.selectedWeek) {
    state.courses.filter { it.isActiveInWeek(state.selectedWeek) }
  }
  val bellByPeriod = remember(state.bellSlots) { state.bellSlots.associateBy { it.period } }
  val courseLinkIndex = remember(
    state.courses,
    state.chaoxingCourses,
    state.chaoxingTodos,
    state.chaoxingNotices,
    state.savedJwxsExams,
  ) {
    TimetableCourseLinkIndex.build(
      courses = state.courses,
      chaoxingCourses = state.chaoxingCourses,
      chaoxingTodos = state.chaoxingTodos,
      chaoxingNotices = state.chaoxingNotices,
      jwxsExams = state.savedJwxsExams,
    )
  }
  val overriddenCourseIds = remember(state.jwxsAcademic.courseOverrides) {
    state.jwxsAcademic.courseOverrides
      .mapNotNull { it.targetCourseId.takeIf(String::isNotBlank) }
      .toSet()
  }
  val weekStartDate = remember(state.effectiveWeekOneMondayIso, state.selectedWeek) {
    state.effectiveWeekOneMondayIso?.let { iso ->
      runCatching { LocalDate.parse(iso).plusWeeks((state.selectedWeek - 1).toLong()) }.getOrNull()
    }
  }

  val listState = rememberLazyListState()
  TguTabReselectHandler { listState.animateScrollToItem(0) }
  val lifecycleOwner = LocalLifecycleOwner.current
  var liveNow by remember { mutableStateOf(LocalDateTime.now(TIMETABLE_CHINA_ZONE)) }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        liveNow = LocalDateTime.now(TIMETABLE_CHINA_ZONE)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(Unit) {
    while (true) {
      val current = LocalDateTime.now(TIMETABLE_CHINA_ZONE)
      liveNow = current
      val delayMs = ((60 - current.second) * 1000L - current.nano / 1_000_000L).coerceIn(1_000L, 60_000L)
      delay(delayMs)
    }
  }

  val gridView = state.timetableGridView
  val todayDate = liveNow.toLocalDate()
  val todayDow = todayDate.dayOfWeek.value
  val nowTime = liveNow.toLocalTime()
  var selectedDayOfWeek by rememberSaveable { mutableIntStateOf(todayDow) }
  val sheetController = remember { TimetableSheetController() }
  val openCourseInspector: (List<CourseSession>) -> Unit = sheetController::inspectCourses

  val colors = MochiTheme.colorScheme
  val semantic = MochiTheme.tguSemanticColors
  val coursePalette = remember(colors) {
    listOf(
      colors.primaryContainer to colors.onPrimaryContainer,
      colors.secondaryContainer to colors.onSecondaryContainer,
      colors.tertiaryContainer to colors.onTertiaryContainer,
      lerp(colors.surfaceContainerHigh, colors.primary, 0.18f) to colors.onSurface,
      lerp(colors.surfaceContainerHigh, colors.tertiary, 0.20f) to colors.onSurface,
    )
  }
  val tileShape = remember { MochiRoundedRectangle(10.dp) }
  val badgeShape = remember { MochiRoundedRectangle(6.dp) }

  val motionPolicy = rememberTguMotionPolicy()
  var previousDayOfWeek by remember { mutableIntStateOf(selectedDayOfWeek) }
  val dayDirection = remember(selectedDayOfWeek, previousDayOfWeek) {
    when {
      selectedDayOfWeek > previousDayOfWeek -> 1
      selectedDayOfWeek < previousDayOfWeek -> -1
      else -> 0
    }
  }
  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(16.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    // Top week selector + view switcher (unboxed frameless bar directly on groupedBackground)
    item(key = "timetable_controls") {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          MochiIconButton(
            onClick = { onSelectWeek((state.selectedWeek - 1).coerceAtLeast(1)) },
            enabled = state.selectedWeek > 1,
            style = MochiButtonStyle.Tonal,
            size = MochiButtonDefaults.IconSizeSmall,
            modifier = Modifier.semantics { contentDescription = "上一周" },
          ) {
            TguIcon(name = TguIconNames.BACK, contentDescription = null, size = 18.dp)
          }

          Column(
            modifier = Modifier
              .weight(1f)
              .tguMochiPressDeform()
              .clip(MochiTheme.shapes.large)
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = mochiPressIndication(shape = MochiTheme.shapes.large),
                onClick = { sheetController.showWeekPicker = true },
              )
              .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            TguMochiNumericText(
              text = "第 ${state.selectedWeek} 周",
              style = MochiTheme.textStyles.titleLarge.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
              ),
              color = colors.onSurface,
              maxLines = 1,
              contentAlignment = Alignment.Center,
            )
            TguMochiTextSwap(
              text = if (state.selectedWeek == state.currentWeek) "当前教学周" else "当前为第 ${state.currentWeek} 周 · 点击跳周",
              style = MochiTheme.textStyles.footnote,
              color = if (state.selectedWeek == state.currentWeek) colors.primary else colors.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Ellipsis,
              contentAlignment = Alignment.Center,
              label = "timetable_week_subtitle",
            )
          }

          MochiIconButton(
            onClick = { onSelectWeek((state.selectedWeek + 1).coerceAtMost(totalWeeks)) },
            enabled = state.selectedWeek < totalWeeks,
            style = MochiButtonStyle.Tonal,
            size = MochiButtonDefaults.IconSizeSmall,
            modifier = Modifier.semantics { contentDescription = "下一周" },
          ) {
            TguIcon(name = TguIconNames.CHEVRON_RIGHT, contentDescription = null, size = 18.dp)
          }

          MochiIconButton(
            onClick = { sheetController.showCustomCourseDialog = true },
            style = MochiButtonStyle.Tonal,
            size = MochiButtonDefaults.IconSizeSmall,
            modifier = Modifier.semantics { contentDescription = "添加自定义课程" },
          ) {
            TguIcon(name = TguIconNames.ADD, contentDescription = null, size = 18.dp)
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          MochiSegmentedControl(
            selectedIndex = if (gridView) 0 else 1,
            onSelect = { idx -> onSelectViewMode(idx == 0) },
            items = VIEW_MODE_LABELS,
            modifier = Modifier.weight(1f),
          )
          AnimatedVisibility(
            visible = state.selectedWeek != state.currentWeek,
            enter = if (motionPolicy.enableTagMotion) {
              fadeIn(TguMochiMotion.fadeIn) + scaleIn(TguMochiMotion.pop, initialScale = 0.86f)
            } else {
              fadeIn(snap())
            },
            exit = if (motionPolicy.enableTagMotion) {
              fadeOut(TguMochiMotion.fadeOut) + scaleOut(TguMochiMotion.quickSettle, targetScale = 0.86f)
            } else {
              fadeOut(snap())
            },
            label = "timetable_back_to_current_week",
          ) {
            MochiChip(
              label = "回本周",
              selected = true,
              onClick = { onSelectWeek(state.currentWeek) },
            )
          }
        }
      }
    }

    if (state.courses.isEmpty()) {
      item(key = "timetable_empty") {
        TguMochiEmptyState(
          title = "尚未导入课程表",
          message = "连接天工大教务系统即可自动同步本学期课表与作息时间。",
          iconName = TguIconNames.TIMETABLE,
          actionLabel = "立即同步课表",
          onAction = onRequestImport,
        )
      }
    } else {
      item(key = "timetable_content_stage") {
        TguMochiSegmentContent(
          targetState = gridView,
          direction = if (gridView) -1 else 1,
          label = "timetable_view_mode",
        ) { isGrid ->
          if (isGrid) {
            val renderGrid: @Composable (Int) -> Unit = { animatedWeek ->
          val animatedWeekCourses = remember(state.courses, animatedWeek) {
            state.courses.filter { it.isActiveInWeek(animatedWeek) }
          }
          val animatedStartDate = remember(state.effectiveWeekOneMondayIso, animatedWeek) {
            state.effectiveWeekOneMondayIso?.let { iso ->
              runCatching { LocalDate.parse(iso).plusWeeks((animatedWeek - 1).toLong()) }.getOrNull()
            }
          }
          val gridSurfaceColor = MochiDefaults.groupedContainer()
          MochiSurface(
            color = gridSurfaceColor,
            shape = MochiTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
              // Weekday Header Row with crisp "today" pill highlight
              Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.width(34.dp))
                (1..7).forEach { dow ->
                  val isToday = animatedWeek == state.currentWeek && dow == todayDow
                  val dateForCol = animatedStartDate?.plusDays((dow - 1).toLong())
                  Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Box(
                      modifier = Modifier
                        .clip(MochiCapsule)
                        .background(if (isToday) colors.primary else Color.Transparent)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                      contentAlignment = Alignment.Center,
                    ) {
                      Text(
                        text = DAY_SHORT_LABELS[dow - 1],
                        style = MochiTheme.textStyles.labelMedium.copy(
                          fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                          textAlign = TextAlign.Center,
                        ),
                        color = if (isToday) colors.onPrimary else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                      )
                    }
                    if (dateForCol != null) {
                      Text(
                        text = "${dateForCol.monthValue}/${dateForCol.dayOfMonth}",
                        style = MochiTheme.textStyles.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
                        color = if (isToday) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        softWrap = false,
                        minFontScale = 0.78f,
                      )
                    }
                  }
                }
              }

              Spacer(modifier = Modifier.height(6.dp))

              val maxPeriod = maxOf(
                state.bellSlots.maxOfOrNull { it.period } ?: 0,
                animatedWeekCourses.maxOfOrNull { it.endPeriod } ?: 0,
                10,
              )
              val cellHeight = if (layoutMode == TguLayoutMode.COMPACT_GRID) 48.dp else 54.dp
              val gridDividerColor = colors.outlineVariant.copy(alpha = 0.28f)
              val todayColumnTint = colors.primary.copy(alpha = 0.055f)
              val liveTimeProgressPeriod = remember(bellByPeriod, nowTime, maxPeriod) {
                computeLivePeriodPosition(bellByPeriod, nowTime, maxPeriod)
              }

              Row(modifier = Modifier.fillMaxWidth()) {
                // Period Axis
                Column(modifier = Modifier.width(34.dp)) {
                  (1..maxPeriod).forEach { period ->
                    val slot = bellByPeriod[period]
                    Column(
                      modifier = Modifier
                        .height(cellHeight)
                        .fillMaxWidth(),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.Center,
                    ) {
                      Text(
                        text = "$period",
                        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        minFontScale = 0.8f,
                      )
                      if (slot != null) {
                        Text(
                          text = slot.startTime,
                          style = MochiTheme.textStyles.labelSmall.copy(fontSize = 9.sp, fontFeatureSettings = "tnum"),
                          color = colors.onSurfaceVariant,
                          maxLines = 1,
                          softWrap = false,
                          minFontScale = 0.75f,
                        )
                      }
                    }
                  }
                }

                // 7 Day Columns: drawBehind grid + today wash, foreground drawWithContent live time indicator
                (1..7).forEach { dow ->
                  val isTodayCol = animatedWeek == state.currentWeek && dow == todayDow
                  val dayClusters = remember(animatedWeekCourses, dow) {
                    groupOverlappingSessions(animatedWeekCourses.filter { it.dayOfWeek == dow })
                  }
                  Box(
                    modifier = Modifier
                      .weight(1f)
                      .height(cellHeight * maxPeriod)
                      .drawBehind {
                        if (isTodayCol) {
                          drawRect(color = todayColumnTint, size = size)
                        }
                        val slotH = cellHeight.toPx()
                        val strokePx = 0.6.dp.toPx()
                        for (p in 1 until maxPeriod) {
                          val y = p * slotH
                          drawLine(
                            color = gridDividerColor,
                            start = Offset(2.dp.toPx(), y),
                            end = Offset(size.width - 2.dp.toPx(), y),
                            strokeWidth = strokePx,
                          )
                        }
                      }
                      .drawWithContent {
                        drawContent()
                        if (isTodayCol && liveTimeProgressPeriod != null) {
                          val slotH = cellHeight.toPx()
                          val dotRadius = 3.dp.toPx()
                          val y = (liveTimeProgressPeriod * slotH).coerceIn(
                            dotRadius,
                            (size.height - dotRadius).coerceAtLeast(dotRadius),
                          )
                          val startX = dotRadius
                          val endX = (size.width - 1.dp.toPx()).coerceAtLeast(startX)
                          val haloColor = gridSurfaceColor.copy(alpha = 0.88f)
                          drawLine(
                            color = haloColor,
                            start = Offset(startX, y),
                            end = Offset(endX, y),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                          )
                          drawCircle(
                            color = haloColor,
                            radius = dotRadius + 1.dp.toPx(),
                            center = Offset(startX, y),
                          )
                          drawLine(
                            color = colors.primary,
                            start = Offset(startX, y),
                            end = Offset(endX, y),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round,
                          )
                          drawCircle(
                            color = colors.primary,
                            radius = dotRadius,
                            center = Offset(startX, y),
                          )
                        }
                      },
                  ) {
                    dayClusters.forEach { cluster ->
                      val session = cluster.sessions.first()
                      val extraCount = cluster.sessions.size - 1
                      val topOffset = cellHeight * (cluster.minStartPeriod - 1).coerceAtLeast(0)
                      val span = (cluster.maxEndPeriod - cluster.minStartPeriod + 1).coerceAtLeast(1)
                      val tileHeight = cellHeight * span
                      val (bg, fg) = coursePalette[abs(session.courseCode.hashCode()) % coursePalette.size]
                      val pendingCount = cluster.sessions.sumOf { s -> courseLinkIndex.linksFor(s).pendingHomeworkCount }
                      val hasExam = cluster.sessions.any { s -> courseLinkIndex.linksFor(s).hasAnyExam }

                      Box(
                        modifier = Modifier
                          .padding(top = topOffset, start = 1.5.dp, end = 1.5.dp, bottom = 2.dp)
                          .fillMaxWidth()
                          .height(tileHeight - 2.dp)
                          .clip(tileShape)
                          .background(bg)
                          .drawBehind {
                            drawRect(
                              color = fg.copy(alpha = 0.42f),
                              topLeft = Offset.Zero,
                              size = Size(2.5.dp.toPx(), size.height),
                            )
                          }
                          .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = mochiPressIndication(shape = tileShape),
                          ) { openCourseInspector(cluster.sessions) }
                          .padding(start = 5.5.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                      ) {
                        val compactRoom = stripCampusName(session.locationDisplay)
                        Column(modifier = Modifier.fillMaxSize()) {
                          Text(
                            text = session.courseName,
                            style = MochiTheme.textStyles.labelSmall.copy(
                              fontSize = 10.sp,
                              lineHeight = 12.sp,
                              fontWeight = FontWeight.SemiBold,
                            ),
                            color = fg,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                          )
                          if (compactRoom.isNotBlank()) {
                            Spacer(modifier = Modifier.height(1.dp))
                            Text(
                              text = compactRoom,
                              style = MochiTheme.textStyles.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                              ),
                              color = fg.copy(alpha = 0.80f),
                              maxLines = 2,
                              overflow = TextOverflow.Ellipsis,
                            )
                          }
                        }
                        if (hasExam || pendingCount > 0) {
                          Box(
                            modifier = Modifier
                              .align(Alignment.TopEnd)
                              .padding(1.dp)
                              .size(5.dp)
                              .clip(CircleShape)
                              .background(if (hasExam) colors.error else colors.primary),
                          )
                        }
                        if (extraCount > 0) {
                          Box(
                            modifier = Modifier
                              .align(Alignment.BottomEnd)
                              .padding(1.dp)
                              .clip(badgeShape)
                              .background(semantic.warning)
                              .padding(horizontal = 4.dp, vertical = 1.dp),
                          ) {
                            Text(
                              text = "+$extraCount",
                              style = MochiTheme.textStyles.labelSmall.copy(
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                              ),
                              color = semantic.onWarning,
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
        // Render week grid directly without dual-grid AnimatedContent to eliminate week-switch jank/flash
        renderGrid(state.selectedWeek)
          } else {
            // Day Timeline View
            Column(
              modifier = Modifier.fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              MochiSegmentedControl(
                selectedIndex = (selectedDayOfWeek - 1).coerceIn(0, 6),
                onSelect = { idx ->
                  previousDayOfWeek = selectedDayOfWeek
                  selectedDayOfWeek = idx + 1
                },
                items = DAY_SHORT_LABELS,
                modifier = Modifier.fillMaxWidth(),
              )
              TguMochiSegmentContent(
                targetState = selectedDayOfWeek,
                direction = dayDirection,
                label = "timetable_day_timeline",
              ) { activeDay ->
                val daySessions = remember(weekCourses, activeDay) {
                  weekCourses.filter { it.dayOfWeek == activeDay }.sortedBy { it.startPeriod }
                }
                val dateLabel = weekStartDate?.plusDays((activeDay - 1).toLong())
                  ?.let { "${it.monthValue} 月 ${it.dayOfMonth} 日" }
                  .orEmpty()
                val isViewingToday = state.selectedWeek == state.currentWeek && activeDay == todayDow
                if (daySessions.isEmpty()) {
                  TguMochiEmptyState(
                    title = "当日无课",
                    message = "第 ${state.selectedWeek} 周 ${weekdayLabel(activeDay)}暂无排课。",
                    iconName = TguIconNames.TIMETABLE,
                  )
                } else {
                  val segmentedLists = LocalMochiSegmentedLists.current
                  TguMochiListSection(
                    header = "${weekdayLabel(activeDay)}${if (dateLabel.isNotBlank()) " · $dateLabel" else ""}",
                  ) {
                    daySessions.forEach { session ->
                      val startBell = bellByPeriod[session.startPeriod]
                      val endBell = bellByPeriod[session.endPeriod]
                      val timeValue = if (startBell != null && endBell != null) {
                        "${startBell.startTime}-${endBell.endTime}"
                      } else {
                        "第 ${session.startPeriod}-${session.endPeriod} 节"
                      }
                      val subtitle = listOfNotNull(
                        stripCampusName(session.locationDisplay).takeIf { it.isNotBlank() },
                        session.teacherName.takeIf { it.isNotBlank() },
                      ).joinToString(" · ").ifBlank { null }
                      val isOngoingNow = if (isViewingToday && startBell != null && endBell != null) {
                        val st = runCatching { LocalTime.parse(startBell.startTime) }.getOrNull()
                        val et = runCatching { LocalTime.parse(endBell.endTime) }.getOrNull()
                        st != null && et != null && !nowTime.isBefore(st) && !nowTime.isAfter(et)
                      } else {
                        false
                      }
                      val periodText = if (session.startPeriod == session.endPeriod) {
                        "${session.startPeriod}"
                      } else {
                        "${session.startPeriod}-${session.endPeriod}"
                      }
                      val useNativeSegmentedCircle = segmentedLists && !isOngoingNow
                      val leadingBadgeSize = if (segmentedLists) 40.dp else 34.dp
                      TguMochiListRow(
                        title = session.courseName,
                        subtitle = subtitle,
                        value = if (isOngoingNow) null else timeValue,
                        status = if (isOngoingNow) {
                          { TguMochiStatusChip(text = "上课中", tone = TguMochiTone.PRIMARY) }
                        } else {
                          null
                        },
                        leadingStyle = if (useNativeSegmentedCircle) {
                          MochiListLeadingStyle.Symbol
                        } else {
                          MochiListLeadingStyle.Tile
                        },
                        leadingSize = leadingBadgeSize,
                        leading = {
                          if (useNativeSegmentedCircle) {
                            Text(
                              text = periodText,
                              style = MochiTheme.textStyles.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                              ),
                              color = colors.onSecondaryContainer,
                              maxLines = 1,
                              softWrap = false,
                              minFontScale = 0.8f,
                            )
                          } else {
                            Box(
                              modifier = Modifier
                                .size(leadingBadgeSize)
                                .clip(CircleShape)
                                .background(
                                  if (isOngoingNow) colors.primaryContainer else colors.surfaceContainerHigh,
                                ),
                              contentAlignment = Alignment.Center,
                            ) {
                              Text(
                                text = periodText,
                                style = MochiTheme.textStyles.labelSmall.copy(
                                  fontWeight = FontWeight.SemiBold,
                                  fontFeatureSettings = "tnum",
                                ),
                                color = if (isOngoingNow) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                minFontScale = 0.8f,
                              )
                            }
                          }
                        },
                        chevron = true,
                        onClick = { openCourseInspector(listOf(session)) },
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

  // Isolate sheet visibility/payload state from TimetableTab's week grid & LazyColumn scope so
  // tapping a course block or week header never recomposes the schedule grid on frame 0.
  TimetableSheetHost(
    controller = sheetController,
    state = state,
    totalWeeks = totalWeeks,
    bellByPeriod = bellByPeriod,
    courseLinkIndex = courseLinkIndex,
    overriddenCourseIds = overriddenCourseIds,
    onSelectWeek = onSelectWeek,
    onCalibrateCurrentWeek = onCalibrateCurrentWeek,
    onSaveCourseOverride = onSaveCourseOverride,
    onDeleteCourseOverride = onDeleteCourseOverride,
    onRestoreOfficialCourse = onRestoreOfficialCourse,
    onWeekPickerOpenChange = onWeekPickerOpenChange,
  )
}

@Stable
private class TimetableSheetController {
  var showWeekPicker by mutableStateOf(false)
  var showCustomCourseDialog by mutableStateOf(false)
  var editingOverrideCourse by mutableStateOf<CourseSession?>(null)
  var inspectedCourses by mutableStateOf<List<CourseSession>>(emptyList())
  var inspectRequestSeq by mutableIntStateOf(0)
    private set

  fun inspectCourses(list: List<CourseSession>) {
    inspectRequestSeq++
    inspectedCourses = list
  }
}

@Composable
private fun TimetableSheetHost(
  controller: TimetableSheetController,
  state: TguHubUiState,
  totalWeeks: Int,
  bellByPeriod: Map<Int, com.togouni.core.model.BellSlot>,
  courseLinkIndex: TimetableCourseLinkIndex,
  overriddenCourseIds: Set<String>,
  onSelectWeek: (Int) -> Unit,
  onCalibrateCurrentWeek: (Int) -> Unit,
  onSaveCourseOverride: (JwxsCourseOverride) -> Unit,
  onDeleteCourseOverride: (String) -> Unit,
  onRestoreOfficialCourse: (String) -> Unit,
  onWeekPickerOpenChange: (Boolean) -> Unit,
) {
  val hasOpenSheet = controller.showWeekPicker || controller.inspectedCourses.isNotEmpty()
  LaunchedEffect(hasOpenSheet) { onWeekPickerOpenChange(hasOpenSheet) }
  DisposableEffect(Unit) { onDispose { onWeekPickerOpenChange(false) } }

  // Week Picker & Calibration Sheet
  TguMochiSheet(
    visible = controller.showWeekPicker,
    title = "选择教学周",
    onDismiss = { controller.showWeekPicker = false },
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
        (1..totalWeeks).forEach { week ->
          val label = if (week == state.currentWeek) "第 $week 周（本周）" else "第 $week 周"
          MochiChip(
            label = label,
            selected = week == state.selectedWeek,
            onClick = {
              onSelectWeek(week)
              controller.showWeekPicker = false
            },
          )
        }
      }

      if (state.selectedWeek != state.currentWeek) {
        MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
          MochiButton(
            onClick = {
              onSelectWeek(state.currentWeek)
              controller.showWeekPicker = false
            },
            style = MochiButtonStyle.Tonal,
            modifier = Modifier.weight(1f),
          ) {
            Text("回到第 ${state.currentWeek} 周", maxLines = 1, softWrap = false)
          }
          MochiButton(
            onClick = {
              onCalibrateCurrentWeek(state.selectedWeek)
              controller.showWeekPicker = false
            },
            style = MochiButtonStyle.Filled,
            modifier = Modifier.weight(1f),
          ) {
            Text("设为本周", maxLines = 1, softWrap = false)
          }
        }
      }
    }
  }

  // Payload-retaining Course Detail Sheet (zero blank-body flash on close, interruptible re-open)
  TguMochiPayloadSheet(
    value = controller.inspectedCourses.takeIf { it.isNotEmpty() },
    requestKey = controller.inspectRequestSeq,
    title = { list ->
      if (list.size > 1) "该时段共 ${list.size} 门课程" else "课程详情"
    },
    onDismiss = { controller.inspectedCourses = emptyList() },
  ) { displayCourses ->
    val isOverlap = displayCourses.size > 1
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      if (!isOverlap) {
        val c = displayCourses.first()
        val startBell = bellByPeriod[c.startPeriod]
        val endBell = bellByPeriod[c.endPeriod]
        val heroTime = if (startBell != null && endBell != null) {
          "${weekdayLabel(c.dayOfWeek)} ${startBell.startTime}-${endBell.endTime}"
        } else {
          "${weekdayLabel(c.dayOfWeek)} 第 ${c.startPeriod}-${c.endPeriod} 节"
        }
        val heroSubtitle = listOfNotNull(
          stripCampusName(c.locationDisplay).takeIf { it.isNotBlank() },
          c.teacherName.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { null }
        TguMochiSheetHeroStage(
          eyebrow = heroTime,
          eyebrowTone = TguMochiTone.PRIMARY,
          headline = c.courseName,
          subtitle = heroSubtitle,
        )
      }

      displayCourses.forEach { c ->
        val courseLinks = courseLinkIndex.linksFor(c)
        val startBell = bellByPeriod[c.startPeriod]
        val endBell = bellByPeriod[c.endPeriod]
        val timeDetail = buildString {
          append("${weekdayLabel(c.dayOfWeek)} 第 ${c.startPeriod}-${c.endPeriod} 节")
          if (startBell != null && endBell != null) {
            append("（${startBell.startTime}-${endBell.endTime}）")
          }
        }

        TguMochiListSection(header = if (isOverlap) c.courseName else "课程信息") {
          TguMochiListRow(title = "时间", value = timeDetail)
          TguMochiListRow(title = "地点", value = c.locationDisplay.ifBlank { "地点待定" })
          TguMochiListRow(title = "教师", value = c.teacherName.ifBlank { "教师待定" })
          TguMochiListRow(title = "周次", value = c.weekDescription.ifBlank { "全学期" })
          if (c.credit > 0.0 || c.propertyName.isNotBlank()) {
            TguMochiListRow(
              title = "学分与性质",
              value = listOfNotNull(
                c.credit.takeIf { it > 0.0 }?.let { "$it 学分" },
                c.propertyName.takeIf { it.isNotBlank() },
              ).joinToString(" · "),
            )
          }
        }

        if (courseLinks.jwxsExams.isNotEmpty() || courseLinks.chaoxingExams.isNotEmpty()) {
          TguMochiListSection(header = "关联考试安排") {
            courseLinks.jwxsExams.take(2).forEach { ex ->
              TguMochiListRow(
                title = ex.timeText.ifBlank { "考试时间待定" },
                subtitle = ex.place.takeIf(String::isNotBlank),
                value = ex.seat.takeIf(String::isNotBlank)?.let { "座 $it" },
              )
            }
            courseLinks.chaoxingExams.take(3).forEach { cxEx ->
              TguMochiListRow(
                title = cxEx.title,
                subtitle = cxEx.timeText.takeIf(String::isNotBlank),
                value = cxEx.sourceLabel,
              )
            }
          }
        }

        if (courseLinks.pendingHomeworks.isNotEmpty()) {
          TguMochiListSection(header = "待交作业（${courseLinks.pendingHomeworks.size} 项）") {
            courseLinks.pendingHomeworks.take(3).forEach { todo ->
              TguMochiListRow(
                title = todo.title,
                value = todo.deadlineText.takeIf(String::isNotBlank),
              )
            }
          }
        }

        MochiButton(
          onClick = {
            controller.editingOverrideCourse = c
            controller.inspectedCourses = emptyList()
          },
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(if (c.id.startsWith("custom_")) "管理自定义课程" else "调课或备注")
        }
      }
    }
  }

  TimetableCustomCourseDialog(
    visible = controller.showCustomCourseDialog,
    defaultWeek = state.selectedWeek,
    totalWeeks = totalWeeks,
    onDismiss = { controller.showCustomCourseDialog = false },
    onSaveOverride = onSaveCourseOverride,
  )

  TimetableCourseOverrideDialog(
    course = controller.editingOverrideCourse,
    hasExistingOverrides = controller.editingOverrideCourse?.id?.let { it in overriddenCourseIds } == true,
    onDismiss = { controller.editingOverrideCourse = null },
    onSaveOverride = onSaveCourseOverride,
    onDeleteOverride = onDeleteCourseOverride,
    onRestoreOfficialCourse = onRestoreOfficialCourse,
  )
}

/**
 * Maps current wall-clock time onto continuous period units `[0f, maxPeriod.toFloat()]`
 * so the week grid can draw a subtle live current-time line across today's column.
 */
private fun computeLivePeriodPosition(
  bellByPeriod: Map<Int, com.togouni.core.model.BellSlot>,
  now: LocalTime,
  maxPeriod: Int,
): Float? {
  val parsed = (1..maxPeriod).mapNotNull { p ->
    val slot = bellByPeriod[p] ?: return@mapNotNull null
    val start = runCatching { LocalTime.parse(slot.startTime) }.getOrNull() ?: return@mapNotNull null
    val end = runCatching { LocalTime.parse(slot.endTime) }.getOrNull() ?: return@mapNotNull null
    Triple(p, start, end)
  }
  if (parsed.isEmpty()) return null
  if (now.isBefore(parsed.first().second) || now.isAfter(parsed.last().third)) return null
  for (i in parsed.indices) {
    val (period, start, end) = parsed[i]
    if (!now.isBefore(start) && !now.isAfter(end)) {
      val total = Duration.between(start, end).toMinutes().coerceAtLeast(1L).toFloat()
      val elapsed = Duration.between(start, now).toMinutes().coerceAtLeast(0L).toFloat()
      return (period - 1) + (elapsed / total).coerceIn(0f, 1f)
    }
    if (i + 1 < parsed.size) {
      val nextStart = parsed[i + 1].second
      if (now.isAfter(end) && now.isBefore(nextStart)) {
        return period.toFloat()
      }
    }
  }
  return null
}
