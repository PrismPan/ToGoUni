package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.model.ChaoxingChapterNode
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice

// ============================================================================
// Tab 2: 课程与章节 (2-Column Bento Grid + Unified Level-3 Accordion Tree)
// ============================================================================

private data class ChapterAccordionGroup(
  val header: ChaoxingChapterNode,
  val children: List<ChaoxingChapterNode>,
)

@Composable
internal fun ChaoxingCourseChaptersTab(
  courses: List<ChaoxingCourse>,
  notices: List<ChaoxingNotice> = emptyList(),
  expansion: ChaoxingExpansionState,
  bottomContentPadding: Dp,
  actions: TguChaoxingActions,
  onInspectNotice: (ChaoxingNotice) -> Unit = {},
  onSubPageHeaderChange: (ChaoxingSubPageHeader?) -> Unit = {},
) {
  val view = LocalView.current
  var chapterFilter by rememberSaveable { mutableStateOf("") }
  var viewingCourseDetail by rememberSaveable { mutableStateOf(false) }
  var collapsedChapters by rememberSaveable(expansion.selectedCourseId) { mutableStateOf<Set<String>>(emptySet()) }

  val selectedCourse = remember(courses, expansion.selectedCourseId) {
    courses.firstOrNull { it.courseId == expansion.selectedCourseId }
  }
  val activeDetailCourse = if (viewingCourseDetail) selectedCourse else null
  val courseRows = remember(courses) { courses.chunked(2) }

  val chapterGroups = remember(expansion.chapters) {
    buildChapterAccordionGroups(expansion.chapters)
  }
  val filteredGroups = remember(chapterGroups, chapterFilter) {
    val q = chapterFilter.trim()
    if (q.isBlank()) {
      chapterGroups
    } else {
      chapterGroups.mapNotNull { group ->
        val headerMatches = group.header.name.contains(q, ignoreCase = true) ||
          group.header.label.contains(q, ignoreCase = true)
        val matchedChildren = group.children.filter {
          it.name.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true)
        }
        when {
          headerMatches -> group
          matchedChildren.isNotEmpty() -> group.copy(children = matchedChildren)
          else -> null
        }
      }
    }
  }

  // Sync Level-3 course header into unified TguSecondaryScaffold top bar
  LaunchedEffect(activeDetailCourse, chapterGroups.size, expansion.chapters.size, expansion.chaptersLoading) {
    val course = activeDetailCourse
    if (course != null) {
      onSubPageHeaderChange(
        ChaoxingSubPageHeader(
          title = course.courseName,
          subtitle = listOfNotNull(
            course.teacherName.takeIf(String::isNotBlank),
            if (expansion.chapters.isNotEmpty()) "共 ${chapterGroups.size} 章 · ${expansion.chapters.size} 节" else "章节大纲",
          ).joinToString(" · "),
          onBack = {
            viewingCourseDetail = false
            chapterFilter = ""
          },
          onOpenWeb = if (course.clazzId.isNotBlank()) {
            { actions.onOpenCourseHome(course) }
          } else {
            null
          },
          onRefresh = { actions.onLoadCourseChapters(course) },
          refreshBusy = expansion.chaptersLoading,
        ),
      )
    } else {
      onSubPageHeaderChange(null)
    }
  }
  DisposableEffect(Unit) {
    onDispose { onSubPageHeaderChange(null) }
  }

  val animatedCourseCount by animateIntAsState(
    targetValue = courses.size,
    animationSpec = tween(360),
    label = "course_count_kpi",
  )

  AnimatedContent(
    targetState = activeDetailCourse,
    transitionSpec = {
      val enteringDetail = targetState != null
      val dir = if (enteringDetail) 1 else -1
      (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 5 } +
        fadeIn(tween(200, easing = FastOutSlowInEasing)))
        .togetherWith(
          slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -dir * it / 6 } +
            fadeOut(tween(150, easing = FastOutSlowInEasing)),
        )
    },
    label = "course_level_transition",
    modifier = Modifier.fillMaxSize(),
  ) { detailCourse ->
    if (detailCourse == null) {
      // Level 2: Course Bento Grid
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item(key = "course_hero_kpi") {
          TguBentoCard(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
            contentPadding = 16.dp,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 96.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
              Text(
                text = "学习通课程目录",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "$animatedCourseCount",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "门课程 · 点选浏览章节大纲与资料",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 5.dp),
              )
            }
          }
        }

        if (courses.isEmpty()) {
          item(key = "courses_empty") {
            TguBentoCard(
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              contentPadding = 16.dp,
              modifier = Modifier.fillMaxWidth(),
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
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(24.dp))
                  }
                }
                Text(
                  text = "暂无已同步课程，请点击右上角刷新同步学习通课程列表。",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        } else {
          items(courseRows, key = { row -> "crow_${row.first().courseId}" }) { rowCourses ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              rowCourses.forEach { course ->
                CourseBentoGridCard(
                  course = course,
                  onOpenChapters = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    chapterFilter = ""
                    viewingCourseDetail = true
                    actions.onLoadCourseChapters(course)
                  },
                  onOpenHome = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    actions.onOpenCourseHome(course)
                  },
                  modifier = Modifier.weight(1f),
                )
              }
              if (rowCourses.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
              }
            }
          }
        }
      }
    } else {
      // Level 3: Accordion Chapter Tree (unified top bar handles title, back, web link, refresh)
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (expansion.chaptersLoading) {
          item(key = "chapters_loading_bar") {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp)),
            )
          }
        }

        val courseNotices = notices.filter { n ->
          n.courseName.isNotBlank() && (
            n.courseName.equals(detailCourse.courseName, ignoreCase = true) ||
              detailCourse.courseName.contains(n.courseName, ignoreCase = true) ||
              n.courseName.contains(detailCourse.courseName, ignoreCase = true)
            )
        }.take(5)
        if (courseNotices.isNotEmpty()) {
          item(key = "course_notices_card") {
            TguBentoCard(
              containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
              contentPadding = 12.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              ChaoxingSectionLabel(title = "本课教师公告", count = courseNotices.size)
              Spacer(modifier = Modifier.height(6.dp))
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                courseNotices.forEach { notice ->
                  Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                      .fillMaxWidth()
                      .clip(RoundedCornerShape(12.dp))
                      .clickable {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onInspectNotice(notice)
                      },
                  ) {
                    Column(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                      verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                      Text(
                        text = notice.title,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (notice.publishedAt.isNotBlank()) {
                        Text(
                          text = notice.publishedAt,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }

        if (expansion.chapters.size > 10) {
          item(key = "chapter_filter") {
            OutlinedTextField(
              value = chapterFilter,
              onValueChange = { chapterFilter = it },
              placeholder = { Text("筛选章节关键词或序号", style = MaterialTheme.typography.bodySmall) },
              leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
              singleLine = true,
              shape = RoundedCornerShape(16.dp),
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        if (!expansion.chaptersLoading && filteredGroups.isEmpty()) {
          item(key = "chapters_empty") {
            TguBentoCard(contentPadding = 16.dp, modifier = Modifier.fillMaxWidth()) {
              Text(
                text = if (chapterFilter.isBlank()) {
                  "该课程暂无公开章节节点，可点击右上角打开课程主页查看完整资料。"
                } else {
                  "未匹配到相关章节。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        } else {
          val isSearching = chapterFilter.isNotBlank()
          filteredGroups.forEach { group ->
            val header = group.header
            val hasChildren = group.children.isNotEmpty()
            val isExpanded = isSearching || header.id !in collapsedChapters

            item(key = "chap_hdr_${header.id}") {
              TguBentoCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentPadding = 13.dp,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (hasChildren && !isSearching) {
                    collapsedChapters = if (isExpanded) {
                      collapsedChapters + header.id
                    } else {
                      collapsedChapters - header.id
                    }
                  } else {
                    actions.onOpenChapterWeb(detailCourse, header.id)
                  }
                },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  if (header.label.isNotBlank()) {
                    Text(
                      text = header.label,
                      style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                  Text(
                    text = header.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  if (hasChildren) {
                    TguStatusPill(
                      label = "${group.children.size} 节",
                      dotColor = MaterialTheme.colorScheme.primary,
                      containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                      contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Icon(
                      imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                      contentDescription = if (isExpanded) "收起章节" else "展开章节",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  } else {
                    Icon(
                      imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                      contentDescription = "打开章节",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              }
            }

            if (hasChildren && isExpanded) {
              items(group.children, key = { "chap_sub_${it.id}" }) { child ->
                ChapterChildRow(
                  node = child,
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    actions.onOpenChapterWeb(detailCourse, child.id)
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

@Composable
private fun CourseBentoGridCard(
  course: ChaoxingCourse,
  onOpenChapters: () -> Unit,
  onOpenHome: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = courseTintPalette(course.courseId)
  TguBentoCard(
    contentPadding = 14.dp,
    onClick = onOpenChapters,
    modifier = modifier.heightIn(min = 122.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.first),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = palette.second,
            modifier = Modifier.size(18.dp),
          )
        }
        if (course.clazzId.isNotBlank()) {
          IconButton(
            onClick = onOpenHome,
            modifier = Modifier.size(28.dp),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = "打开课程主页",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
      Text(
        text = course.courseName,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = course.teacherName.ifBlank {
          if (course.clazzId.isNotBlank()) "点击查看章节" else "需刷新补全班级号"
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun courseTintPalette(courseId: String): Pair<Color, Color> {
  val scheme = MaterialTheme.colorScheme
  val index = (courseId.hashCode() and 0x7FFFFFFF) % 4
  return when (index) {
    0 -> scheme.primaryContainer to scheme.onPrimaryContainer
    1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
    2 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    else -> scheme.surfaceContainerHighest to scheme.primary
  }
}

private fun buildChapterAccordionGroups(chapters: List<ChaoxingChapterNode>): List<ChapterAccordionGroup> {
  if (chapters.isEmpty()) return emptyList()
  val groups = mutableListOf<ChapterAccordionGroup>()
  var currentHeader: ChaoxingChapterNode? = null
  val currentChildren = mutableListOf<ChaoxingChapterNode>()

  for (node in chapters) {
    if (node.layer <= 1 || currentHeader == null) {
      currentHeader?.let { hdr ->
        groups += ChapterAccordionGroup(hdr, currentChildren.toList())
        currentChildren.clear()
      }
      currentHeader = node
    } else {
      currentChildren += node
    }
  }
  currentHeader?.let { hdr ->
    groups += ChapterAccordionGroup(hdr, currentChildren.toList())
  }
  return groups
}

@Composable
private fun ChapterChildRow(
  node: ChaoxingChapterNode,
  onClick: () -> Unit,
) {
  val indent = ((node.layer - 1).coerceIn(1, 3) * 12).dp
  TguBentoCard(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentPadding = 11.dp,
    onClick = onClick,
    modifier = Modifier
      .fillMaxWidth()
      .padding(start = indent),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (node.label.isNotBlank()) {
        Text(
          text = node.label,
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
      }
      Text(
        text = node.name,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = "打开章节",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(14.dp),
      )
    }
  }
}
