package com.togouni.core.designsystem.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMotion
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Exposes whether the enclosing container is expanded to full screen (true inside [TguSecondaryScaffold],
 * false inside modal bottom sheets).
 */
val LocalTguSheetFullScreen = compositionLocalOf { false }

/**
 * Exposes an animated dismiss trigger provided by [TguModalBottomSheet] so internal close
 * buttons ("×", "取消", post-save close) play Material 3's slide-down exit animation before unmounting.
 */
val LocalTguSheetDismiss = compositionLocalOf<(() -> Unit)?> { null }

enum class TguSheetHeightMode {
  /** Fixed ~80% viewport-height sheet (Personalization, Notifications, Diagnostics, Waybill detail, Hub fallbacks). */
  STANDARD_HUB,
  /** Wrap content up to 84% screen height for compact sheets (Today widget peek, Widget Customizer, Week Picker). */
  COMPACT_CONTENT,
}

/**
 * Isolated banner overlay rendered inside modal-sheet windows so reading
 * [LocalTguOverlayBanner] never recomposes the surrounding sheet or [Surface].
 */
@Composable
internal fun TguSheetOverlayBannerHost(
  modifier: Modifier = Modifier,
) {
  val banner = LocalTguOverlayBanner.current
  val pillShape = remember { RoundedCornerShape(24.dp) }
  val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
  AnimatedVisibility(
    visible = !banner.message.isNullOrBlank(),
    enter = TguMotion.floatingToastEnter(),
    exit = TguMotion.floatingToastExit(),
    modifier = modifier,
  ) {
    Surface(
      shape = pillShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.96f else 0.98f),
      contentColor = MaterialTheme.colorScheme.onSurface,
      shadowElevation = 8.dp,
      border = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.65f),
      ),
      modifier = Modifier
        .clip(pillShape)
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = banner.onDismiss,
        ),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(
          modifier = Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        )
        Text(
          text = banner.message.orEmpty(),
          style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

const val TGU_SHEET_DEFAULT_FRACTION = 0.80f
const val TGU_SHEET_FULL_FRACTION = 1.0f
const val TGU_SHEET_FULLSCREEN_THRESHOLD = 0.94f

/**
 * Pure snap resolver retained for sheet gesture math and unit test coverage.
 */
fun resolveSheetSnapTarget(
  currentFraction: Float,
  velocityY: Float,
  defaultFraction: Float = TGU_SHEET_DEFAULT_FRACTION,
  fullFraction: Float = TGU_SHEET_FULL_FRACTION,
): Float {
  val midpoint = defaultFraction + (fullFraction - defaultFraction) * 0.45f
  return when {
    velocityY < -420f -> fullFraction
    velocityY > 420f -> defaultFraction
    currentFraction >= midpoint -> fullFraction
    else -> defaultFraction
  }
}

/**
 * Pure scrim alpha resolver retained for sheet geometry math and unit test coverage.
 */
fun computeSheetScrimAlpha(
  offsetPx: Float,
  collapsedOffsetPx: Float,
  maxSheetPx: Float,
  maxAlpha: Float = 0.42f,
): Float {
  if (offsetPx.isNaN() || maxSheetPx <= collapsedOffsetPx) return 0f
  if (offsetPx <= collapsedOffsetPx) return maxAlpha
  val progress = ((offsetPx - collapsedOffsetPx) / (maxSheetPx - collapsedOffsetPx)).coerceIn(0f, 1f)
  return maxAlpha * (1f - progress)
}

/**
 * Computes top corner rounding factor in `[0f, 1f]`.
 */
fun computeSheetTopCornerFraction(
  offsetPx: Float,
  collapsedOffsetPx: Float,
): Float {
  if (offsetPx.isNaN()) return 1f
  if (collapsedOffsetPx <= 1f) return 0f
  return (offsetPx / collapsedOffsetPx).coerceIn(0f, 1f)
}

/**
 * Computes dynamic top status-bar inset in pixels.
 */
fun computeSheetTopStatusInsetPx(
  offsetPx: Float,
  statusBarTopPx: Float,
): Float {
  if (offsetPx.isNaN() || statusBarTopPx <= 0f) return 0f
  return (statusBarTopPx - offsetPx).coerceIn(0f, statusBarTopPx)
}

/**
 * Pure gesture gate deciding whether vertical nested-scroll should react to a nested fling.
 */
fun shouldSheetHandleNestedFling(
  velocityX: Float,
  velocityY: Float,
  verticalSheetDragActive: Boolean,
): Boolean {
  if (verticalSheetDragActive) return true
  val absX = abs(velocityX)
  val absY = abs(velocityY)
  if (absX > 0f && absX >= absY) return false
  return absY > 1f
}

/**
 * Unified Material 3 modal bottom sheet used across all height modes so every popup menu
 * shares the same flicker-free entrance, predictive-back, drag-dismiss, and slide-down exit
 * animation as the Today home widget peek sheets.
 *
 * - [TguSheetHeightMode.STANDARD_HUB]: bounded ~80% viewport height so callers using
 *   `fillMaxSize()` / `weight(1f)` / `LazyColumn` / `HorizontalPager` lay out consistently.
 * - [TguSheetHeightMode.COMPACT_CONTENT]: wraps content up to 84% screen height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TguModalBottomSheet(
  onDismissRequest: () -> Unit,
  heightMode: TguSheetHeightMode = TguSheetHeightMode.STANDARD_HUB,
  content: @Composable ColumnScope.() -> Unit,
) {
  val configuration = LocalConfiguration.current
  val screenHeightDp = configuration.screenHeightDp.toFloat().coerceAtLeast(320f)
  val maxCompactHeight = (screenHeightDp * 0.84f).dp
  // Subtract ~48dp drag handle & bottom inset overhead so total visible sheet sits right around ~80%
  val standardHubHeight = (screenHeightDp * 0.74f).coerceIn(220f, screenHeightDp * 0.78f).dp
  val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

  val sheetScope = rememberCoroutineScope()
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val isDismissingRef = remember { booleanArrayOf(false) }
  val hasDispatchedDismissRef = remember { booleanArrayOf(false) }
  val latestOnDismiss by rememberUpdatedState(onDismissRequest)

  val dispatchDismissOnce = remember {
    {
      if (!hasDispatchedDismissRef[0]) {
        hasDispatchedDismissRef[0] = true
        latestOnDismiss()
      }
    }
  }

  val animatedDismiss = remember(sheetState, sheetScope) {
    {
      if (!isDismissingRef[0]) {
        isDismissingRef[0] = true
        sheetScope.launch {
          try {
            sheetState.hide()
          } finally {
            dispatchDismissOnce()
          }
        }
      }
    }
  }

  val sheetVisualStyle = LocalTguSurfaceVisualStyle.current.copy(
    wallpaperActive = false,
    wallpaperHazeState = null,
  )

  ModalBottomSheet(
    onDismissRequest = dispatchDismissOnce,
    sheetState = sheetState,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor = MaterialTheme.colorScheme.onSurface,
    dragHandle = { BottomSheetDefaults.DragHandle() },
    properties = ModalBottomSheetProperties(
      isAppearanceLightStatusBars = !isDarkTheme,
      isAppearanceLightNavigationBars = !isDarkTheme,
    ),
  ) {
    CompositionLocalProvider(
      LocalTguSheetFullScreen provides false,
      LocalTguSheetDismiss provides animatedDismiss,
      LocalTguSurfaceVisualStyle provides sheetVisualStyle,
    ) {
      val containerModifier = when (heightMode) {
        TguSheetHeightMode.STANDARD_HUB -> Modifier
          .fillMaxWidth()
          .height(standardHubHeight)
        TguSheetHeightMode.COMPACT_CONTENT -> Modifier
          .fillMaxWidth()
          .heightIn(max = maxCompactHeight)
      }
      Box(modifier = containerModifier) {
        Column(
          modifier = if (heightMode == TguSheetHeightMode.STANDARD_HUB) {
            Modifier.fillMaxSize()
          } else {
            Modifier.fillMaxWidth()
          },
          content = content,
        )
        TguSheetOverlayBannerHost(
          modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 6.dp, start = 16.dp, end = 16.dp),
        )
      }
    }
  }
}
