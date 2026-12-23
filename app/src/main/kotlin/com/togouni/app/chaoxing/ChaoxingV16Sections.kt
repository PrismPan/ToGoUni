package com.togouni.app.chaoxing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.togouni.core.model.ChaoxingSignInActivity
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkDraft

// ============================================================================
// Shared Chaoxing V1.6 UI Components (SubPage Header, Section Label, Dialogs)
// ============================================================================

/**
 * Describes a Level-3 detail screen header (e.g. Library Seat Picker or Course Chapters)
 * so [TguSecondaryScaffold] can morph its unified top bar and intercept Back cleanly.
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
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = "($count)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
internal fun ChaoxingCodeSignInDialog(
  target: ChaoxingSignInActivity,
  onDismiss: () -> Unit,
  onSubmit: (code: String) -> Unit,
) {
  var codeInput by remember(target.activeId) { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("${target.signInType.label} · ${target.courseName}") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "请输入老师现场公布的签到码或手势数字序列，点击后手动提交一次。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = codeInput,
          onValueChange = { codeInput = it },
          label = { Text("签到码 / 手势数字") },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(codeInput.trim()) },
        enabled = codeInput.isNotBlank(),
      ) {
        Text("提交签到")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("取消") }
    },
  )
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
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (existingDraft != null) "本地离线草稿（已保存）" else "本地离线草稿",
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
      )
      if (draftText.isNotBlank()) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          TextButton(
            onClick = {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              cm?.setPrimaryClip(ClipData.newPlainText("chaoxing_work_draft", draftText))
            },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
          ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("复制", style = MaterialTheme.typography.labelSmall)
          }
          if (existingDraft != null) {
            TextButton(
              onClick = {
                draftText = ""
                onDeleteDraft()
              },
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
              Text("清空", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
      }
    }
    OutlinedTextField(
      value = draftText,
      onValueChange = { draftText = it },
      placeholder = { Text("在此起草作业要点或正文，离线存于本地，提交时一键复制至学习通", style = MaterialTheme.typography.bodySmall) },
      minLines = 3,
      maxLines = 6,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    AnimatedVisibility(visible = draftText.trim() != existingDraft?.answerText?.trim().orEmpty()) {
      FilledTonalButton(
        onClick = { onSaveDraft(draftText) },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("保存离线草稿")
      }
    }
  }
}
