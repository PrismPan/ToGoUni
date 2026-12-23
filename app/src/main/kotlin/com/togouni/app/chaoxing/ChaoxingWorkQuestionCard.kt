package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkOption
import com.togouni.core.model.ChaoxingWorkQuestion
import com.togouni.core.model.ChaoxingWorkQuestionType

private val SINGLE_CHOICE_LEADING_KEY_REGEX = Regex(
  """^\s*([A-H])(?=\s*[:：.、；;,)）\s]|$)""",
  RegexOption.IGNORE_CASE,
)
private val MULTI_CHOICE_SEGMENT_KEY_REGEX = Regex(
  """^\s*([A-H])\s*[:：.、]""",
  RegexOption.IGNORE_CASE,
)
private val MULTI_CHOICE_CLUSTER_KEY_REGEX = Regex(
  """^\s*([A-H](?:[\s,，、]*[A-H])*)(?=\s*[:：.；;,)）\s]|$)""",
  RegexOption.IGNORE_CASE,
)

internal fun extractSelectedOptionKeys(
  raw: String,
  type: ChaoxingWorkQuestionType,
): Set<Char> {
  val trimmed = raw.trim()
  if (trimmed.isBlank()) return emptySet()
  return when (type) {
    ChaoxingWorkQuestionType.SINGLE_CHOICE -> {
      val ch = SINGLE_CHOICE_LEADING_KEY_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase()?.firstOrNull()
      if (ch != null) setOf(ch) else emptySet()
    }
    ChaoxingWorkQuestionType.MULTI_CHOICE -> {
      val parts = trimmed.split('；', ';', '\n').map { it.trim() }.filter { it.isNotBlank() }
      val fromDelimited = if (parts.size >= 2) {
        parts.mapNotNull { part ->
          MULTI_CHOICE_SEGMENT_KEY_REGEX.find(part)?.groupValues?.getOrNull(1)?.uppercase()?.firstOrNull()
        }.toSet()
      } else {
        emptySet()
      }
      if (fromDelimited.isNotEmpty()) {
        fromDelimited
      } else {
        MULTI_CHOICE_CLUSTER_KEY_REGEX.find(trimmed)
          ?.groupValues?.getOrNull(1)
          ?.uppercase()
          ?.filter { it in 'A'..'H' }
          ?.toSet()
          .orEmpty()
      }
    }
    ChaoxingWorkQuestionType.TRUE_FALSE -> {
      val lower = trimmed.lowercase()
      when {
        lower.startsWith("true") || lower.startsWith("对") || lower.startsWith("正确") ||
          lower.startsWith("正確") || lower.startsWith("√") || lower.startsWith("✓") || lower == "t" -> setOf('T')
        lower.startsWith("false") || lower.startsWith("错") || lower.startsWith("错误") ||
          lower.startsWith("錯誤") || lower.startsWith("×") || lower.startsWith("✗") || lower == "f" -> setOf('F')
        else -> emptySet()
      }
    }
    else -> {
      MULTI_CHOICE_CLUSTER_KEY_REGEX.find(trimmed)
        ?.groupValues?.getOrNull(1)
        ?.uppercase()
        ?.filter { it in 'A'..'H' }
        ?.toSet()
        .orEmpty()
    }
  }
}

@Composable
internal fun WorkZoneHeader(
  icon: ImageVector,
  title: String,
  tint: Color = MaterialTheme.colorScheme.primary,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      modifier = Modifier.size(14.dp),
      tint = tint,
    )
    Text(
      text = title,
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
      color = tint,
    )
  }
}

@Composable
internal fun WorkQuestionCard(
  question: ChaoxingWorkQuestion,
  interactive: Boolean,
  isGradedReview: Boolean,
  currentAnswer: String,
  uploadBusy: Boolean,
  canUploadAttachment: Boolean,
  onRequestUploadAttachment: () -> Unit,
  onAnswerChange: (String) -> Unit,
  onOpenAttachment: (ChaoxingWorkAttachment) -> Unit,
) {
  val view = LocalView.current
  val semantic = MaterialTheme.tguSemanticColors
  val isAnswered = currentAnswer.isNotBlank()
  val showReviewZone = isGradedReview ||
    question.earnedScoreText.isNotBlank() ||
    question.correctAnswer.isNotBlank() ||
    question.analysisText.isNotBlank() ||
    question.isCorrect != null

  TguBentoCard(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding = 14.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    // ------------------------------------------------------------------------
    // Zone 1: 题目区 (Question Stem, Type, Full Score, Stem Images & Attachments)
    // ------------------------------------------------------------------------
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        WorkZoneHeader(
          icon = Icons.AutoMirrored.Rounded.Assignment,
          title = "题目区 · 第 ${question.index} 题",
          tint = MaterialTheme.colorScheme.primary,
        )
        if (question.typeLabel.isNotBlank()) {
          TguStatusPill(
            label = question.typeLabel,
            dotColor = MaterialTheme.colorScheme.secondary,
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }
      }
      if (question.scoreText.isNotBlank()) {
        Text(
          text = "满分 ${question.scoreText}",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    WorkRichContent(
      segments = question.stemSegments,
      fallbackText = question.stemText,
      fallbackImages = question.stemImages,
      textStyle = MaterialTheme.typography.bodyMedium,
      textColor = MaterialTheme.colorScheme.onSurface,
      compactImages = false,
      enableImageTapZoom = true,
      modifier = Modifier.fillMaxWidth(),
    )
    if (question.attachments.isNotEmpty()) {
      Spacer(modifier = Modifier.height(8.dp))
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        question.attachments.forEach { att ->
          WorkAttachmentRow(attachment = att, onClick = { onOpenAttachment(att) })
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    Spacer(modifier = Modifier.height(10.dp))

    // ------------------------------------------------------------------------
    // Zone 2: 学生作答区 (Interactive Controls / Uploaded Attachments / Submitted Answer)
    // ------------------------------------------------------------------------
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      WorkZoneHeader(
        icon = Icons.Rounded.EditNote,
        title = "学生作答区",
        tint = MaterialTheme.colorScheme.secondary,
      )
      if (interactive && isAnswered) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
          Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = semantic.success,
          )
          Text(
            text = "已作答",
            style = MaterialTheme.typography.labelSmall,
            color = semantic.success,
          )
        }
      }
    }
    Spacer(modifier = Modifier.height(8.dp))

    if (interactive) {
      when (question.questionType) {
        ChaoxingWorkQuestionType.SINGLE_CHOICE -> {
          val selectedKey = currentAnswer.trim().uppercase()
          val effectiveOptions = remember(question.optionItems) {
            question.optionItems.ifEmpty {
              listOf("A", "B", "C", "D").map { ChaoxingWorkOption(key = it, text = "") }
            }
          }
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (question.optionItems.isEmpty()) {
              Text(
                text = "选项内容请对照上方题目图片，或点底部「官方页」核对",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            effectiveOptions.forEach { opt ->
              WorkSelectableOptionRow(
                option = opt,
                selected = selectedKey == opt.key.uppercase(),
                multiSelect = false,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onAnswerChange(opt.key.uppercase())
                },
              )
            }
          }
        }
        ChaoxingWorkQuestionType.MULTI_CHOICE -> {
          val selectedSet = currentAnswer.uppercase().filter { it in 'A'..'Z' }.toSet()
          val effectiveOptions = remember(question.optionItems) {
            question.optionItems.ifEmpty {
              listOf("A", "B", "C", "D").map { ChaoxingWorkOption(key = it, text = "") }
            }
          }
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (question.optionItems.isEmpty()) {
              Text(
                text = "选项内容请对照上方题目图片，或点底部「官方页」核对",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            effectiveOptions.forEach { opt ->
              val keyChar = opt.key.uppercase().firstOrNull()
              val isSelected = keyChar != null && keyChar in selectedSet
              WorkSelectableOptionRow(
                option = opt,
                selected = isSelected,
                multiSelect = true,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  if (keyChar != null) {
                    val next = if (isSelected) selectedSet - keyChar else selectedSet + keyChar
                    onAnswerChange(next.sorted().joinToString(""))
                  }
                },
              )
            }
          }
        }
        ChaoxingWorkQuestionType.TRUE_FALSE -> {
          val normalized = currentAnswer.trim().lowercase()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf("true" to "对", "false" to "错").forEach { (key, label) ->
              val selected = normalized == key ||
                (key == "true" && normalized == "对") ||
                (key == "false" && normalized == "错")
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) {
                  MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                  width = if (selected) 1.5.dp else 1.dp,
                  color = if (selected) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.outlineVariant
                  },
                ),
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(12.dp))
                  .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAnswerChange(key)
                  },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.Center,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  if (selected) {
                    Icon(
                      imageVector = Icons.Rounded.Check,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                  }
                  Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onSurface
                    },
                  )
                }
              }
            }
          }
        }
        ChaoxingWorkQuestionType.FILL_BLANK -> {
          OutlinedTextField(
            value = currentAnswer,
            onValueChange = onAnswerChange,
            label = { Text("请输入填空答案") },
            minLines = 1,
            maxLines = 3,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
        }
        ChaoxingWorkQuestionType.SHORT_ANSWER -> {
          val (plainText, uploadedAtts) = remember(currentAnswer) { parseShortAnswerContent(currentAnswer) }
          OutlinedTextField(
            value = plainText,
            onValueChange = { nextText ->
              onAnswerChange(composeShortAnswerContent(nextText, uploadedAtts))
            },
            label = { Text("请输入简答文字内容") },
            minLines = 3,
            maxLines = 8,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          if (canUploadAttachment) {
            Spacer(modifier = Modifier.height(8.dp))
            FilledTonalButton(
              enabled = !uploadBusy,
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onRequestUploadAttachment()
              },
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              if (uploadBusy) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
              }
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = if (uploadBusy) "正在上传附件到学习通…" else "上传图片 / 文件附件",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
              )
            }
          }
          AnimatedVisibility(
            visible = uploadedAtts.isNotEmpty(),
            enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
            exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(),
          ) {
            Column(
              modifier = Modifier
                .padding(top = 6.dp)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              uploadedAtts.forEach { att ->
                val isImgAtt = att.fileType.uppercase() in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF") ||
                  att.url.lowercase().let { u -> u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png") || u.endsWith(".webp") }
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.surface,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      onOpenAttachment(att)
                    },
                ) {
                  Row(
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.AttachFile,
                      contentDescription = null,
                      modifier = Modifier.size(15.dp),
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                      text = att.name,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    IconButton(
                      onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        val nextAtts = uploadedAtts.filterNot { it.url == att.url }
                        onAnswerChange(composeShortAnswerContent(plainText, nextAtts))
                      },
                      modifier = Modifier.size(28.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "移除附件",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
                if (isImgAtt) {
                  WorkRemoteImage(imageUrl = att.url)
                }
              }
            }
          }
        }
        ChaoxingWorkQuestionType.UNSUPPORTED -> Unit
      }
    } else {
      // Graded / read-only student response zone
      if (question.optionItems.isNotEmpty()) {
        val myKeys = remember(question.myAnswer, question.questionType) {
          extractSelectedOptionKeys(question.myAnswer, question.questionType)
        }
        val rightKeys = remember(question.correctAnswer, question.questionType) {
          extractSelectedOptionKeys(question.correctAnswer, question.questionType)
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
          question.optionItems.forEach { opt ->
            val keyChar = opt.key.uppercase().firstOrNull()
            val isMyPick = keyChar != null && keyChar in myKeys
            val isRightPick = keyChar != null && keyChar in rightKeys
            val rowBg = when {
              isGradedReview && isRightPick -> semantic.successContainer.copy(alpha = 0.55f)
              isGradedReview && isMyPick && question.isCorrect == false -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
              isGradedReview && isMyPick -> semantic.successContainer.copy(alpha = 0.45f)
              else -> MaterialTheme.colorScheme.surface
            }
            val rowFg = when {
              isGradedReview && isRightPick -> semantic.onSuccessContainer
              isGradedReview && isMyPick && question.isCorrect == false -> MaterialTheme.colorScheme.onErrorContainer
              isGradedReview && isMyPick -> semantic.onSuccessContainer
              else -> MaterialTheme.colorScheme.onSurface
            }
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = rowBg,
              contentColor = rowFg,
              border = BorderStroke(
                width = if (isMyPick || isRightPick) 1.dp else 0.5.dp,
                color = when {
                  isGradedReview && isMyPick && question.isCorrect == false -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                  isGradedReview && (isMyPick || isRightPick) -> semantic.success.copy(alpha = 0.5f)
                  else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
              ),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${opt.key}.",
                  style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                  color = rowFg,
                )
                WorkRichContent(
                  segments = opt.richSegments,
                  fallbackText = opt.text,
                  fallbackImages = opt.images,
                  textStyle = MaterialTheme.typography.bodySmall,
                  textColor = rowFg,
                  compactImages = true,
                  enableImageTapZoom = true,
                  modifier = Modifier.weight(1f),
                )
                if (isMyPick) {
                  Text(
                    text = "已选",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (question.isCorrect == false) MaterialTheme.colorScheme.error else semantic.success,
                  )
                }
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
      }
      if (question.myAnswer.isNotBlank() || question.myAnswerImages.isEmpty()) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = when {
              question.myAnswer.isNotBlank() -> "我的作答：${question.myAnswer}"
              question.attachments.isNotEmpty() -> "我的作答：已通过附件提交（点击上方附件卡片可原生预览）"
              else -> "我的作答：未作答（若以附件/拍照提交请点底部官方页核对）"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          )
        }
      }
      if (question.myAnswerImages.isNotEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          question.myAnswerImages.forEach { imgUrl ->
            WorkRemoteImage(imageUrl = imgUrl)
          }
        }
      }
    }

    // ------------------------------------------------------------------------
    // Zone 3: 教师批阅与评价区 (Correctness, Earned Score, Reference Answer, Analysis)
    // ------------------------------------------------------------------------
    if (showReviewZone) {
      Spacer(modifier = Modifier.height(12.dp))
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
      Spacer(modifier = Modifier.height(10.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        WorkZoneHeader(
          icon = Icons.AutoMirrored.Rounded.FactCheck,
          title = "教师批阅与评价区",
          tint = when (question.isCorrect) {
            true -> semantic.success
            false -> MaterialTheme.colorScheme.error
            null -> MaterialTheme.colorScheme.tertiary
          },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          if (question.isCorrect != null) {
            TguStatusPill(
              label = if (question.isCorrect == true) "批阅正确" else "批阅有误",
              dotColor = if (question.isCorrect == true) semantic.success else MaterialTheme.colorScheme.error,
              containerColor = if (question.isCorrect == true) {
                semantic.successContainer.copy(alpha = 0.72f)
              } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
              },
              contentColor = if (question.isCorrect == true) {
                semantic.onSuccessContainer
              } else {
                MaterialTheme.colorScheme.onErrorContainer
              },
            )
          }
          val earnedDisplay = when {
            question.earnedScoreText.isNotBlank() && question.scoreText.isNotBlank() ->
              "得 ${question.earnedScoreText} / ${question.scoreText}"
            question.earnedScoreText.isNotBlank() -> "得 ${question.earnedScoreText}"
            else -> ""
          }
          if (earnedDisplay.isNotBlank()) {
            Text(
              text = earnedDisplay,
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
              color = when (question.isCorrect) {
                true -> semantic.success
                false -> MaterialTheme.colorScheme.error
                null -> MaterialTheme.colorScheme.primary
              },
            )
          }
        }
      }
      if (question.correctAnswer.isNotBlank()) {
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "参考答案：${question.correctAnswer}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          )
        }
      }
      if (question.analysisText.isNotBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        val isTeacherCommentText = question.analysisText.startsWith("教师批语") ||
          question.analysisText.startsWith("老师批语") ||
          question.analysisText.startsWith("教师评语") ||
          question.analysisText.startsWith("评语") ||
          question.analysisText.startsWith("教師批語") ||
          question.analysisText.startsWith("老師批語") ||
          question.analysisText.startsWith("教師評語") ||
          question.analysisText.startsWith("評語")
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = if (isTeacherCommentText) question.analysisText else "答案解析：${question.analysisText}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          )
        }
      }
      if (question.correctAnswer.isBlank() && question.analysisText.isBlank() && question.earnedScoreText.isBlank() && question.isCorrect == null) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "教师暂未公布本题评语或参考答案",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
