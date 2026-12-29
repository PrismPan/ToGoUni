package com.togouni.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiTextSwap
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiSymbolEffect
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.theme.tguSemanticColors
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.effect.symbol.MochiSymbolEffect
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.navigation.mochiScrollEdgeFade
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Immutable
data class TguSurfaceVisualStyle(
  val wallpaperActive: Boolean = false,
  val cardBlurDp: Float = 0f,
  val cardOpacity: Float = 1f,
  val performanceTier: VisualPerformanceTier = VisualPerformanceTier.HIGH,
)

val LocalTguSurfaceVisualStyle = compositionLocalOf { TguSurfaceVisualStyle() }

enum class TguLayoutMode(val label: String, val subtitle: String) {
  AUTO("自动适配", "根据屏幕宽度自动切换列数"),
  COMPACT_GRID("双列紧凑", "紧凑卡片栅格"),
  RELAXED_LIST("单列舒展", "宽幅舒展单列排布"),
}

enum class ShieldHealthState {
  OK,
  WARNING,
  ERROR,
}

/** Resolves effective grid column count from screen width and user layout preference. */
fun resolveAdaptiveColumns(maxWidth: Dp, layoutMode: TguLayoutMode): Int = when (layoutMode) {
  TguLayoutMode.RELAXED_LIST -> 1
  TguLayoutMode.COMPACT_GRID -> if (maxWidth >= 720.dp) 3 else 2
  TguLayoutMode.AUTO -> when {
    maxWidth >= 760.dp -> 3
    maxWidth >= 360.dp -> 2
    else -> 1
  }
}

/**
 * Pure-Mochi fixed-coordinate top bar shared across root tabs so title position never jumps.
 * Renders a crisp static title per tab slot so MochiTabScaffold's own depth transition handles
 * tab switches without double-crossfade flicker.
 */
@Composable
fun TguTopBar(
  title: String,
  modifier: Modifier = Modifier,
  background: Color = MochiDefaults.groupedBackground(),
  trailingActions: @Composable RowScope.() -> Unit = {},
) {
  Box(
    modifier = modifier
      .fillMaxWidth()
      .mochiScrollEdgeFade(background),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .height(60.dp)
        .padding(horizontal = 16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      TguMochiTextSwap(
        text = title,
        style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.Bold),
        color = MochiTheme.colorScheme.onBackground,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        contentAlignment = Alignment.CenterStart,
        label = "tgu_topbar_title",
        modifier = Modifier.weight(1f),
      )

      Row(
        modifier = Modifier.heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = trailingActions,
      )
    }
  }
}

/**
 * Pure Mochi-native top-bar health shield button backed directly by [MochiBarIconButton] so it
 * automatically shares Liquid Glass refraction, BarFlex elastic press physics, and exact optical
 * sizing with sibling [ui.feice.mochi.basic.MochiBarGroup] controls.
 */
@Composable
fun DynamicHealthShieldIcon(
  state: ShieldHealthState,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = MochiTheme.tguSemanticColors
  val policy = rememberTguMotionPolicy()
  val targetColor = when (state) {
    ShieldHealthState.OK -> semantic.success
    ShieldHealthState.WARNING -> semantic.warning
    ShieldHealthState.ERROR -> MochiTheme.colorScheme.error
  }
  val shieldColor by if (policy.enableSymbolMotion) {
    animateColorAsState(
      targetValue = targetColor,
      animationSpec = TguMochiMotion.controlColor,
      label = "shield_color",
    )
  } else {
    androidx.compose.runtime.remember(targetColor) { androidx.compose.runtime.mutableStateOf(targetColor) }
  }
  val desc = when (state) {
    ShieldHealthState.OK -> "服务状态：正常"
    ShieldHealthState.WARNING -> "服务状态：需注意"
    ShieldHealthState.ERROR -> "服务状态：异常"
  }
  val showAlertDot = state != ShieldHealthState.OK

  val shieldIconName = when (state) {
    ShieldHealthState.OK -> TguIconNames.SHIELD_OK
    ShieldHealthState.WARNING -> TguIconNames.SHIELD_WARN
    ShieldHealthState.ERROR -> TguIconNames.SHIELD_ERROR
  }
  val symbolEffect = when (state) {
    ShieldHealthState.OK -> MochiSymbolEffect.Bounce()
    ShieldHealthState.WARNING, ShieldHealthState.ERROR -> MochiSymbolEffect.Wiggle()
  }

  // Render the optional warning/error indicator dot inside MochiBarIconButton instead of
  // MochiBadgedBox (which delegates to Mochi 0.7.0's MochiBadge/MochiBlurCrossfade and strands
  // the dot outside MochiBarIconButton's BarFlex press-expansion layer).
  MochiBarIconButton(
    onClick = onClick,
    navId = TguNavIds.ACTION_HEALTH,
    contentKey = "today.shield",
    modifier = modifier.semantics { contentDescription = desc },
  ) {
    Box(
      modifier = Modifier.size(24.dp),
      contentAlignment = Alignment.Center,
    ) {
      TguIcon(
        name = shieldIconName,
        contentDescription = null,
        tint = shieldColor,
        size = 20.dp,
        style = if (state == ShieldHealthState.OK) MochiIconStyle.Filled else MochiIconStyle.Outline,
        modifier = Modifier.tguMochiSymbolEffect(effect = symbolEffect, trigger = state),
      )
      if (showAlertDot) {
        Box(
          modifier = Modifier
            .align(Alignment.TopEnd)
            .size(6.dp)
            .background(shieldColor, CircleShape),
        )
      }
    }
  }
}
