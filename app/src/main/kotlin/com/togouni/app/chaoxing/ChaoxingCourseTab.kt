package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiLazyColumn
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.tguMochiListSection
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSubPageTransition
import com.togouni.core.model.ChaoxingChapterNode
import com.togouni.core.model.ChaoxingCourse
import com.togouni.core.model.ChaoxingNotice
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Tab 2: 课程与章节 (Unified Mochi Course Directory + Level-3 Accordion Tree)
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

  val closeCourseDetail: () -> Unit = {
    viewingCourseDetail = false
    chapterFilter = ""
    onSubPageHeaderChange(null)
  }

  LaunchedEffect(activeDetailCourse, chapterGroups.size, expansion.chapters.size, expansion.chaptersLoading) {
    val course = activeDetailCourse
    if (course != null) {
      onSubPageHeaderChange(
        ChaoxingSubPageHeader(
          title = course.courseName,
          subtitle = listOfNotNull(
            course.teacherName.takeIf(String::isNotBlank),
            if (expansion.chapters.isNotEmpty()) "${chapterGroups.size} 章 ${expansion.chapters.size} 节" else "章节大纲",
          ).joinToString(" · "),
          onBack = closeCourseDetail,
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

  TguMochiSubPageTransition(
    targetState = activeDetailCourse,
    isForward = { _, target -> target != null },
    label = "course_level_transition",
    modifier = Modifier.fillMaxSize(),
  ) { detailCourse ->
    if (detailCourse == null) {
      TguMochiLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding + 16.dp),
        itemSpacing = 12.dp,
      ) {
        item(key = "course_hero_stage") {
          TguMochiHeroStage(
            eyebrow = "学习通课程",
            headline = "${courses.size} 门课程",
            subtitle = "点选课程浏览章节大纲、教师公告与教学资料",
          )
        }

        if (courses.isEmpty()) {
          item(key = "courses_empty") {
            TguMochiEmptyState(
              title = "暂无已同步课程",
              message = "请点击右上角刷新同步学习通课程列表。",
              iconName = TguIconNames.CHAOXING_COURSE,
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            )
          }
        } else {
          tguMochiListSection(
            key = "course_directory_section",
            header = "全部课程 · ${courses.size}",
          ) {
            rows(
              count = courses.size,
              key = { idx -> "course_${courses[idx].courseId}_${courses[idx].clazzId}_$idx" },
            ) { idx ->
              val course = courses[idx]
              TguMochiListRow(
                title = course.courseName,
                subtitle = course.teacherName.ifBlank {
                  if (course.clazzId.isNotBlank()) "点击查看章节大纲" else "需刷新补全班级号"
                },
                leading = {
                  TguIcon(
                    name = TguIconNames.CHAOXING_COURSE,
                    contentDescription = null,
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                    size = 20.dp,
                  )
                },
                leadingStyle = MochiListLeadingStyle.Symbol,
                trailing = if (course.clazzId.isNotBlank()) {
                  {
                    MochiIconButton(
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.onOpenCourseHome(course)
                      },
                      size = MochiButtonDefaults.IconSizeSmall,
                      style = MochiButtonStyle.Text,
                    ) {
                      TguIcon(
                        name = TguIconNames.EXTERNAL_LINK,
                        contentDescription = "打开课程主页",
                        tint = MochiTheme.colorScheme.onSurfaceVariant,
                        size = 16.dp,
                      )
                    }
                  }
                } else {
                  null
                },
                chevron = true,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  chapterFilter = ""
                  viewingCourseDetail = true
                  actions.onLoadCourseChapters(course)
                },
              )
            }
          }
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomContentPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = MochiScrollDefaults.flingBehavior(),
      ) {
        if (expansion.chaptersLoading) {
          item(key = "chapters_loading_bar") {
            MochiWavyProgressBar(
              progress = null,
              active = true,
              strokeWidth = 2.dp,
              modifier = Modifier.fillMaxWidth(),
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
          item(key = "course_notices_section") {
            TguMochiListSection(header = "本课教师公告 · ${courseNotices.size}") {
              courseNotices.forEach { notice ->
                TguMochiListRow(
                  title = notice.title,
                  subtitle = notice.publishedAt.takeIf(String::isNotBlank),
                  chevron = true,
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onInspectNotice(notice)
                  },
                )
              }
            }
          }
        }

        if (expansion.chapters.size > 10) {
          item(key = "chapter_filter") {
            MochiSearchBar(
              query = chapterFilter,
              onQueryChange = { chapterFilter = it },
              placeholder = "筛选章节关键词或序号",
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        if (!expansion.chaptersLoading && filteredGroups.isEmpty()) {
          item(key = "chapters_empty") {
            TguMochiEmptyState(
              title = if (chapterFilter.isBlank()) "暂无公开章节节点" else "未匹配到相关章节",
              message = if (chapterFilter.isBlank()) {
                "可点击右上角打开课程主页查看完整资料。"
              } else {
                "请尝试更换关键词重新筛选。"
              },
              iconName = TguIconNames.CHAOXING_COURSE,
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            )
          }
        } else {
          val isSearching = chapterFilter.isNotBlank()
          filteredGroups.forEach { group ->
            val header = group.header
            val hasChildren = group.children.isNotEmpty()
            val isExpanded = isSearching || header.id !in collapsedChapters
            val headerTitle = listOfNotNull(
              header.label.takeIf(String::isNotBlank),
              header.name.takeIf(String::isNotBlank),
            ).joinToString(" ")

            item(key = "chap_group_${header.id}") {
              TguMochiListSection {
                TguMochiListRow(
                  title = headerTitle,
                  value = if (hasChildren) "${group.children.size} 节" else null,
                  trailing = {
                    TguIcon(
                      name = when {
                        !hasChildren -> TguIconNames.EXTERNAL_LINK
                        isExpanded -> TguIconNames.CHEVRON_UP
                        else -> TguIconNames.CHEVRON_DOWN
                      },
                      contentDescription = when {
                        !hasChildren -> "打开章节"
                        isExpanded -> "收起章节"
                        else -> "展开章节"
                      },
                      tint = MochiTheme.colorScheme.onSurfaceVariant,
                      size = if (hasChildren) 18.dp else 16.dp,
                    )
                  },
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
                )
                if (hasChildren && isExpanded) {
                  group.children.forEach { child ->
                    val childTitle = listOfNotNull(
                      child.label.takeIf(String::isNotBlank),
                      child.name.takeIf(String::isNotBlank),
                    ).joinToString(" ")
                    val indent = ((child.layer - 1).coerceIn(1, 3) * 12).dp
                    TguMochiListRow(
                      title = childTitle,
                      trailing = {
                        TguIcon(
                          name = TguIconNames.EXTERNAL_LINK,
                          contentDescription = "打开章节",
                          tint = MochiTheme.colorScheme.onSurfaceVariant,
                          size = 15.dp,
                        )
                      },
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.onOpenChapterWeb(detailCourse, child.id)
                      },
                      modifier = Modifier.padding(start = indent),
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
