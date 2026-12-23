package com.togouni.core.designsystem.components

import android.view.HapticFeedbackConstants
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException

/**
 * Immersive full-screen secondary page container launched from CampusHubTab.
 * Provides:
 * - Top back bar with title, optional subtitle, and trailing actions / overflow slot
 * - Native Android 14+ [PredictiveBackHandler] with smooth scale & edge translation preview
 * - Dedicated [hazeSource] feeding the bottom [FloatingSubTabBar] & [FloatingGlassSnackbar]
 * - [LocalTguSheetFullScreen] = true so shared content slots expose full-screen capabilities
 */
@Composable
fun TguSecondaryScaffold(
  title: String,
  subtitle: String? = null,
  onNavigateBack: () -> Unit,
  backEnabled: Boolean = true,
  isDismissing: Boolean = false,
  subTabs: List<GlassSubTab> = emptyList(),
  selectedSubTabIndex: Int = 0,
  onSelectSubTab: (Int) -> Unit = {},
  showSubTabBar: Boolean = subTabs.isNotEmpty(),
  statusBanner: String? = null,
  onDismissBanner: () -> Unit = {},
  trailingActions: @Composable RowScope.() -> Unit = {},
  content: @Composable (bottomClearance: Dp) -> Unit,
) {
  val tier = LocalTguPerformanceTier.current
  val view = LocalView.current
  val secondaryHazeState = rememberHazeState()
  val backProgress = remember { Animatable(0f) }
  var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

  PredictiveBackHandler(enabled = backEnabled && !isDismissing) { progressFlow ->
    var committed = false
    try {
      progressFlow.collect { event ->
        backSwipeEdge = event.swipeEdge
        backProgress.snapTo(event.progress.coerceIn(0f, 1f))
      }
      committed = true
      onNavigateBack()
    } catch (_: CancellationException) {
      if (!committed) {
        backProgress.animateTo(
          targetValue = 0f,
          animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        )
      }
    }
  }

  // Continue the predictive-back shrink/glide smoothly during exit instead of snapping back to 0f.
  LaunchedEffect(isDismissing) {
    if (isDismissing) {
      if (backProgress.value > 0.001f) {
        backProgress.animateTo(
          targetValue = 1f,
          animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        )
      }
    } else if (backProgress.value > 0f) {
      backProgress.snapTo(0f)
    }
  }

  val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val effectiveShowSubBar = showSubTabBar && subTabs.isNotEmpty()
  val bottomClearance = (if (effectiveShowSubBar) 104.dp else 20.dp) + navBarBottomPadding
  val snackbarBottomPadding = if (effectiveShowSubBar) 94.dp else 20.dp
  val cornerShape = remember { RoundedCornerShape(28.dp) }

  CompositionLocalProvider(LocalTguSheetFullScreen provides true) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .drawBehind {
          val p = backProgress.value
          if (p > 0.001f) {
            drawRect(Color.Black.copy(alpha = (0.16f * (1f - p)).coerceAtLeast(0f)))
          }
        },
    ) {
      Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer {
            val p = backProgress.value
            if (p > 0.001f) {
              val scale = 1f - 0.08f * p
              val direction = if (backSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
              scaleX = scale
              scaleY = scale
              translationX = size.width * 0.06f * p * direction
              shape = cornerShape
              clip = true
            } else {
              shape = RectangleShape
              clip = false
            }
          },
      ) {
      Box(modifier = Modifier.fillMaxSize()) {
        val sourceModifier = if (tier.supportsNavBarGlass) {
          Modifier.hazeSource(secondaryHazeState)
        } else {
          Modifier
        }

        Column(
          modifier = Modifier
            .fillMaxSize()
            .then(sourceModifier)
            .imePadding(),
        ) {
          // Unified Secondary Top Bar
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .background(MaterialTheme.colorScheme.background)
              .statusBarsPadding()
              .height(64.dp)
              .padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            IconButton(
              onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onNavigateBack()
              },
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = MaterialTheme.colorScheme.onBackground,
              )
            }
            AnimatedContent(
              targetState = title to subtitle,
              transitionSpec = {
                (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                  slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 12 })
                  .togetherWith(
                    fadeOut(tween(130, easing = FastOutSlowInEasing)) +
                      slideOutHorizontally(tween(130, easing = FastOutSlowInEasing)) { -it / 12 },
                  )
              },
              label = "secondary_topbar_title",
              modifier = Modifier.weight(1f),
            ) { (currentTitle, currentSubtitle) ->
              Column {
                Text(
                  text = currentTitle,
                  style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                  color = MaterialTheme.colorScheme.onBackground,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (!currentSubtitle.isNullOrBlank()) {
                  Text(
                    text = currentSubtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp),
              content = trailingActions,
            )
          }

          Box(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
          ) {
            content(bottomClearance)
          }
        }

        AnimatedVisibility(
          visible = effectiveShowSubBar,
          enter = if (tier == VisualPerformanceTier.LITE) {
            fadeIn(animationSpec = tween(150, easing = FastOutSlowInEasing))
          } else {
            fadeIn(animationSpec = TguMotion.effectsFast()) +
              slideInVertically(animationSpec = TguMotion.spatialSpec(tier)) { it / 2 }
          },
          exit = if (tier == VisualPerformanceTier.LITE) {
            fadeOut(animationSpec = tween(120, easing = FastOutSlowInEasing))
          } else {
            fadeOut(animationSpec = TguMotion.effectsFast()) +
              slideOutVertically(animationSpec = TguMotion.effectsFast()) { it / 2 }
          },
          modifier = Modifier.align(Alignment.BottomCenter),
        ) {
          FloatingSubTabBar(
            tabs = subTabs,
            selectedIndex = selectedSubTabIndex,
            onSelectIndex = onSelectSubTab,
            hazeState = secondaryHazeState,
          )
        }

        FloatingGlassSnackbar(
          message = statusBanner,
          hazeState = if (tier.supportsNavBarGlass) secondaryHazeState else null,
          onDismiss = onDismissBanner,
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = snackbarBottomPadding, start = 20.dp, end = 20.dp),
        )
        }
      }
    }
  }
}
