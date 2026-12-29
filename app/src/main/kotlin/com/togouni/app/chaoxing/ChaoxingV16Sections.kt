package com.togouni.app.chaoxing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguMochiPayloadSheet
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkDraft
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

// ============================================================================
// Shared Chaoxing V1.6 UI Components (SubPage Header, Section Label, Sheets)
// ============================================================================

/**
 * Describes a Level-3 detail screen header (e.g. Library Seat Picker, Work Detail, or Course Chapters)
 * so [TguMochiSecondaryScaffold] can morph its unified title bar and intercept Back cleanly.
 */
data class ChaoxingSubPageHeader(
  val title: String,
  val subtitle: String = "",
  val onBack: () -> Unit,
  val isFavorite: Boolean? = null,
  val onToggleFavorite: (() -> Unit)? = null,
  val onRefresh: (() -> Unit)? = null,
  val refreshBusy: Boolean = false,
  val onOpenWeb: (() -> Unit)? = null,
)

@Composable
internal fun ChaoxingSectionLabel(
  title: String,
  count: Int,
  modifier: Modifier = Modifier.fillMaxWidth(),
) {
  Row(
    modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = title,
      style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
      color = MochiTheme.colorScheme.onBackground,
    )
    Text(
      text = "($count)",
      style = MochiTheme.textStyles.labelMedium,
      color = MochiTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
internal fun ChaoxingCodeSignInDialog(
  target: ChaoxingSignInActivity?,
  onDismiss: () -> Unit,
  onSubmit: (activeId: String, code: String) -> Unit,
) {
  TguMochiPayloadSheet(
    value = target,
    title = { item -> "${item.signInType.label} — ${item.courseName}" },
    onDismiss = onDismiss,
    detents = listOf(MochiSheetDetent.Medium),
  ) { activeTarget ->
    var codeInput by remember(activeTarget.activeId) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(
        text = "请输入老师现场公布的签到码或手势数字序列，点击后手动提交一次。",
        style = MochiTheme.textStyles.bodySmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
      MochiTextField(
        value = codeInput,
        onValueChange = { codeInput = it },
        placeholder = "签到码 / 手势数字",
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        MochiButton(
          onClick = onDismiss,
          style = MochiButtonStyle.Tonal,
          modifier = Modifier.weight(1f),
        ) {
          Text("取消")
        }
        MochiButton(
          onClick = { onSubmit(activeTarget.activeId, codeInput.trim()) },
          enabled = codeInput.isNotBlank(),
          modifier = Modifier.weight(1f),
        ) {
          Text("提交签到")
        }
      }
    }
  }
}

@Composable
internal fun ChaoxingWorkDraftEditorBlock(
  todo: ChaoxingTodoItem,
  existingDraft: ChaoxingWorkDraft?,
  onSaveDraft: (String) -> Unit,
  onDeleteDraft: () -> Unit,
) {
  val context = LocalContext.current
  var draftText by remember(todo.id, existingDraft?.updatedAtEpochMs) {
    mutableStateOf(existingDraft?.answerText.orEmpty())
  }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    MochiHorizontalDivider()
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (existingDraft != null) "本地离线草稿（已保存）" else "本地离线草稿",
        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MochiTheme.colorScheme.primary,
      )
      if (draftText.isNotBlank()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MochiButton(
            onClick = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              cm?.setPrimaryClip(ClipData.newPlainText("chaoxing_work_draft", draftText))
            },
            style = MochiButtonStyle.Text,
          ) {
            TguIcon(name = TguIconNames.COPY, contentDescription = null, size = 14.dp)
            Spacer(modifier = Modifier.width(4.dp))
            Text("复制", style = MochiTheme.textStyles.labelSmall)
          }
          if (existingDraft != null) {
            MochiButton(
              onClick = {
                draftText = ""
                onDeleteDraft()
              },
              style = MochiButtonStyle.Text,
            ) {
              Text("清空", style = MochiTheme.textStyles.labelSmall)
            }
          }
        }
      }
    }
    MochiTextField(
      value = draftText,
      onValueChange = { draftText = it },
      placeholder = "在此起草作业要点或正文，离线存于本地，提交时一键复制至学习通",
      singleLine = false,
      maxLines = 6,
      clearButton = false,
      modifier = Modifier.fillMaxWidth(),
    )
    TguMochiExpandable(
      visible = draftText.trim() != existingDraft?.answerText?.trim().orEmpty(),
      label = "chaoxing_draft_save_btn",
    ) {
      MochiButton(
        onClick = { onSaveDraft(draftText) },
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("保存离线草稿")
      }
    }
  }
}
