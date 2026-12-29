package com.togouni.app.chaoxing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ChaoxingExpansionState
import com.togouni.app.hub.TguChaoxingActions
import com.togouni.core.designsystem.components.TguMochiConfirmDialog
import com.togouni.core.designsystem.components.TguMochiHeroStage
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkQuestionType
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import org.json.JSONObject
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Level-3 Native Homework Answering, Cloud Save & Manual Submit Screen
// ============================================================================

private fun decodeStructuredDraft(raw: String?): Map<String, String> {
  val text = raw?.trim().orEmpty()
  if (!text.startsWith("{") || !text.contains("tguWorkDraftV2")) return emptyMap()
  return runCatching {
    val root = JSONObject(text)
    val answersObj = root.optJSONObject("answers") ?: return@runCatching emptyMap()
    val out = LinkedHashMap<String, String>()
    val keys = answersObj.keys()
    while (keys.hasNext()) {
      val k = keys.next()
      val v = answersObj.optString(k, "")
      if (k.isNotBlank() && v.isNotBlank()) out[k] = v
    }
    out
  }.getOrDefault(emptyMap())
}

private fun encodeStructuredDraft(answers: Map<String, String>): String {
  val cleaned = answers.filterValues { it.isNotBlank() }
  if (cleaned.isEmpty()) return ""
  val answersObj = JSONObject()
  cleaned.forEach { (k, v) -> answersObj.put(k, v) }
  return JSONObject()
    .put("tguWorkDraftV2", true)
    .put("answers", answersObj)
    .toString()
}

private val SHORT_ANSWER_ATTACH_REGEX = Regex("""^\[\[ATTACH:([^|\]]+)\|([^\]]+)\]\]$""")

internal fun parseShortAnswerContent(raw: String): Pair<String, List<ChaoxingWorkAttachment>> {
  if (raw.isBlank()) return "" to emptyList()
  val textLines = ArrayList<String>()
  val attachments = ArrayList<ChaoxingWorkAttachment>()
  raw.lines().forEach { line ->
    val m = SHORT_ANSWER_ATTACH_REGEX.matchEntire(line.trim())
    if (m != null) {
      val name = m.groupValues[1].trim()
      val url = m.groupValues[2].trim()
      val ext = name.substringAfterLast('.', "").uppercase().take(8)
      attachments.add(ChaoxingWorkAttachment(name = name, url = url, fileType = ext))
    } else {
      textLines.add(line)
    }
  }
  return textLines.joinToString("\n").trimEnd() to attachments
}

internal fun composeShortAnswerContent(text: String, attachments: List<ChaoxingWorkAttachment>): String {
  val parts = ArrayList<String>()
  val trimmedText = text.trimEnd()
  if (trimmedText.isNotBlank()) parts.add(trimmedText)
  attachments.forEach { att -> parts.add("[[ATTACH:${att.name}|${att.url}]]") }
  return parts.joinToString("\n")
}

private fun queryDisplayFileName(context: Context, uri: Uri): String {
  val fromCursor = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) c.getString(0) else null
    }
  }.getOrNull()?.trim().orEmpty()
  if (fromCursor.isNotBlank()) return fromCursor
  return uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: "attachment.jpg"
}

@Composable
internal fun ChaoxingWorkDetailView(
  todo: ChaoxingTodoItem,
  expansion: ChaoxingExpansionState,
  actions: TguChaoxingActions,
  onOpenExternalApp: (String?) -> Unit,
) {
  val context = LocalContext.current
  val view = LocalView.current
  val semantic = MochiTheme.tguSemanticColors

  val detail = expansion.selectedWorkDetail?.takeIf { it.workId == todo.id }
  val loading = expansion.workDetailLoading
  val submitBusy = expansion.workSubmitBusy
  val uploadBusy = expansion.workUploadBusy
  val errorText = expansion.workDetailError
  val existingDraft = remember(expansion.workDrafts, todo.id) {
    expansion.workDrafts.firstOrNull { it.workId == todo.id }
  }
  val effectiveUrl = detail?.detailUrl?.takeIf(String::isNotBlank) ?: todo.detailUrl
  val canNativeSubmit = detail?.canNativeSubmit == true

  val answerMap = remember(todo.id) { mutableStateMapOf<String, String>() }
  var lastSyncedDetailAt by remember(todo.id) { mutableStateOf(0L) }
  var localDraftApplied by remember(todo.id) { mutableStateOf(false) }
  LaunchedEffect(detail?.fetchedAtEpochMs, existingDraft?.updatedAtEpochMs) {
    if (detail != null) {
      if (detail.fetchedAtEpochMs != lastSyncedDetailAt) {
        detail.questions.forEach { q ->
          if (q.questionId.isNotBlank()) {
            answerMap[q.questionId] = q.myAnswer
          }
        }
        lastSyncedDetailAt = detail.fetchedAtEpochMs
        localDraftApplied = false
      }
      if (!localDraftApplied && existingDraft != null) {
        val savedMap = decodeStructuredDraft(existingDraft.answerText)
        savedMap.forEach { (qid, ans) ->
          if (ans.isNotBlank()) answerMap[qid] = ans
        }
        localDraftApplied = true
      }
    }
  }

  var showWebConfirm by remember(todo.id) { mutableStateOf(false) }
  var showNativeSubmitConfirm by remember(todo.id) { mutableStateOf(false) }
  var onlyWrongFilter by remember(todo.id) { mutableStateOf(false) }
  var pendingUploadQuestionId by remember(todo.id) { mutableStateOf<String?>(null) }
  var uploadingQuestionId by remember(todo.id) { mutableStateOf<String?>(null) }
  var previewAttachment by remember(todo.id) { mutableStateOf<ChaoxingWorkAttachment?>(null) }
  LaunchedEffect(uploadBusy) {
    if (!uploadBusy) uploadingQuestionId = null
  }

  val attachmentPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri: Uri? ->
    val qid = pendingUploadQuestionId
    pendingUploadQuestionId = null
    val currentDetail = detail
    if (uri != null && !qid.isNullOrBlank() && currentDetail != null) {
      val fileName = queryDisplayFileName(context, uri)
      val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
      val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
      }.getOrNull()
      if (bytes != null && bytes.isNotEmpty()) {
        uploadingQuestionId = qid
        actions.onUploadWorkAttachment(currentDetail, fileName, mimeType, bytes) { uploaded ->
          val (curText, curAtts) = parseShortAnswerContent(answerMap[qid].orEmpty())
          val nextAtts = (curAtts.filterNot { it.url == uploaded.url } + uploaded).take(6)
          answerMap[qid] = composeShortAnswerContent(curText, nextAtts)
          uploadingQuestionId = null
        }
      }
    }
  }

  val allQuestions = detail?.questions.orEmpty()
  val totalEditableQuestions = allQuestions.count { it.questionId.isNotBlank() && it.questionType.isNativeEditable }
  val answeredCount = allQuestions.count { q ->
    q.questionId.isNotBlank() && q.questionType.isNativeEditable && !answerMap[q.questionId].isNullOrBlank()
  }
  val correctCount = allQuestions.count { it.isCorrect == true }
  val wrongCount = allQuestions.count { it.isCorrect == false }
  val displayedQuestions = remember(allQuestions, onlyWrongFilter) {
    if (onlyWrongFilter) allQuestions.filter { it.isCorrect == false } else allQuestions
  }

  fun persistLocalStructuredDraft() {
    val encoded = encodeStructuredDraft(answerMap.toMap())
    actions.onSaveWorkDraft(
      todo.id,
      todo.courseId,
      todo.courseName,
      todo.title,
      encoded,
      effectiveUrl,
    )
  }

  val listState = rememberLazyListState()
  val coroutineScope = rememberCoroutineScope()
  val hasBannerItem = !errorText.isNullOrBlank() || (detail != null && detail.nativeFallbackReason.isNotBlank())
  val hasAttachmentsSection = detail?.attachments?.isNotEmpty() == true
  val showQuestionNav = displayedQuestions.size > 1
  val questionListStartIndex = 1 +
    (if (hasBannerItem) 1 else 0) +
    (if (hasAttachmentsSection) 1 else 0) +
    1 +
    (if (showQuestionNav) 1 else 0)
  val activeQuestionIdx by remember(questionListStartIndex, displayedQuestions.size) {
    derivedStateOf {
      if (displayedQuestions.isEmpty()) 0
      else (listState.firstVisibleItemIndex - questionListStartIndex).coerceIn(0, displayedQuestions.lastIndex)
    }
  }
  fun scrollToQuestion(targetIdx: Int) {
    if (displayedQuestions.isEmpty()) return
    val clamped = targetIdx.coerceIn(0, displayedQuestions.lastIndex)
    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    coroutineScope.launch {
      listState.animateScrollToItem(questionListStartIndex + clamped)
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      state = listState,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      flingBehavior = MochiScrollDefaults.flingBehavior(),
    ) {
      // 1. Homework Summary & Score/Comment Unboxed Hero Stage
      item(key = "work_hero") {
        val statusTone = when {
          todo.isCompleted -> TguMochiTone.SUCCESS
          todo.isOverdueUnsubmitted -> TguMochiTone.ERROR
          else -> TguMochiTone.WARNING
        }
        val liveDeadline = formatChaoxingLiveDeadline(
          deadlineText = detail?.deadlineText?.ifBlank { todo.deadlineText } ?: todo.deadlineText,
          deadlineEpochMs = todo.deadlineEpochMs,
          isOverdue = todo.isOverdue,
        )
        val deadlineMeta = when {
          liveDeadline == "已截止" -> "已过截止时间"
          liveDeadline.isNotBlank() -> "截止 · $liveDeadline"
          else -> "未标明截止时间"
        }
        val reviewMeta = if (todo.isCompleted && allQuestions.isNotEmpty()) {
          listOfNotNull(
            "共 ${allQuestions.size} 题",
            if (correctCount > 0) "答对 $correctCount" else null,
            if (wrongCount > 0) "错题 $wrongCount" else null,
          ).joinToString(" · ")
        } else {
          null
        }
        val scoreHeadline = detail?.scoreText?.takeIf(String::isNotBlank)?.let { "总分 $it" }
        val progressHeadline = if (canNativeSubmit && totalEditableQuestions > 0) {
          "已答 $answeredCount/$totalEditableQuestions"
        } else {
          null
        }
        val effectiveHeadline = scoreHeadline ?: progressHeadline ?: detail?.title?.ifBlank { todo.title } ?: todo.title
        val effectiveSubtitle = if (scoreHeadline != null || progressHeadline != null) {
          listOfNotNull(
            detail?.title?.ifBlank { todo.title } ?: todo.title,
            todo.courseName.takeIf(String::isNotBlank),
          ).joinToString(" · ")
        } else {
          todo.courseName.takeIf(String::isNotBlank)
        }
        val effectiveMeta = listOfNotNull(deadlineMeta, reviewMeta).joinToString(" · ")
        val answerProgress = if (canNativeSubmit && totalEditableQuestions > 0) {
          (answeredCount.toFloat() / totalEditableQuestions.toFloat()).coerceIn(0f, 1f)
        } else {
          null
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          TguMochiHeroStage(
            eyebrow = todo.displayStatusLabel.ifBlank { if (todo.isCompleted) "已完成" else "待完成" },
            eyebrowTone = statusTone,
            headline = effectiveHeadline,
            subtitle = effectiveSubtitle,
            meta = effectiveMeta,
            progress = answerProgress,
          )
          if (detail?.teacherComment?.isNotBlank() == true) {
            TguMochiListSection(header = "教师评语") {
              Text(
                text = detail.teacherComment,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(16.dp),
              )
            }
          }
        }
      }

      // 2. Error or Non-Blocking Advisory / Fallback Hint Banner
      if (!errorText.isNullOrBlank()) {
        item(key = "work_error") {
          MochiSurface(
            shape = MochiRoundedRectangle(14.dp),
            color = MochiTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
            contentColor = MochiTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = errorText,
              style = MochiTheme.textStyles.bodySmall,
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            )
          }
        }
      } else if (detail != null && detail.nativeFallbackReason.isNotBlank()) {
        item(key = "work_advisory_hint") {
          MochiSurface(
            shape = MochiRoundedRectangle(14.dp),
            color = MochiTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            contentColor = MochiTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TguIcon(name = TguIconNames.INFO, contentDescription = null, size = 16.dp)
              Text(
                text = detail.nativeFallbackReason,
                style = MochiTheme.textStyles.bodySmall,
              )
            }
          }
        }
      }

      // 3. Page-Level Attachments
      val pageAttachments = detail?.attachments.orEmpty()
      if (pageAttachments.isNotEmpty()) {
        item(key = "work_attach_section") {
          TguMochiListSection(header = "作业附件 · ${pageAttachments.size}") {
            pageAttachments.forEach { att ->
              WorkAttachmentRow(
                attachment = att,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (canPreviewAttachmentNatively(att)) {
                    previewAttachment = att
                  } else {
                    actions.onOpenAuthenticatedWeb(att.url, att.name, "学习通作业附件")
                  }
                },
              )
            }
          }
        }
      }

      // 4. Structured Questions
      if (allQuestions.isNotEmpty()) {
        item(key = "work_q_header") {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChaoxingSectionLabel(
              title = when {
                canNativeSubmit -> "原生作答区"
                todo.isCompleted -> "原生批阅详情"
                else -> "题目详情"
              },
              count = displayedQuestions.size,
              modifier = Modifier.fillMaxWidth(),
            )
            if (todo.isCompleted && wrongCount > 0) {
              val filterItems = remember(allQuestions.size, wrongCount) {
                persistentListOf("全部 (${allQuestions.size})", "仅错题 ($wrongCount)")
              }
              MochiSegmentedControl(
                selectedIndex = if (onlyWrongFilter) 1 else 0,
                onSelect = { idx ->
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onlyWrongFilter = (idx == 1)
                },
                items = filterItems,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
        if (showQuestionNav) {
          item(key = "work_q_nav") {
            TguMochiListCard(showDividers = false) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val navSummary = when {
                    canNativeSubmit -> "第 ${activeQuestionIdx + 1} / ${displayedQuestions.size} 题 · 已填 $answeredCount"
                    correctCount > 0 || wrongCount > 0 -> "第 ${activeQuestionIdx + 1} / ${displayedQuestions.size} 题 · 对 $correctCount 错 $wrongCount"
                    else -> "第 ${activeQuestionIdx + 1} / ${displayedQuestions.size} 题"
                  }
                  Text(
                    text = navSummary,
                    style = MochiTheme.textStyles.labelMedium.copy(
                      fontWeight = FontWeight.SemiBold,
                      fontFeatureSettings = "tnum",
                    ),
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    MochiIconButton(
                      onClick = { scrollToQuestion(activeQuestionIdx - 1) },
                      enabled = activeQuestionIdx > 0,
                      style = MochiButtonStyle.Tonal,
                      size = MochiButtonDefaults.IconSizeSmall,
                    ) {
                      TguIcon(name = TguIconNames.BACK, contentDescription = "上一题", size = 15.dp)
                    }
                    MochiIconButton(
                      onClick = { scrollToQuestion(activeQuestionIdx + 1) },
                      enabled = activeQuestionIdx < displayedQuestions.lastIndex,
                      style = MochiButtonStyle.Tonal,
                      size = MochiButtonDefaults.IconSizeSmall,
                    ) {
                      TguIcon(name = TguIconNames.CHEVRON_RIGHT, contentDescription = "下一题", size = 15.dp)
                    }
                  }
                }
                val navRowState = rememberLazyListState()
                LazyRow(
                  state = navRowState,
                  modifier = Modifier
                    .fillMaxWidth()
                    .mochiScrollFadeMask(navRowState, extent = 16.dp, vertical = false),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  itemsIndexed(displayedQuestions, key = { idx, item -> "nav_${idx}_${item.questionId}" }) { idx, item ->
                    val isSelected = idx == activeQuestionIdx
                    val isReviewMode = !canNativeSubmit
                    val isAnswered = item.questionId.isNotBlank() && !answerMap[item.questionId].isNullOrBlank()
                    val (chipBg, chipFg) = if (isReviewMode) {
                      val bg = when {
                        isSelected -> MochiTheme.colorScheme.primary
                        item.isCorrect == true -> semantic.successContainer.copy(alpha = 0.85f)
                        item.isCorrect == false -> MochiTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                        else -> MochiTheme.colorScheme.surfaceContainerHigh
                      }
                      val fg = when {
                        isSelected -> MochiTheme.colorScheme.onPrimary
                        item.isCorrect == true -> semantic.onSuccessContainer
                        item.isCorrect == false -> MochiTheme.colorScheme.onErrorContainer
                        else -> MochiTheme.colorScheme.onSurfaceVariant
                      }
                      bg to fg
                    } else {
                      val bg = when {
                        isSelected -> MochiTheme.colorScheme.primary
                        isAnswered -> MochiTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        else -> MochiTheme.colorScheme.surfaceContainerHigh
                      }
                      val fg = when {
                        isSelected -> MochiTheme.colorScheme.onPrimary
                        isAnswered -> MochiTheme.colorScheme.onPrimaryContainer
                        else -> MochiTheme.colorScheme.onSurfaceVariant
                      }
                      bg to fg
                    }
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                      modifier = Modifier
                        .height(34.dp)
                        .widthIn(min = 34.dp)
                        .clip(MochiCapsule)
                        .background(chipBg)
                        .clickable(
                          interactionSource = interaction,
                          indication = mochiPressIndication(shape = MochiCapsule),
                          onClick = { scrollToQuestion(idx) },
                        )
                        .padding(horizontal = 10.dp),
                      contentAlignment = Alignment.Center,
                    ) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                      ) {
                        Text(
                          text = "${idx + 1}",
                          style = MochiTheme.textStyles.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                          ),
                          color = chipFg,
                          maxLines = 1,
                          softWrap = false,
                        )
                        if (isReviewMode) {
                          when (item.isCorrect) {
                            true -> TguIcon(name = TguIconNames.CHECK, contentDescription = "答对", size = 12.dp, tint = chipFg)
                            false -> TguIcon(name = TguIconNames.CLOSE, contentDescription = "答错", size = 12.dp, tint = chipFg)
                            null -> Unit
                          }
                        } else if (isAnswered && !isSelected) {
                          Box(
                            modifier = Modifier
                              .size(5.dp)
                              .clip(CircleShape)
                              .background(MochiTheme.colorScheme.primary),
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
        itemsIndexed(displayedQuestions, key = { idx, q -> "work_q_${q.index}_${q.questionId}_$idx" }) { idx, q ->
          val currentVal = if (q.questionId.isNotBlank()) answerMap[q.questionId].orEmpty() else q.myAnswer
          val canUploadForQuestion = canNativeSubmit &&
            q.questionId.isNotBlank() &&
            q.questionType == ChaoxingWorkQuestionType.SHORT_ANSWER
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WorkQuestionCard(
              question = q,
              interactive = canNativeSubmit && q.questionId.isNotBlank() && q.questionType.isNativeEditable,
              isGradedReview = todo.isCompleted && !canNativeSubmit,
              currentAnswer = currentVal,
              uploadBusy = uploadBusy && uploadingQuestionId == q.questionId,
              canUploadAttachment = canUploadForQuestion,
              onRequestUploadAttachment = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                pendingUploadQuestionId = q.questionId
                attachmentPickerLauncher.launch(
                  arrayOf("image/*", "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "*/*"),
                )
              },
              onAnswerChange = { newValue ->
                if (q.questionId.isNotBlank()) {
                  answerMap[q.questionId] = newValue
                }
              },
              onOpenAttachment = { att ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (canPreviewAttachmentNatively(att)) {
                  previewAttachment = att
                } else {
                  actions.onOpenAuthenticatedWeb(att.url, att.name, "作业附件")
                }
              },
            )
            if (showQuestionNav) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                MochiButton(
                  onClick = { scrollToQuestion(idx - 1) },
                  enabled = idx > 0,
                  style = MochiButtonStyle.Text,
                ) {
                  TguIcon(name = TguIconNames.BACK, contentDescription = null, size = 15.dp)
                  Text("上一题", style = MochiTheme.textStyles.labelMedium)
                }
                Text(
                  text = "第 ${idx + 1} / ${displayedQuestions.size} 题",
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                )
                MochiButton(
                  onClick = { scrollToQuestion(idx + 1) },
                  enabled = idx < displayedQuestions.lastIndex,
                  style = MochiButtonStyle.Text,
                ) {
                  Text("下一题", style = MochiTheme.textStyles.labelMedium)
                  TguIcon(name = TguIconNames.CHEVRON_RIGHT, contentDescription = null, size = 15.dp)
                }
              }
            }
          }
        }
      } else if (todo.isCompleted && !loading && detail != null) {
        item(key = "work_graded_summary") {
          TguMochiListSection(header = "原生批阅状态") {
            Text(
              text = detail.reportSummary.ifBlank { "作业已提交，暂未解析到逐题批阅明细，可点击下方「官方页」查看原始回执。" },
              style = MochiTheme.textStyles.body,
              color = MochiTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            )
          }
        }
      }

      // 5. Offline Plain-Text Draft Editor
      if (!canNativeSubmit && !todo.isCompleted) {
        item(key = "work_draft_card") {
          TguMochiListCard(showDividers = false) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            ) {
              ChaoxingWorkDraftEditorBlock(
                todo = todo,
                existingDraft = existingDraft?.takeUnless { it.answerText.contains("tguWorkDraftV2") },
                onSaveDraft = { text ->
                  actions.onSaveWorkDraft(
                    todo.id,
                    todo.courseId,
                    todo.courseName,
                    todo.title,
                    text,
                    effectiveUrl,
                  )
                },
                onDeleteDraft = { actions.onDeleteWorkDraft(todo.id) },
              )
            }
          }
        }
      }
    }

    // 6. Progress & Sticky Bottom Action Bar
    TguMochiExpandable(
      visible = loading || submitBusy || uploadBusy,
      label = "work_detail_progress_bar",
      modifier = Modifier
        .align(Alignment.TopCenter)
        .fillMaxWidth(),
    ) {
      MochiWavyProgressBar(
        progress = null,
        active = true,
        strokeWidth = 2.5.dp,
        modifier = Modifier.fillMaxWidth(),
      )
    }

    TguMochiListCard(
      showDividers = false,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 16.dp)
        .padding(bottom = 8.dp),
    ) {
      val activeDetail = detail
      if (activeDetail != null && activeDetail.canNativeSubmit) {
        NativeSubmitBottomBar(
          answeredCount = answeredCount,
          totalCount = totalEditableQuestions,
          busy = submitBusy,
          onCloudSave = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            persistLocalStructuredDraft()
            actions.onSubmitWork(
              todo,
              activeDetail,
              answerMap.toMap(),
              true,
              { fallbackUrl, hint ->
                if (fallbackUrl.isNotBlank()) {
                  actions.onOpenAuthenticatedWeb(fallbackUrl, todo.title, hint)
                }
              },
              {},
            )
          },
          onRequestSubmit = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            persistLocalStructuredDraft()
            showNativeSubmitConfirm = true
          },
          onOpenWeb = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            persistLocalStructuredDraft()
            if (effectiveUrl.isNotBlank()) {
              actions.onOpenAuthenticatedWeb(effectiveUrl, todo.title, "已复用学习通登录态，官方作答页")
            } else {
              onOpenExternalApp(effectiveUrl)
            }
          },
        )
      } else if (todo.isCompleted) {
        val nowMs = System.currentTimeMillis()
        val isDeadlineExpired = todo.isOverdue || (todo.deadlineEpochMs != null && todo.deadlineEpochMs!! <= nowMs)
        val isPendingReviewUnexpired = !isDeadlineExpired &&
          (todo.statusLabel.contains("待批阅") || todo.statusLabel.contains("未批阅")) &&
          (todo.deadlineEpochMs != null || todo.deadlineText.contains("剩余"))
        val canModifyCompleted = detail?.canRedo == true || isPendingReviewUnexpired
        GradedReviewBottomBar(
          loading = loading,
          canRedo = canModifyCompleted,
          onRefreshOrRedo = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (canModifyCompleted) {
              actions.onRedoWorkDetail(todo, detail?.hiddenFormFields?.get("_redoUrl").orEmpty())
            } else {
              actions.onLoadWorkDetail(todo)
            }
          },
          onOpenWeb = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (effectiveUrl.isNotBlank()) {
              actions.onOpenAuthenticatedWeb(effectiveUrl, todo.title, "学习通官方批阅页对照")
            } else {
              onOpenExternalApp(effectiveUrl)
            }
          },
          onExternalClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenExternalApp(effectiveUrl)
          },
        )
      } else {
        FallbackBottomBar(
          todo = todo,
          canRedo = detail?.canRedo == true,
          onPrimaryClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            showWebConfirm = true
          },
          onExternalClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenExternalApp(effectiveUrl)
          },
        )
      }
    }
  }

  val submitDetail = detail
  val unanswered = (totalEditableQuestions - answeredCount).coerceAtLeast(0)
  TguMochiConfirmDialog(
    visible = showNativeSubmitConfirm && submitDetail != null,
    onDismissRequest = { showNativeSubmitConfirm = false },
    title = "确认提交作业？",
    message = submitDetail?.let { d ->
      buildString {
        append("作业：${d.title}\n")
        append("已完成：$answeredCount / $totalEditableQuestions 题")
        if (unanswered > 0) {
          append("\n\n注意：仍有 $unanswered 题尚未作答，建议核对后再提交。")
        }
        if (d.nativeFallbackReason.isNotBlank()) {
          append("\n\n${d.nativeFallbackReason}")
        }
        append("\n\n提交后将直接同步至学习通服务器，若教师未开启重做权限将无法修改。")
      }
    },
    confirmLabel = "确认提交",
    cancelLabel = "再检查一下",
    onConfirm = {
      val d = submitDetail ?: return@TguMochiConfirmDialog
      showNativeSubmitConfirm = false
      actions.onSubmitWork(
        todo,
        d,
        answerMap.toMap(),
        false,
        { fallbackUrl, hint ->
          if (fallbackUrl.isNotBlank()) {
            actions.onOpenAuthenticatedWeb(fallbackUrl, todo.title, hint)
          }
        },
        { actions.onClearWorkDetail() },
      )
    },
  )

  val plainDraft = existingDraft?.answerText?.takeUnless { it.contains("tguWorkDraftV2") }.orEmpty()
  val hasDraft = plainDraft.isNotBlank()
  TguMochiConfirmDialog(
    visible = showWebConfirm,
    onDismissRequest = { showWebConfirm = false },
    title = if (todo.isCompleted) "前往修改 / 重做作业" else "前往提交作业",
    message = buildString {
      append("将在应用内打开已复用登录态的学习通官方作业页，由你本人核对内容后手动提交。")
      if (hasDraft) {
        append("\n\n检测到你已保存本地离线草稿，确认后将自动复制到剪贴板，进入页面即可直接粘贴。")
      }
    },
    confirmLabel = if (hasDraft) "复制草稿并打开" else "确认打开",
    onConfirm = {
      showWebConfirm = false
      if (hasDraft) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("chaoxing_work_draft", plainDraft))
      }
      val targetUrl = if (todo.isCompleted) {
        detail?.hiddenFormFields?.get("_redoUrl")?.takeIf { it.isNotBlank() }
          ?: todo.detailUrl.ifBlank { effectiveUrl }
      } else {
        effectiveUrl
      }
      if (targetUrl.isNotBlank()) {
        actions.onOpenAuthenticatedWeb(
          targetUrl,
          todo.title,
          if (hasDraft) "本地草稿已复制到剪贴板，可直接粘贴" else "已复用学习通登录态，手动核对提交",
        )
      } else {
        onOpenExternalApp(targetUrl)
      }
    },
  )

  previewAttachment?.let { att ->
    WorkNativeAttachmentPreviewDialog(
      attachment = att,
      onDismiss = { previewAttachment = null },
      onOpenInWeb = {
        previewAttachment = null
        actions.onOpenAuthenticatedWeb(att.url, att.name, "学习通作业附件")
      },
    )
  }
}

@Composable
private fun NativeSubmitBottomBar(
  answeredCount: Int,
  totalCount: Int,
  busy: Boolean,
  onCloudSave: () -> Unit,
  onRequestSubmit: () -> Unit,
  onOpenWeb: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    MochiButton(
      enabled = !busy,
      onClick = onRequestSubmit,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.weight(1f),
    ) {
      if (busy) {
        MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp, color = MochiTheme.colorScheme.onPrimary)
        Spacer(modifier = Modifier.width(6.dp))
      } else {
        TguIcon(name = TguIconNames.SEND, contentDescription = null, size = 15.dp, tint = MochiTheme.colorScheme.onPrimary)
        Spacer(modifier = Modifier.width(6.dp))
      }
      Text(
        text = "提交作业 $answeredCount/$totalCount",
        style = MochiTheme.textStyles.labelLarge.copy(
          fontWeight = FontWeight.SemiBold,
          fontFeatureSettings = "tnum",
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
    MochiButton(
      enabled = !busy,
      onClick = onCloudSave,
      style = MochiButtonStyle.Tonal,
      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
      Text(
        text = "暂存",
        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        softWrap = false,
      )
    }
    MochiIconButton(
      enabled = !busy,
      onClick = onOpenWeb,
      style = MochiButtonStyle.Tonal,
    ) {
      TguIcon(name = TguIconNames.GLOBE, contentDescription = "应用内官方页", size = 18.dp)
    }
  }
}

@Composable
private fun GradedReviewBottomBar(
  loading: Boolean,
  canRedo: Boolean,
  onRefreshOrRedo: () -> Unit,
  onOpenWeb: () -> Unit,
  onExternalClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    MochiButton(
      enabled = !loading,
      onClick = onRefreshOrRedo,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.weight(1f),
    ) {
      TguIcon(
        name = if (canRedo) TguIconNames.EDIT else TguIconNames.REFRESH,
        contentDescription = null,
        size = 15.dp,
        tint = MochiTheme.colorScheme.onPrimary,
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = if (canRedo) "修改 / 重做" else "刷新批阅",
        style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        softWrap = false,
      )
    }
    MochiButton(
      onClick = onOpenWeb,
      style = MochiButtonStyle.Tonal,
      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
      Text(
        text = "官方页",
        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        softWrap = false,
      )
    }
    MochiIconButton(
      onClick = onExternalClick,
      style = MochiButtonStyle.Tonal,
    ) {
      TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = "外部App", size = 18.dp)
    }
  }
}

@Composable
private fun FallbackBottomBar(
  todo: ChaoxingTodoItem,
  canRedo: Boolean,
  onPrimaryClick: () -> Unit,
  onExternalClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    val ctaLabel = when {
      !todo.isCompleted -> "应用内作答 / 提交"
      canRedo -> "应用内查看 / 重做"
      else -> "应用内查看批阅"
    }
    MochiButton(
      onClick = onPrimaryClick,
      style = MochiButtonStyle.Filled,
      modifier = Modifier.weight(1f),
    ) {
      TguIcon(name = TguIconNames.EDIT, contentDescription = null, size = 15.dp, tint = MochiTheme.colorScheme.onPrimary)
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = ctaLabel,
        style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
    MochiIconButton(
      onClick = onExternalClick,
      style = MochiButtonStyle.Tonal,
    ) {
      TguIcon(name = TguIconNames.EXTERNAL_LINK, contentDescription = "外部App", size = 18.dp)
    }
  }
}
