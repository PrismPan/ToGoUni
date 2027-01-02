package com.togouni.core.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * Centered icon container backed by [MochiSurface].
 * Explicitly fills bounds with [Alignment.Center] because [MochiSurface] defaults to TopStart
 * without propagating minimum constraints.
 */
@Composable
fun TguMochiIconBadge(
  iconName: String,
  tint: Color,
  containerColor: Color,
  modifier: Modifier = Modifier,
  size: Dp = 36.dp,
  iconSize: Dp = 18.dp,
  shape: Shape = CircleShape,
  contentDescription: String? = null,
) {
  MochiSurface(
    shape = shape,
    color = containerColor,
    contentColor = tint,
    modifier = modifier.size(size),
  ) {
    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      TguIcon(
        name = iconName,
        contentDescription = contentDescription,
        tint = tint,
        size = iconSize,
      )
    }
  }
}

/**
 * Unified centered empty state delegating directly to Mochi 0.8.8's jump-free native
 * [MochiEmptyState] while keeping semantic [TguIcon] lookup and optional Tonal recovery CTA.
 */
@Composable
fun TguMochiEmptyState(
  title: String,
  modifier: Modifier = Modifier,
  message: String? = null,
  iconName: String? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
) {
  MochiEmptyState(
    title = title,
    modifier = modifier,
    message = message?.takeIf { it.isNotBlank() },
    icon = iconName?.takeIf { it.isNotBlank() }?.let { resolvedIcon ->
      {
        TguIcon(
          name = resolvedIcon,
          contentDescription = null,
          size = 36.dp,
          tint = MochiTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    action = if (!actionLabel.isNullOrBlank() && onAction != null) {
      {
        MochiButton(
          onClick = onAction,
          style = MochiButtonStyle.Tonal,
        ) {
          Text(actionLabel)
        }
      }
    } else {
      null
    },
  )
}
