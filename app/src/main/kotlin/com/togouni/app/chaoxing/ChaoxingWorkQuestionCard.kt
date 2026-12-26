package com.togouni.app.chaoxing

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkOption
import com.togouni.core.model.ChaoxingWorkQuestion
import com.togouni.core.model.ChaoxingWorkQuestionType
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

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
  iconName: String,
  title: String,
  tint: Color = MochiTheme.colorScheme.primary,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    TguIcon(
      name = iconName,
      contentDescription = null,
      size = 14.dp,
      tint = tint,
    )
    Text(
      text = title,
      style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Bold),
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
  val semantic = MochiTheme.tguSemanticColors
  val isAnswered = currentAnswer.isNotBlank()
  val showReviewZone = isGradedReview ||
    question.earnedScoreText.isNotBlank() ||
    question.correctAnswer.isNotBlank() ||
    question.analysisText.isNotBlank() ||
    question.isCorrect != null

  TguMochiListCard(showDividers = false) {
    Column(modifier = Modifier.padding(16.dp)) {
      // Zone 1: 题目区
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          WorkZoneHeader(
            iconName = TguIconNames.CLIPBOARD_LIST,
            title = "第 ${question.index} 题",
            tint = MochiTheme.colorScheme.primary,
          )
          if (question.typeLabel.isNotBlank()) {
            TguMochiStatusChip(
              text = question.typeLabel,
              tone = TguMochiTone.NEUTRAL,
            )
          }
        }
        if (question.scoreText.isNotBlank()) {
          Text(
            text = "满分 ${question.scoreText}",
            style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(modifier = Modifier.height(8.dp))
      WorkRichContent(
        segments = question.stemSegments,
        fallbackText = question.stemText,
        fallbackImages = question.stemImages,
        textStyle = MochiTheme.textStyles.body,
        textColor = MochiTheme.colorScheme.onSurface,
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
      MochiHorizontalDivider()
      Spacer(modifier = Modifier.height(10.dp))

      // Zone 2: 学生作答区
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        WorkZoneHeader(
          iconName = TguIconNames.EDIT,
          title = "学生作答区",
          tint = MochiTheme.colorScheme.secondary,
        )
        if (interactive && isAnswered) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            TguIcon(
              name = TguIconNames.CHECK_CIRCLE,
              contentDescription = null,
              size = 13.dp,
              tint = semantic.success,
            )
            Text(
              text = "已作答",
              style = MochiTheme.textStyles.labelSmall,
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
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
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
                  style = MochiTheme.textStyles.labelSmall,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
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
                MochiSurface(
                  shape = MochiRoundedRectangle(14.dp),
                  color = if (selected) {
                    MochiTheme.colorScheme.primaryContainer
                  } else {
                    MochiTheme.colorScheme.surfaceContainerLow
                  },
                  contentColor = if (selected) {
                    MochiTheme.colorScheme.onPrimaryContainer
                  } else {
                    MochiTheme.colorScheme.onSurface
                  },
                  onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAnswerChange(key)
                  },
                  modifier = Modifier.weight(1f),
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    if (selected) {
                      TguIcon(
                        name = TguIconNames.CHECK,
                        contentDescription = null,
                        size = 16.dp,
                        tint = MochiTheme.colorScheme.primary,
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                      text = label,
                      style = MochiTheme.textStyles.titleSmall.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                      ),
                      color = if (selected) {
                        MochiTheme.colorScheme.onPrimaryContainer
                      } else {
                        MochiTheme.colorScheme.onSurface
                      },
                    )
                  }
                }
              }
            }
          }
          ChaoxingWorkQuestionType.FILL_BLANK -> {
            MochiTextField(
              value = currentAnswer,
              onValueChange = onAnswerChange,
              placeholder = "请输入填空答案",
              singleLine = false,
              maxLines = 3,
              clearButton = false,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          ChaoxingWorkQuestionType.SHORT_ANSWER -> {
            val (plainText, uploadedAtts) = remember(currentAnswer) { parseShortAnswerContent(currentAnswer) }
            MochiTextField(
              value = plainText,
              onValueChange = { nextText ->
                onAnswerChange(composeShortAnswerContent(nextText, uploadedAtts))
              },
              placeholder = "请输入简答文字内容",
              singleLine = false,
              maxLines = 8,
              clearButton = false,
              modifier = Modifier.fillMaxWidth(),
            )
            if (canUploadAttachment) {
              Spacer(modifier = Modifier.height(8.dp))
              MochiButton(
                enabled = !uploadBusy,
                onClick = {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onRequestUploadAttachment()
                },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.fillMaxWidth(),
              ) {
                if (uploadBusy) {
                  MochiProgressRing(progress = null, size = 15.dp, strokeWidth = 2.dp)
                } else {
                  TguIcon(name = TguIconNames.UPLOAD, contentDescription = null, size = 16.dp)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = if (uploadBusy) "正在上传附件到学习通…" else "上传图片 / 文件附件",
                  style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                )
              }
            }
            TguMochiExpandable(
              visible = uploadedAtts.isNotEmpty(),
              label = "work_uploaded_attachments",
            ) {
              Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                uploadedAtts.forEach { att ->
                  val isImgAtt = att.fileType.uppercase() in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF") ||
                    att.url.lowercase().let { u -> u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png") || u.endsWith(".webp") }
                  MochiSurface(
                    shape = MochiRoundedRectangle(10.dp),
                    color = MochiTheme.colorScheme.surfaceContainerLow,
                    contentColor = MochiTheme.colorScheme.onSurface,
                    onClick = {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      onOpenAttachment(att)
                    },
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      TguIcon(
                        name = TguIconNames.PAPERCLIP,
                        contentDescription = null,
                        size = 15.dp,
                        tint = MochiTheme.colorScheme.primary,
                      )
                      Text(
                        text = att.name,
                        style = MochiTheme.textStyles.bodySmall,
                        color = MochiTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                      )
                      MochiIconButton(
                        onClick = {
                          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                          val nextAtts = uploadedAtts.filterNot { it.url == att.url }
                          onAnswerChange(composeShortAnswerContent(plainText, nextAtts))
                        },
                        size = MochiButtonDefaults.IconSizeSmall,
                        style = MochiButtonStyle.Text,
                      ) {
                        TguIcon(
                          name = TguIconNames.CLOSE,
                          contentDescription = "移除附件",
                          size = 15.dp,
                          tint = MochiTheme.colorScheme.onSurfaceVariant,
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
                isGradedReview && isMyPick && question.isCorrect == false -> MochiTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                isGradedReview && isMyPick -> semantic.successContainer.copy(alpha = 0.45f)
                else -> MochiTheme.colorScheme.surfaceContainerLow
              }
              val rowFg = when {
                isGradedReview && isRightPick -> semantic.onSuccessContainer
                isGradedReview && isMyPick && question.isCorrect == false -> MochiTheme.colorScheme.onErrorContainer
                isGradedReview && isMyPick -> semantic.onSuccessContainer
                else -> MochiTheme.colorScheme.onSurface
              }
              MochiSurface(
                shape = MochiRoundedRectangle(14.dp),
                color = rowBg,
                contentColor = rowFg,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  MochiSurface(
                    shape = CircleShape,
                    color = if (isRightPick || isMyPick) rowFg.copy(alpha = 0.16f) else MochiTheme.colorScheme.surfaceContainerHigh,
                    contentColor = rowFg,
                    modifier = Modifier.size(28.dp),
                  ) {
                    Box(
                      modifier = Modifier.fillMaxSize(),
                      contentAlignment = Alignment.Center,
                    ) {
                      Text(
                        text = opt.key,
                        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = rowFg,
                        maxLines = 1,
                        softWrap = false,
                      )
                    }
                  }
                  WorkRichContent(
                    segments = opt.richSegments,
                    fallbackText = opt.text,
                    fallbackImages = opt.images,
                    textStyle = MochiTheme.textStyles.bodySmall,
                    textColor = rowFg,
                    compactImages = true,
                    enableImageTapZoom = true,
                    modifier = Modifier.weight(1f),
                  )
                  if (isMyPick) {
                    Text(
                      text = "已选",
                      style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                      color = if (question.isCorrect == false) MochiTheme.colorScheme.error else semantic.success,
                    )
                  }
                }
              }
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
        }
        if (question.myAnswer.isNotBlank() || question.myAnswerImages.isEmpty()) {
          MochiSurface(
            shape = MochiRoundedRectangle(14.dp),
            color = MochiTheme.colorScheme.surfaceContainerLow,
            contentColor = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = when {
                question.myAnswer.isNotBlank() -> "我的作答：${question.myAnswer}"
                question.attachments.isNotEmpty() -> "我的作答：已通过附件提交（点击上方附件卡片可原生预览）"
                else -> "我的作答：未作答（若以附件/拍照提交请点底部官方页核对）"
              },
              style = MochiTheme.textStyles.bodySmall,
              color = MochiTheme.colorScheme.onSurface,
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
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

      // Zone 3: 教师批阅与评价区
      if (showReviewZone) {
        Spacer(modifier = Modifier.height(12.dp))
        MochiHorizontalDivider()
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          WorkZoneHeader(
            iconName = TguIconNames.CHAOXING_SIGNIN,
            title = "教师批阅与评价区",
            tint = when (question.isCorrect) {
              true -> semantic.success
              false -> MochiTheme.colorScheme.error
              null -> MochiTheme.colorScheme.tertiary
            },
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (question.isCorrect != null) {
              TguMochiStatusChip(
                text = if (question.isCorrect == true) "批阅正确" else "批阅有误",
                tone = if (question.isCorrect == true) TguMochiTone.SUCCESS else TguMochiTone.ERROR,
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
                style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = when (question.isCorrect) {
                  true -> semantic.success
                  false -> MochiTheme.colorScheme.error
                  null -> MochiTheme.colorScheme.primary
                },
              )
            }
          }
        }
        if (question.correctAnswer.isNotBlank()) {
          Spacer(modifier = Modifier.height(8.dp))
          MochiSurface(
            shape = MochiRoundedRectangle(14.dp),
            color = MochiTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            contentColor = MochiTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "参考答案：${question.correctAnswer}",
              style = MochiTheme.textStyles.bodySmall,
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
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
          MochiSurface(
            shape = MochiRoundedRectangle(14.dp),
            color = MochiTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
            contentColor = MochiTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (isTeacherCommentText) question.analysisText else "答案解析：${question.analysisText}",
              style = MochiTheme.textStyles.bodySmall,
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            )
          }
        }
        if (question.correctAnswer.isBlank() && question.analysisText.isBlank() && question.earnedScoreText.isBlank() && question.isCorrect == null) {
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "教师暂未公布本题评语或参考答案",
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
