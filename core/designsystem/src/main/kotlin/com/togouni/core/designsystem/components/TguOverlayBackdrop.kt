package com.togouni.core.designsystem.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource

/**
 * Carries an acyclic [MochiBackdrop] recorded outside popup overlays (`InWindowOverlay`) while
 * keeping [ui.feice.mochi.effect.glass.LocalMochiBackdrop] `null` inside page/sheet content trees
 * so inline `GlassRole.Control` widgets (e.g. `MochiSearchBar`) can never self-sample their own
 * ancestor `RenderNode`.
 *
 * Popup hosts (`TguMochiFilterDropdown`, `TguMochiIconDropdown`, `TguMochiListPickerRow`,
 * `TguMochiDialog`, `TguMochiConfirmDialog`, `TguMochiSheet`, `TguMochiLazySheet`) bridge this
 * backdrop locally into `LocalMochiBackdrop` right at the overlay boundary so every floating menu,
 * alert dialog, and bottom sheet renders unified Mochi AGSL Liquid Glass while WebView routes
 * supply `null` for 100% Vulkan safety.
 */
val LocalTguOverlayBackdrop = compositionLocalOf<MochiBackdrop?> { null }

/**
 * Reference-counted demand token paired with [TguDemandBackdropBox] so parent scaffolds only
 * attach [mochiBackdropSource] while at least one modal sheet, dialog, or dropdown overlay is
 * mounted/animating (`hasReaders == true`). When idle, the host pays zero offscreen `GraphicsLayer`
 * allocation, recording, or nested-glass recomposition cost.
 */
@Stable
class TguOverlayBackdropDemand {
  private var readers by mutableIntStateOf(0)

  val hasReaders: Boolean
    get() = readers > 0

  fun acquire() {
    readers += 1
  }

  fun release() {
    if (readers > 0) {
      readers -= 1
    }
  }
}

/**
 * Pairs with [LocalTguOverlayBackdrop] when the host uses demand-driven [TguDemandBackdropBox].
 */
val LocalTguOverlayBackdropDemand = compositionLocalOf<TguOverlayBackdropDemand?> { null }

/**
 * Demand-driven [mochiBackdropSource] host that isolates [TguOverlayBackdropDemand.hasReaders]
 * reads inside its own minimal restart scope so toggling capture on overlay open/close never
 * recomposes the parent scaffold or page content tree. Mirrors Mochi's own `MochiPageMenuHost`
 * lazy capture pattern (`mochiBackdropSource(if (hasReaders) backdrop else null)`) using 100%
 * public Mochi APIs, while staying completely untouched when [enabled] is false (Parcel / WebView
 * routes) for 100% Vulkan safety.
 */
@Composable
fun TguDemandBackdropBox(
  backdrop: MochiBackdrop?,
  demand: TguOverlayBackdropDemand?,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  content: @Composable BoxScope.() -> Unit,
) {
  val activeBackdrop = if (enabled && backdrop != null && demand != null && demand.hasReaders) {
    backdrop
  } else {
    null
  }
  Box(
    modifier = modifier.mochiBackdropSource(activeBackdrop),
  ) {
    TguDemandBackdropContentSlot(scope = this, content = content)
  }
}

@Composable
private fun TguDemandBackdropContentSlot(
  scope: BoxScope,
  content: @Composable BoxScope.() -> Unit,
) {
  scope.content()
}

/**
 * Acquires [LocalTguOverlayBackdropDemand] synchronously while [active] is true and keeps capture
 * alive through a short [exitGraceMs] window (scaled by system animator duration scale) after
 * [active] clears so fade/morph exit animations finish with genuine Liquid Glass before returning
 * to zero-overhead pass-through.
 */
@Composable
internal fun TguHoldOverlayBackdropDemand(
  active: Boolean,
  exitGraceMs: Long = 350L,
) {
  val demand = LocalTguOverlayBackdropDemand.current ?: return
  var hold by remember { mutableStateOf(false) }
  if (active) {
    hold = true
  }
  val effectiveGraceMs = remember(exitGraceMs) {
    if (exitGraceMs <= 0L) {
      0L
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val scale = runCatching { ValueAnimator.getDurationScale() }.getOrDefault(1f).coerceIn(0f, 3f)
      if (scale <= 0f) 0L else (exitGraceMs * scale).toLong()
    } else {
      exitGraceMs
    }
  }
  LaunchedEffect(active, effectiveGraceMs) {
    if (!active && hold) {
      if (effectiveGraceMs > 0L) {
        delay(effectiveGraceMs)
      }
      hold = false
    }
  }
  DisposableEffect(demand, hold) {
    if (hold) {
      demand.acquire()
      onDispose { demand.release() }
    } else {
      onDispose {}
    }
  }
}
