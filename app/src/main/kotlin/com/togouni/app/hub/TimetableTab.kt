package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.AssignmentLate
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.core.designsystem.components.LocalTguSurfaceVisualStyle
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.app.timetable.TimetableCourseOverrideDialog
import com.togouni.app.timetable.TimetableCustomCourseDialog
import com.togouni.core.model.CourseSession
import com.togouni.core.model.JwxsCourseOverride
import com.togouni.core.model.TimetableCourseLinkIndex
import java.time.LocalDate
import java.time.ZoneId

private val TIMETABLE_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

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

@OptIn(ExperimentalMaterial3Api::class)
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

  val gridView = state.timetableGridView
  val todayDate = LocalDate.now(TIMETABLE_CHINA_ZONE)
  var selectedDayOfWeek by remember { mutableIntStateOf(todayDate.dayOfWeek.value) }
  var showWeekPicker by remember { mutableStateOf(false) }
  var showCustomCourseDialog by remember { mutableStateOf(false) }
  var editingOverrideCourse by remember { mutableStateOf<CourseSession?>(null) }
  var inspectedCourses by remember { mutableStateOf<List<CourseSession>>(emptyList()) }
  val todayDow = todayDate.dayOfWeek.value
  val view = LocalView.current
  val tier = LocalTguPerformanceTier.current
  val hasOpenSheet = showWeekPicker || inspectedCourses.isNotEmpty()

  LaunchedEffect(hasOpenSheet) {
    onWeekPickerOpenChange(hasOpenSheet)
  }
  DisposableEffect(Unit) {
    onDispose { onWeekPickerOpenChange(false) }
  }

  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  val visualStyle = LocalTguSurfaceVisualStyle.current
  val semantic = MaterialTheme.tguSemanticColors
  val colorScheme = MaterialTheme.colorScheme
  val coursePalette = remember(isDark, colorScheme, semantic) {
    listOf(
      colorScheme.primaryContainer to colorScheme.onPrimaryContainer,
      colorScheme.secondaryContainer to colorScheme.onSecondaryContainer,
      colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer,
      semantic.infoContainer to semantic.onInfoContainer,
      semantic.successContainer to semantic.onSuccessContainer,
    )
  }
  val headerBarSurfaceColor = if (visualStyle.wallpaperActive) {
    colorScheme.surfaceContainerHigh.copy(alpha = (visualStyle.cardOpacity + 0.08f).coerceIn(0.62f, 0.96f))
  } else {
    colorScheme.surfaceContainerHigh
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Sleek compact week selector bar + Week / Day View segmented switch
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(22.dp),
          color = headerBarSurfaceColor,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelectWeek((state.selectedWeek - 1).coerceAtLeast(1))
              },
              enabled = state.selectedWeek > 1,
              modifier = Modifier
                .width(34.dp)
                .height(42.dp),
            ) {
              Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一周", modifier = Modifier.size(20.dp))
            }

            Box(
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(16.dp))
                .tguBounceClick(pressedScale = 0.96f) { showWeekPicker = true }
                .padding(vertical = 3.dp, horizontal = 2.dp),
              contentAlignment = Alignment.Center,
            ) {
              AnimatedContent(
                targetState = state.selectedWeek,
                transitionSpec = {
                  TguMotion.horizontalCarouselTransition(forward = targetState >= initialState)
                },
                label = "timetable_week_title",
              ) { targetWeek ->
                val isCurrentWeek = targetWeek == state.currentWeek
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Center,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                  ) {
                    Text(
                      text = "第${targetWeek}周",
                      style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 16.sp,
                      ),
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      softWrap = false,
                    )
                    Icon(
                      imageVector = Icons.Rounded.ArrowDropDown,
                      contentDescription = "选择周次",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(16.dp),
                    )
                  }
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    if (isCurrentWeek) {
                      Box(
                        modifier = Modifier
                          .size(5.dp)
                          .clip(CircleShape)
                          .background(MaterialTheme.colorScheme.primary),
                      )
                    }
                    Text(
                      text = if (isCurrentWeek) "本周" else "非本周",
                      style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                      ),
                      color = if (isCurrentWeek) {
                        MaterialTheme.colorScheme.primary
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      },
                      maxLines = 1,
                      softWrap = false,
                    )
                  }
                }
              }
            }

            IconButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelectWeek((state.selectedWeek + 1).coerceAtMost(totalWeeks))
              },
              enabled = state.selectedWeek < totalWeeks,
              modifier = Modifier
                .width(34.dp)
                .height(42.dp),
            ) {
              Icon(Icons.Rounded.ChevronRight, contentDescription = "下一周", modifier = Modifier.size(20.dp))
            }
          }
        }

        // Draw-phase dimensionless sliding pill switch for Week / Day View
        TimetableViewModeSwitch(
          gridView = gridView,
          containerColor = headerBarSurfaceColor,
          tier = tier,
          onSelectViewMode = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onSelectViewMode(it)
          },
        )

        // Compact "+ Custom Course" trigger
        Surface(
          shape = RoundedCornerShape(22.dp),
          color = headerBarSurfaceColor,
          contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
          IconButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              showCustomCourseDialog = true
            },
            modifier = Modifier.size(46.dp),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = "添加自定义课程", modifier = Modifier.size(20.dp))
          }
        }
      }
    }

    if (state.courses.isEmpty()) {
      item {
        TguBentoCard {
          Text("尚未导入本学期课表", style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(8.dp))
          FilledTonalButton(onClick = onRequestImport) {
            Text("登录教务导入课表")
          }
        }
      }
    }

    item(key = "timetable_mode_body") {
      AnimatedContent(
        targetState = gridView,
        transitionSpec = { TguMotion.viewModeSwapTransition(toGrid = targetState) },
        label = "timetable_view_mode",
      ) { isGridMode ->
        if (isGridMode) {
          // 7-day × 10-period Weekly Grid with directional week-switch TguMotion animation
          AnimatedContent(
            targetState = state.selectedWeek,
            transitionSpec = {
              TguMotion.horizontalCarouselTransition(forward = targetState >= initialState)
            },
            label = "timetable_week_grid",
          ) { animatedWeek ->
            val animatedWeekCourses = remember(state.courses, animatedWeek) {
              state.courses.filter { it.isActiveInWeek(animatedWeek) }
            }
            val animatedWeekStartDate = remember(state.effectiveWeekOneMondayIso, animatedWeek) {
              state.effectiveWeekOneMondayIso?.let { iso ->
                runCatching { LocalDate.parse(iso).plusWeeks((animatedWeek - 1).toLong()) }.getOrNull()
              }
            }
            TguBentoCard(contentPadding = 10.dp) {
              // Weekday Header Row (with live dates when weekStartDate is resolved)
              Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.width(34.dp))
                (1..7).forEach { dow ->
                  val isToday = dow == todayDow && animatedWeek == state.currentWeek
                  val dateForCol = animatedWeekStartDate?.plusDays((dow - 1).toLong())
                  Column(
                    modifier = Modifier
                      .weight(1f)
                      .clip(RoundedCornerShape(8.dp))
                      .background(
                        if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                      )
                      .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    Text(
                      text = listOf("一", "二", "三", "四", "五", "六", "日")[dow - 1],
                      style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                      ),
                      color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                      textAlign = TextAlign.Center,
                    )
                    if (dateForCol != null) {
                      Text(
                        text = "${dateForCol.monthValue}/${dateForCol.dayOfMonth}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                      )
                    }
                  }
                }
              }

              Spacer(modifier = Modifier.height(4.dp))

              // Dynamic Period Rows (supports >10 evening periods without clipping + overlap clusters)
              val maxPeriod = maxOf(
                state.bellSlots.maxOfOrNull { it.period } ?: 0,
                animatedWeekCourses.maxOfOrNull { it.endPeriod } ?: 0,
                10,
              )
              val cellHeight = if (layoutMode == TguLayoutMode.COMPACT_GRID) 48.dp else 56.dp
              Row(modifier = Modifier.fillMaxWidth()) {
                // Left Period Axis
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
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                      if (slot != null) {
                        Text(
                          text = slot.startTime,
                          style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }

                // 7 Day Columns (empty grid cells rendered via single drawBehind pass -> 0 extra LayoutNodes)
                val emptySlotColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                  alpha = if (isDark) 0.42f else 0.30f,
                )
                (1..7).forEach { dow ->
                  val dayClusters = remember(animatedWeekCourses, dow) {
                    groupOverlappingSessions(animatedWeekCourses.filter { it.dayOfWeek == dow })
                  }
                  Box(
                    modifier = Modifier
                      .weight(1f)
                      .height(cellHeight * maxPeriod)
                      .drawBehind {
                        val slotH = cellHeight.toPx()
                        val pad = 1.5.dp.toPx()
                        val radius = 8.dp.toPx()
                        val corner = CornerRadius(radius, radius)
                        val w = (size.width - pad * 2f).coerceAtLeast(0f)
                        val h = (slotH - pad * 2f).coerceAtLeast(0f)
                        for (p in 0 until maxPeriod) {
                          drawRoundRect(
                            color = emptySlotColor,
                            topLeft = Offset(pad, p * slotH + pad),
                            size = Size(w, h),
                            cornerRadius = corner,
                          )
                        }
                      },
                  ) {
                    // Course tiles positioned by cluster span with +N overlap badge
                    dayClusters.forEach { cluster ->
                      val session = cluster.sessions.first()
                      val extraCount = cluster.sessions.size - 1
                      val topOffset = cellHeight * (cluster.minStartPeriod - 1).coerceAtLeast(0)
                      val span = (cluster.maxEndPeriod - cluster.minStartPeriod + 1).coerceAtLeast(1)
                      val tileHeight = cellHeight * span
                      val (bg, fg) = coursePalette[kotlin.math.abs(session.courseCode.hashCode()) % coursePalette.size]
                      val pendingCount = cluster.sessions.sumOf { s ->
                        courseLinkIndex.linksFor(s).pendingHomeworkCount
                      }
                      val hasExam = cluster.sessions.any { s ->
                        courseLinkIndex.linksFor(s).hasAnyExam
                      }
                      Box(
                        modifier = Modifier
                          .padding(top = topOffset, start = 1.5.dp, end = 1.5.dp, bottom = 2.dp)
                          .fillMaxWidth()
                          .height(tileHeight - 2.dp)
                          .clip(RoundedCornerShape(10.dp))
                          .background(bg)
                          .drawBehind {
                            val barW = 2.5.dp.toPx()
                            val vPad = 5.dp.toPx()
                            drawRoundRect(
                              color = fg.copy(alpha = 0.45f),
                              topLeft = Offset(1.5.dp.toPx(), vPad),
                              size = Size(barW, (size.height - vPad * 2f).coerceAtLeast(0f)),
                              cornerRadius = CornerRadius(barW, barW),
                            )
                          }
                          .tguBounceClick(pressedScale = 0.96f) { inspectedCourses = cluster.sessions }
                          .padding(start = 6.dp, end = 3.dp, top = 4.dp, bottom = 4.dp),
                      ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                          Text(
                            text = session.courseName,
                            style = MaterialTheme.typography.labelSmall.copy(
                              fontSize = 10.sp,
                              lineHeight = 12.sp,
                              fontWeight = FontWeight.SemiBold,
                            ),
                            color = fg,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                          )
                          if (session.locationDisplay.isNotBlank()) {
                            Spacer(modifier = Modifier.height(1.dp))
                            Text(
                              text = "@${session.locationDisplay}",
                              style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                              ),
                              color = fg.copy(alpha = 0.8f),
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
                              .size(6.dp)
                              .clip(CircleShape)
                              .background(if (hasExam) MaterialTheme.colorScheme.error else semantic.warning),
                          )
                        }
                        if (extraCount > 0) {
                          Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = semantic.warning,
                            contentColor = semantic.onWarning,
                            modifier = Modifier
                              .align(Alignment.BottomEnd)
                              .padding(1.dp),
                          ) {
                            Text(
                              text = "+$extraCount",
                              style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                              ),
                              modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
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
        } else {
          // Day View: 7-day weekday strip + TguMotion directional course timeline
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Draw-phase sliding 7-day strip (replaces 28 animateColorAsState instances)
            val sliderIndexState = animateFloatAsState(
              targetValue = (selectedDayOfWeek - 1).toFloat(),
              animationSpec = if (tier == VisualPerformanceTier.LITE) {
                tween(0)
              } else {
                tween(220, easing = FastOutSlowInEasing)
              },
              label = "day_strip_slider",
            )
            val stripSurfaceColor = if (visualStyle.wallpaperActive) {
              colorScheme.surfaceContainerLow.copy(alpha = (visualStyle.cardOpacity + 0.08f).coerceIn(0.62f, 0.96f))
            } else {
              colorScheme.surfaceContainerLow
            }
            val activePillColor = colorScheme.primary
            val todayHintColor = colorScheme.primaryContainer.copy(alpha = 0.65f)
            val showTodayHint = state.selectedWeek == state.currentWeek
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = stripSurfaceColor,
              contentColor = colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(5.dp)
                  .drawBehind {
                    val segCount = 7
                    val gap = 3.dp.toPx()
                    val segW = (size.width - gap * (segCount - 1)) / segCount
                    val radius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    if (showTodayHint) {
                      val todayLeft = (todayDow - 1) * (segW + gap)
                      drawRoundRect(
                        color = todayHintColor,
                        topLeft = Offset(todayLeft, 0f),
                        size = Size(segW, size.height),
                        cornerRadius = radius,
                      )
                    }
                    val activeLeft = sliderIndexState.value * (segW + gap)
                    drawRoundRect(
                      color = activePillColor,
                      topLeft = Offset(activeLeft, 0f),
                      size = Size(segW, size.height),
                      cornerRadius = radius,
                    )
                  },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
              ) {
                (1..7).forEach { dow ->
                  val isSelected = selectedDayOfWeek == dow
                  val isToday = dow == todayDow && showTodayHint
                  val dateForDay = weekStartDate?.plusDays((dow - 1).toLong())
                  val hasClasses = weekCourses.any { it.dayOfWeek == dow }
                  val titleColor = when {
                    isSelected -> colorScheme.onPrimary
                    isToday -> colorScheme.primary
                    else -> colorScheme.onSurfaceVariant
                  }
                  val dateColor = if (isSelected) colorScheme.onPrimary else colorScheme.onSurfaceVariant
                  val dotColor = when {
                    !hasClasses -> Color.Transparent
                    isSelected -> colorScheme.onPrimary
                    else -> colorScheme.primary
                  }
                  Column(
                    modifier = Modifier
                      .weight(1f)
                      .clip(RoundedCornerShape(14.dp))
                      .clickable {
                        if (selectedDayOfWeek != dow) {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          selectedDayOfWeek = dow
                        }
                      }
                      .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    Text(
                      text = listOf("一", "二", "三", "四", "五", "六", "日")[dow - 1],
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = titleColor,
                    )
                    if (dateForDay != null) {
                      Spacer(modifier = Modifier.height(2.dp))
                      Text(
                        text = "${dateForDay.dayOfMonth}",
                        style = MaterialTheme.typography.labelSmall,
                        color = dateColor,
                      )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                      modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                    )
                  }
                }
              }
            }

            AnimatedContent(
              targetState = state.selectedWeek to selectedDayOfWeek,
              transitionSpec = {
                val targetIndex = targetState.first * 10 + targetState.second
                val initialIndex = initialState.first * 10 + initialState.second
                TguMotion.horizontalCarouselTransition(forward = targetIndex >= initialIndex)
              },
              label = "timetable_day_timeline",
            ) { (animatedWeek, animatedDow) ->
              val dayCourses = remember(state.courses, animatedWeek, animatedDow) {
                state.courses
                  .filter { it.isActiveInWeek(animatedWeek) && it.dayOfWeek == animatedDow }
                  .sortedBy { it.startPeriod }
              }

              if (dayCourses.isEmpty()) {
                TguBentoCard(contentPadding = 24.dp) {
                  Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    Surface(
                      shape = CircleShape,
                      color = MaterialTheme.colorScheme.surfaceContainerHigh,
                      contentColor = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(46.dp),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.Rounded.EventAvailable,
                          contentDescription = null,
                          modifier = Modifier.size(24.dp),
                        )
                      }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                      text = "第 $animatedWeek 周 · ${weekdayLabel(animatedDow)}无课",
                      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                      text = "点击右上角 + 可添加自定义日程或实验安排",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  dayCourses.forEach { session ->
                    val startBell = bellByPeriod[session.startPeriod]
                    val endBell = bellByPeriod[session.endPeriod]
                    val (bg, fg) = coursePalette[kotlin.math.abs(session.courseCode.hashCode()) % coursePalette.size]
                    val courseLinks = courseLinkIndex.linksFor(session)
                    val pendingCount = courseLinks.pendingHomeworkCount
                    val hasExam = courseLinks.hasAnyExam

                    TguBentoCard(
                      contentPadding = if (layoutMode == TguLayoutMode.COMPACT_GRID) 14.dp else 16.dp,
                      onClick = { inspectedCourses = listOf(session) },
                    ) {
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        // Left semantic accent bar (Bento 2.0 ticket style)
                        Box(
                          modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(fg.copy(alpha = 0.78f)),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        // Compact monospace time column
                        Column(
                          modifier = Modifier.width(56.dp),
                          horizontalAlignment = Alignment.Start,
                        ) {
                          Text(
                            text = startBell?.startTime ?: "第${session.startPeriod}节",
                            style = MaterialTheme.typography.titleSmall.copy(
                              fontFamily = FontFamily.Monospace,
                              fontWeight = FontWeight.ExtraBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                          )
                          Text(
                            text = endBell?.endTime ?: "第${session.endPeriod}节",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                          )
                          Spacer(modifier = Modifier.height(4.dp))
                          Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = bg,
                            contentColor = fg,
                          ) {
                            Text(
                              text = "${session.startPeriod}-${session.endPeriod}节",
                              style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                              ),
                              modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                              maxLines = 1,
                              softWrap = false,
                            )
                          }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                          modifier = Modifier.weight(1f),
                          verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                          Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                          ) {
                            Text(
                              text = session.courseName,
                              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                              color = MaterialTheme.colorScheme.onSurface,
                              maxLines = 2,
                              overflow = TextOverflow.Ellipsis,
                              modifier = Modifier.weight(1f),
                            )
                            if (hasExam || pendingCount > 0) {
                              Spacer(modifier = Modifier.width(6.dp))
                              Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                              ) {
                                if (hasExam) {
                                  Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                  ) {
                                    Text(
                                      text = "有考试",
                                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                      maxLines = 1,
                                      softWrap = false,
                                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                  }
                                }
                                if (pendingCount > 0) {
                                  Surface(
                                    shape = CircleShape,
                                    color = semantic.warningContainer,
                                    contentColor = semantic.onWarningContainer,
                                  ) {
                                    Text(
                                      text = "$pendingCount 待交",
                                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                      maxLines = 1,
                                      softWrap = false,
                                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                  }
                                }
                              }
                            }
                          }
                          if (session.locationDisplay.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                              Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                              )
                              Spacer(modifier = Modifier.width(4.dp))
                              Text(
                                text = session.locationDisplay,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                              )
                            }
                          }
                          val metaLine = listOfNotNull(
                            session.teacherName.takeIf { it.isNotBlank() },
                            session.weekDescription.takeIf { it.isNotBlank() },
                          ).joinToString(" · ")
                          if (metaLine.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                              Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                              )
                              Spacer(modifier = Modifier.width(4.dp))
                              Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
        }
      }
    }
  }

  // Clean 5-column Week Picker Bottom Sheet (+ 1-tap Current Week calibration)
  if (showWeekPicker) {
    var calibrateMode by remember { mutableStateOf(false) }
    TguModalBottomSheet(
      onDismissRequest = { showWeekPicker = false },
      heightMode = TguSheetHeightMode.COMPACT_CONTENT,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (calibrateMode) "点击实际「本周」完成校准" else "选择教学周",
              style = MaterialTheme.typography.titleLarge,
            )
            Text(
              text = "当前判定为第 ${state.currentWeek} 周",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (!calibrateMode && state.selectedWeek != state.currentWeek) {
            FilledTonalButton(
              onClick = {
                onSelectWeek(state.currentWeek)
                showWeekPicker = false
              },
            ) {
              Icon(Icons.Rounded.Today, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("回到本周")
            }
          }
        }

        val weekRows = (1..totalWeeks).toList().chunked(5)
        weekRows.forEach { rowWeeks ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            rowWeeks.forEach { week ->
              val isSelected = week == state.selectedWeek
              val isCurrent = week == state.currentWeek
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = when {
                  isSelected -> MaterialTheme.colorScheme.primary
                  isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                  else -> MaterialTheme.colorScheme.surfaceContainer
                },
                contentColor = when {
                  isSelected -> MaterialTheme.colorScheme.onPrimary
                  isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                  else -> MaterialTheme.colorScheme.onSurface
                },
                border = if (isCurrent && !isSelected) {
                  BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                } else {
                  null
                },
                modifier = Modifier
                  .weight(1f)
                  .height(54.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .clickable {
                    if (calibrateMode) {
                      onCalibrateCurrentWeek(week)
                    } else {
                      onSelectWeek(week)
                    }
                    showWeekPicker = false
                  },
              ) {
                Column(
                  modifier = Modifier.fillMaxSize(),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.Center,
                ) {
                  Text(
                    text = "$week",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                  )
                  if (isCurrent) {
                    Text(
                      text = "本周",
                      style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                      color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }
            }
            repeat(5 - rowWeeks.size) {
              Spacer(modifier = Modifier.weight(1f))
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (calibrateMode) "请点击上方实际所在的周次" else "若校历有偏移，可一键校准本周",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          Spacer(modifier = Modifier.width(8.dp))
          OutlinedButton(onClick = { calibrateMode = !calibrateMode }) {
            Text(if (calibrateMode) "取消校准" else "校准本周")
          }
        }
      }
    }
  }

  // Structured Bento 2.0 Course Detail Bottom Sheet (single or overlapping courses)
  if (inspectedCourses.isNotEmpty()) {
    val isOverlap = inspectedCourses.size > 1
    TguModalBottomSheet(
      onDismissRequest = { inspectedCourses = emptyList() },
      heightMode = TguSheetHeightMode.COMPACT_CONTENT,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 16.dp)
          .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (isOverlap) "该时段共有 ${inspectedCourses.size} 门重叠课程" else inspectedCourses.first().courseName,
              style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (!isOverlap) {
              val first = inspectedCourses.first()
              val meta = listOfNotNull(
                first.credit.takeIf { it > 0.0 }?.let { "${it} 学分" },
                first.propertyName.takeIf { it.isNotBlank() },
              ).joinToString(" · ")
              if (meta.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                  text = meta,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
          TextButton(onClick = { inspectedCourses = emptyList() }) {
            Text("关闭")
          }
        }

        inspectedCourses.forEach { c ->
          val courseLinks = courseLinkIndex.linksFor(c)
          val matchedTodos = courseLinks.pendingHomeworks
          val matchedJwxsExams = courseLinks.jwxsExams
          val matchedChaoxingExams = courseLinks.chaoxingExams
          val (_, fg) = coursePalette[kotlin.math.abs(c.courseCode.hashCode()) % coursePalette.size]
          val startBell = bellByPeriod[c.startPeriod]
          val endBell = bellByPeriod[c.endPeriod]
          val timeDetail = buildString {
            append("${weekdayLabel(c.dayOfWeek)} 第 ${c.startPeriod}-${c.endPeriod} 节")
            if (startBell != null && endBell != null) {
              append("（${startBell.startTime}-${endBell.endTime}）")
            }
          }

          Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (isOverlap) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Box(
                    modifier = Modifier
                      .width(4.dp)
                      .height(18.dp)
                      .clip(CircleShape)
                      .background(fg),
                  )
                  Text(
                    text = c.courseName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                  )
                }
              }

              CourseDetailMetaRow(Icons.Rounded.Schedule, timeDetail)
              CourseDetailMetaRow(Icons.Rounded.LocationOn, c.locationDisplay.ifBlank { "地点待定" })
              CourseDetailMetaRow(Icons.Rounded.Person, c.teacherName.ifBlank { "教师待定" })
              CourseDetailMetaRow(
                Icons.Rounded.CalendarToday,
                listOfNotNull(
                  c.weekDescription.ifBlank { "全学期" },
                  if (isOverlap) "${c.credit} 学分 · ${c.propertyName}" else null,
                ).joinToString(" · "),
              )

              if (matchedJwxsExams.isNotEmpty() || matchedChaoxingExams.isNotEmpty()) {
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                  contentColor = MaterialTheme.colorScheme.onErrorContainer,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Text(
                      text = "考试安排",
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    matchedJwxsExams.take(2).forEach { ex ->
                      val place = listOfNotNull(
                        ex.place.takeIf(String::isNotBlank),
                        ex.seat.takeIf(String::isNotBlank)?.let { "座 $it" },
                      ).joinToString(" · ")
                      Text(
                        text = "• ${ex.timeText.ifBlank { "时间待定" }}${if (place.isNotBlank()) " · $place" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                      )
                    }
                    matchedChaoxingExams.take(3).forEach { cxEx ->
                      val meta = listOfNotNull(
                        cxEx.timeText.takeIf(String::isNotBlank),
                        cxEx.placeText.takeIf(String::isNotBlank),
                      ).joinToString(" · ")
                      Text(
                        text = "• [${cxEx.sourceLabel}] ${cxEx.title}${if (meta.isNotBlank()) "（$meta）" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                      )
                    }
                  }
                }
              }

              if (matchedTodos.isNotEmpty()) {
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = semantic.warningContainer.copy(alpha = 0.72f),
                  contentColor = semantic.onWarningContainer,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                      Icon(Icons.Rounded.AssignmentLate, contentDescription = null, modifier = Modifier.size(14.dp))
                      Text(
                        text = "学习通待交作业（${matchedTodos.size} 项）",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                      )
                    }
                    matchedTodos.take(3).forEach { todo ->
                      Text(
                        text = "• ${todo.title}${todo.deadlineText.takeIf(String::isNotBlank)?.let { "（$it）" }.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                      )
                    }
                  }
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
              ) {
                FilledTonalButton(
                  onClick = {
                    editingOverrideCourse = c
                    inspectedCourses = emptyList()
                  },
                  shape = RoundedCornerShape(14.dp),
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                  Icon(Icons.Rounded.EditCalendar, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = if (c.id.startsWith("custom_")) "管理自定义课" else "调课 / 备注 / 隐藏",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCustomCourseDialog) {
    TimetableCustomCourseDialog(
      defaultWeek = state.selectedWeek,
      totalWeeks = totalWeeks,
      onDismiss = { showCustomCourseDialog = false },
      onSaveOverride = onSaveCourseOverride,
    )
  }

  editingOverrideCourse?.let { target ->
    TimetableCourseOverrideDialog(
      course = target,
      hasExistingOverrides = target.id in overriddenCourseIds,
      onDismiss = { editingOverrideCourse = null },
      onSaveOverride = onSaveCourseOverride,
      onDeleteOverride = onDeleteCourseOverride,
      onRestoreOfficialCourse = onRestoreOfficialCourse,
    )
  }
}

@Composable
private fun CourseDetailMetaRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  text: String,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(16.dp),
    )
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun TimetableViewModeSwitch(
  gridView: Boolean,
  containerColor: Color,
  tier: VisualPerformanceTier,
  onSelectViewMode: (Boolean) -> Unit,
) {
  val sliderFraction = animateFloatAsState(
    targetValue = if (gridView) 0f else 1f,
    animationSpec = if (tier == VisualPerformanceTier.LITE) {
      tween(0)
    } else {
      tween(200, easing = FastOutSlowInEasing)
    },
    label = "timetable_view_slider",
  )
  val activeBg = MaterialTheme.colorScheme.primaryContainer
  val activeFg = MaterialTheme.colorScheme.onPrimaryContainer
  val inactiveFg = MaterialTheme.colorScheme.onSurfaceVariant

  Surface(
    shape = RoundedCornerShape(22.dp),
    color = containerColor,
    contentColor = MaterialTheme.colorScheme.onSurface,
  ) {
    Row(
      modifier = Modifier
        .padding(3.dp)
        .drawBehind {
          val segW = size.width / 2f
          val left = segW * sliderFraction.value
          val radius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
          drawRoundRect(
            color = activeBg,
            topLeft = Offset(left, 0f),
            size = Size(segW, size.height),
            cornerRadius = radius,
          )
        },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      listOf(
        Triple(true, "周", Icons.Rounded.GridView),
        Triple(false, "日", Icons.Rounded.ViewDay),
      ).forEach { (isGridOption, label, icon) ->
        val selected = gridView == isGridOption
        val fg = if (selected) activeFg else inactiveFg
        Row(
          modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable {
              if (!selected) onSelectViewMode(isGridOption)
            }
            .padding(horizontal = 8.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
          )
        }
      }
    }
  }
}
