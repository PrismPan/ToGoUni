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
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.ChaoxingWorkOption
import com.togouni.core.model.ChaoxingWorkQuestion
import com.togouni.core.model.ChaoxingWorkQuestionType
import org.json.JSONObject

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
  val semantic = MaterialTheme.tguSemanticColors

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

  // Interactive native answer map keyed by questionId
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
    (if (hasAttachmentsSection) 2 else 0) +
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
      contentPadding = PaddingValues(bottom = 108.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {

      // 1. Homework Summary & Score/Comment Hero Card
      item(key = "work_hero") {
        val statusColor = when {
          todo.isCompleted -> semantic.success
          todo.isOverdueUnsubmitted -> MaterialTheme.colorScheme.error
          else -> semantic.warning
        }
        TguBentoCard(
          containerColor = if (detail?.scoreText?.isNotBlank() == true) {
            semantic.successContainer.copy(alpha = 0.55f)
          } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
          },
          contentPadding = 16.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
              TguStatusPill(
                label = todo.displayStatusLabel.ifBlank { if (todo.isCompleted) "已完成" else "待完成" },
                dotColor = statusColor,
              )
              if (canNativeSubmit) {
                TguStatusPill(
                  label = "原生作答 · $answeredCount/$totalEditableQuestions",
                  dotColor = MaterialTheme.colorScheme.primary,
                  containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                  contentColor = MaterialTheme.colorScheme.primary,
                )
              }
            }
            if (detail?.scoreText?.isNotBlank() == true) {
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = semantic.successContainer,
                contentColor = semantic.onSuccessContainer,
              ) {
                Text(
                  text = "总分 ${detail.scoreText}",
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = detail?.title?.ifBlank { todo.title } ?: todo.title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          if (todo.courseName.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
              text = todo.courseName,
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          val liveDeadline = formatChaoxingLiveDeadline(
            deadlineText = detail?.deadlineText?.ifBlank { todo.deadlineText } ?: todo.deadlineText,
            deadlineEpochMs = todo.deadlineEpochMs,
            isOverdue = todo.isOverdue,
          )
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(
              imageVector = if (todo.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.Schedule,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = when {
                liveDeadline == "已截止" -> "已过截止时间"
                liveDeadline.isNotBlank() -> "截止：$liveDeadline"
                else -> "未标明截止时间"
              },
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (todo.isCompleted && allQuestions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
              TguStatusPill(
                label = "共 ${allQuestions.size} 题",
                dotColor = MaterialTheme.colorScheme.primary,
              )
              if (correctCount > 0) {
                TguStatusPill(
                  label = "答对 $correctCount",
                  dotColor = semantic.success,
                  containerColor = semantic.successContainer.copy(alpha = 0.7f),
                  contentColor = semantic.onSuccessContainer,
                )
              }
              if (wrongCount > 0) {
                TguStatusPill(
                  label = "错题 $wrongCount",
                  dotColor = MaterialTheme.colorScheme.error,
                  containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                  contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
              }
            }
          }
          if (detail?.teacherComment?.isNotBlank() == true) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
              contentColor = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "教师评语：${detail.teacherComment}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              )
            }
          }
        }
      }

      // 2. Error or Non-Blocking Advisory / Fallback Hint Banner
      if (!errorText.isNullOrBlank()) {
        item(key = "work_error") {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = errorText,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
          }
        }
      } else if (detail != null && detail.nativeFallbackReason.isNotBlank()) {
        item(key = "work_advisory_hint") {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
              Text(
                text = detail.nativeFallbackReason,
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }
        }
      }

      // 3. Page-Level Attachments
      val pageAttachments = detail?.attachments.orEmpty()
      if (pageAttachments.isNotEmpty()) {
        item(key = "work_attach_header") {
          ChaoxingSectionLabel(title = "作业附件", count = pageAttachments.size)
        }
        item(key = "work_attach_list") {
          TguBentoCard(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = 12.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
      }

      // 4. Structured Questions (Interactive when canNativeSubmit, Native Graded Review otherwise)
      if (allQuestions.isNotEmpty()) {
        item(key = "work_q_header") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            ChaoxingSectionLabel(
              title = when {
                canNativeSubmit -> "原生作答区"
                todo.isCompleted -> "原生批阅详情"
                else -> "题目详情"
              },
              count = displayedQuestions.size,
              modifier = Modifier.weight(1f),
            )
            if (todo.isCompleted && wrongCount > 0) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                  selected = !onlyWrongFilter,
                  onClick = { onlyWrongFilter = false },
                  label = { Text("全部", style = MaterialTheme.typography.labelSmall) },
                )
                FilterChip(
                  selected = onlyWrongFilter,
                  onClick = { onlyWrongFilter = true },
                  label = { Text("仅错题 ($wrongCount)", style = MaterialTheme.typography.labelSmall) },
                )
              }
            }
          }
        }
        if (showQuestionNav) {
          item(key = "work_q_nav") {
            TguBentoCard(
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              contentPadding = 10.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val navSummary = when {
                    canNativeSubmit -> "第 ${activeQuestionIdx + 1}/${displayedQuestions.size} 题 · 已填 $answeredCount"
                    correctCount > 0 || wrongCount > 0 -> "第 ${activeQuestionIdx + 1}/${displayedQuestions.size} 题 · 对$correctCount 错$wrongCount"
                    else -> "第 ${activeQuestionIdx + 1}/${displayedQuestions.size} 题"
                  }
                  Text(
                    text = navSummary,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                      onClick = { scrollToQuestion(activeQuestionIdx - 1) },
                      enabled = activeQuestionIdx > 0,
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                      modifier = Modifier.height(30.dp),
                    ) {
                      Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一题", modifier = Modifier.size(16.dp))
                      Text("上一题", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                      onClick = { scrollToQuestion(activeQuestionIdx + 1) },
                      enabled = activeQuestionIdx < displayedQuestions.lastIndex,
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                      modifier = Modifier.height(30.dp),
                    ) {
                      Text("下一题", style = MaterialTheme.typography.labelSmall)
                      Icon(Icons.Rounded.ChevronRight, contentDescription = "下一题", modifier = Modifier.size(16.dp))
                    }
                  }
                }
                LazyRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  itemsIndexed(displayedQuestions, key = { idx, item -> "nav_${idx}_${item.questionId}" }) { idx, item ->
                    val isSelected = idx == activeQuestionIdx
                    val isReviewMode = !canNativeSubmit
                    val isAnswered = item.questionId.isNotBlank() && !answerMap[item.questionId].isNullOrBlank()
                    val (chipBg, chipFg, chipBorder) = if (isReviewMode) {
                      val bg = when (item.isCorrect) {
                        true -> semantic.successContainer.copy(alpha = 0.85f)
                        false -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                        null -> MaterialTheme.colorScheme.surfaceContainerHigh
                      }
                      val fg = when (item.isCorrect) {
                        true -> semantic.onSuccessContainer
                        false -> MaterialTheme.colorScheme.onErrorContainer
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                      }
                      val border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
                      Triple(bg, fg, border)
                    } else {
                      val bg = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isAnswered -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                      }
                      val fg = when {
                        isSelected -> MaterialTheme.colorScheme.onPrimary
                        isAnswered -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                      }
                      Triple(bg, fg, null)
                    }
                    Surface(
                      shape = CircleShape,
                      color = chipBg,
                      contentColor = chipFg,
                      border = chipBorder,
                      modifier = Modifier
                        .clip(CircleShape)
                        .clickable { scrollToQuestion(idx) },
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                      ) {
                        Text(
                          text = "${idx + 1}",
                          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        if (isReviewMode) {
                          when (item.isCorrect) {
                            true -> Icon(Icons.Rounded.Check, contentDescription = "答对", modifier = Modifier.size(12.dp))
                            false -> Icon(Icons.Rounded.Close, contentDescription = "答错", modifier = Modifier.size(12.dp))
                            null -> Unit
                          }
                        } else if (isAnswered && !isSelected) {
                          Box(
                            modifier = Modifier
                              .size(5.dp)
                              .clip(CircleShape)
                              .background(MaterialTheme.colorScheme.primary),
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
                TextButton(
                  onClick = { scrollToQuestion(idx - 1) },
                  enabled = idx > 0,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                  Icon(Icons.Rounded.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                  Text("上一题", style = MaterialTheme.typography.labelMedium)
                }
                Text(
                  text = "第 ${idx + 1} / ${displayedQuestions.size} 题",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                  onClick = { scrollToQuestion(idx + 1) },
                  enabled = idx < displayedQuestions.lastIndex,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                  Text("下一题", style = MaterialTheme.typography.labelMedium)
                  Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
              }
            }
          }
        }
      } else if (todo.isCompleted && !loading && detail != null) {
        item(key = "work_graded_summary") {
          TguBentoCard(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = 16.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = semantic.success,
              )
              Text(
                text = "原生批阅状态",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = detail.reportSummary.ifBlank { "作业已提交，暂未解析到逐题批阅明细，可点击下方「官方页」查看原始回执。" },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // 5. Offline Plain-Text Draft Editor (shown only for pending works without native form)
      if (!canNativeSubmit && !todo.isCompleted) {
        item(key = "work_draft_card") {
          TguBentoCard(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentPadding = 14.dp,
            modifier = Modifier.fillMaxWidth(),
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

    // 6. Sticky Bottom Action Bar
    AnimatedVisibility(
      visible = loading || submitBusy || uploadBusy,
      enter = expandVertically() + fadeIn(),
      exit = shrinkVertically() + fadeOut(),
      modifier = Modifier
        .align(Alignment.TopCenter)
        .fillMaxWidth(),
    ) {
      LinearProgressIndicator(
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp)
          .clip(RoundedCornerShape(2.dp)),
      )
    }

    Surface(
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      contentColor = MaterialTheme.colorScheme.onSurface,
      shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
      shadowElevation = 6.dp,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth(),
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
              actions.onOpenAuthenticatedWeb(effectiveUrl, todo.title, "已复用学习通登录态 · 官方作答页")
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

  // Secondary Confirmation Dialog for Native Final Submission
  if (showNativeSubmitConfirm && detail != null) {
    val unanswered = (totalEditableQuestions - answeredCount).coerceAtLeast(0)
    AlertDialog(
      onDismissRequest = { showNativeSubmitConfirm = false },
      title = { Text("确认提交作业？") },
      text = {
        Text(
          text = buildString {
            append("作业：${detail.title}\n")
            append("已完成：$answeredCount / $totalEditableQuestions 题")
            if (unanswered > 0) {
              append("\n\n注意：仍有 $unanswered 题尚未作答，建议核对后再提交。")
            }
            if (detail.nativeFallbackReason.isNotBlank()) {
              append("\n\n${detail.nativeFallbackReason}")
            }
            append("\n\n提交后将直接同步至学习通服务器，若教师未开启重做权限将无法修改。")
          },
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        Button(
          enabled = !submitBusy,
          onClick = {
            showNativeSubmitConfirm = false
            actions.onSubmitWork(
              todo,
              detail,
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
        ) {
          Text("确认提交")
        }
      },
      dismissButton = {
        TextButton(onClick = { showNativeSubmitConfirm = false }) { Text("再检查一下") }
      },
    )
  }

  // Secondary Confirmation Dialog before entering official WebView submission / redo page
  if (showWebConfirm) {
    val plainDraft = existingDraft?.answerText?.takeUnless { it.contains("tguWorkDraftV2") }.orEmpty()
    val hasDraft = plainDraft.isNotBlank()
    AlertDialog(
      onDismissRequest = { showWebConfirm = false },
      title = { Text(if (todo.isCompleted) "前往修改 / 重做作业" else "前往提交作业") },
      text = {
        Text(
          text = buildString {
            append("将在应用内打开已复用登录态的学习通官方作业页，由你本人核对内容后手动提交。")
            if (hasDraft) {
              append("\n\n检测到你已保存本地离线草稿，确认后将自动复制到剪贴板，进入页面即可直接粘贴。")
            }
          },
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        Button(
          onClick = {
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
                if (hasDraft) "本地草稿已复制到剪贴板 · 可直接粘贴" else "已复用学习通登录态 · 手动核对提交",
              )
            } else {
              onOpenExternalApp(targetUrl)
            }
          },
        ) {
          Text(if (hasDraft) "复制草稿并打开" else "确认打开")
        }
      },
      dismissButton = {
        TextButton(onClick = { showWebConfirm = false }) { Text("取消") }
      },
    )
  }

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
      .padding(horizontal = 14.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Button(
      enabled = !busy,
      onClick = onRequestSubmit,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
      modifier = Modifier
        .weight(1f)
        .height(48.dp),
    ) {
      if (busy) {
        CircularProgressIndicator(
          modifier = Modifier.size(16.dp),
          strokeWidth = 2.dp,
          color = MaterialTheme.colorScheme.onPrimary,
        )
      } else {
        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(17.dp))
      }
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = "提交作业 ($answeredCount/$totalCount)",
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    FilledTonalButton(
      enabled = !busy,
      onClick = onCloudSave,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
      modifier = Modifier.height(48.dp),
    ) {
      Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.width(4.dp))
      Text("暂存", style = MaterialTheme.typography.labelMedium, softWrap = false)
    }
    OutlinedButton(
      enabled = !busy,
      onClick = onOpenWeb,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
      modifier = Modifier.height(48.dp),
    ) {
      Icon(Icons.Rounded.Language, contentDescription = "应用内官方页", modifier = Modifier.size(16.dp))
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
      .padding(horizontal = 14.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Button(
      enabled = !loading,
      onClick = onRefreshOrRedo,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
      modifier = Modifier
        .weight(1f)
        .height(48.dp),
    ) {
      Icon(
        imageVector = if (canRedo) Icons.Rounded.EditNote else Icons.Rounded.Refresh,
        contentDescription = null,
        modifier = Modifier.size(17.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = if (canRedo) "修改 / 重做" else "刷新原生批阅",
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      )
    }
    FilledTonalButton(
      onClick = onOpenWeb,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
      modifier = Modifier.height(48.dp),
    ) {
      Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.width(4.dp))
      Text("官方页", style = MaterialTheme.typography.labelMedium, softWrap = false)
    }
    OutlinedButton(
      onClick = onExternalClick,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
      modifier = Modifier.height(48.dp),
    ) {
      Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "外部App", modifier = Modifier.size(16.dp))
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
      .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    val ctaLabel = when {
      !todo.isCompleted -> "应用内作答 / 提交"
      canRedo -> "应用内查看 / 重做"
      else -> "应用内查看批阅"
    }
    Button(
      onClick = onPrimaryClick,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .weight(1f)
        .height(48.dp),
    ) {
      Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(modifier = Modifier.width(6.dp))
      Text(ctaLabel, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
    FilledTonalButton(
      onClick = onExternalClick,
      shape = RoundedCornerShape(14.dp),
      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
      modifier = Modifier.height(48.dp),
    ) {
      Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.width(4.dp))
      Text("外部App", style = MaterialTheme.typography.labelMedium, softWrap = false)
    }
  }
}


