package com.togouni.core.designsystem.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiAnimatedText
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguVisualTextUnits
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.theme.resolveTguFloatingBarMaterials
import com.togouni.core.designsystem.theme.resolveTguMochiMaterials
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiLazySheetScaffold
import ui.feice.mochi.basic.MochiOpenMode
import ui.feice.mochi.basic.MochiPageMenuHost
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarBehavior
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiNavigationRail
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTabReselectHandler
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.mochiHideWhenCovered
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiWidthClass

/**
 * Allows sheet interior buttons ("取消", post-save close) to trigger Mochi's smooth slide-out
 * exit animation instead of snapping [visible] to false immediately.
 */
val LocalTguSheetDismiss = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Carries an acyclic [MochiBackdrop] recorded outside popup overlays (`InWindowOverlay`) while
 * keeping [LocalMochiBackdrop] `null` inside page/sheet content trees so inline `GlassRole.Control`
 * widgets (e.g. `MochiSearchBar`) can never self-sample their own ancestor `RenderNode`.
 *
 * Popup hosts (`TguMochiFilterDropdown`, `TguMochiIconDropdown`, `TguMochiListPickerRow`,
 * `TguMochiDialog`, `TguMochiConfirmDialog`, `TguMochiSheet`, `TguMochiLazySheet`) bridge this
 * backdrop locally into [LocalMochiBackdrop] right at the overlay boundary so every floating menu,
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
 * public Mochi 0.7.0 APIs, while staying completely untouched when [enabled] is false (Parcel /
 * WebView routes) for 100% Vulkan safety.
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

/**
 * Registrar exposed by [TguMochiTabScaffold] so each root tab can wire tap-active-tab-to-scroll-top
 * via [TguTabReselectHandler].
 */
class TguTabReselectRegistry internal constructor() {
  internal val handlers = mutableStateMapOf<Int, suspend () -> Unit>()
}

private val LocalTguTabReselectRegistry = compositionLocalOf<TguTabReselectRegistry?> { null }
private val LocalTguTabPageIndex = compositionLocalOf { -1 }
private val LocalUseNativeMochiTabScaffold = compositionLocalOf { false }

/**
 * Registers a suspend action (typically `listState.animateScrollToItem(0)`) triggered when the user
 * taps the currently selected root tab inside [TguMochiTabScaffold].
 */
@Composable
fun TguTabReselectHandler(onReselect: suspend () -> Unit) {
  if (LocalUseNativeMochiTabScaffold.current) {
    MochiTabReselectHandler(onReselect = onReselect)
    return
  }
  val registry = LocalTguTabReselectRegistry.current ?: return
  val pageIndex = LocalTguTabPageIndex.current
  if (pageIndex < 0) return
  val latestAction by rememberUpdatedState(onReselect)
  DisposableEffect(registry, pageIndex) {
    val wrapper: suspend () -> Unit = { latestAction() }
    registry.handlers[pageIndex] = wrapper
    onDispose {
      if (registry.handlers[pageIndex] === wrapper) {
        registry.handlers.remove(pageIndex)
      }
    }
  }
}

/**
 * Adaptive root tab scaffold powered by Mochi's official [MochiTabScaffold] (native
 * `MochiTabPageTransition` + `TabBarLink` + floating Liquid Glass [MochiTabBar] / [MochiNavigationRail])
 * in `HIGH` and `BALANCED` tiers, and a zero-overhead static [rememberSaveableStateHolder] host
 * in `LITE` / system reduce-motion mode.
 */
@Composable
fun TguMochiTabScaffold(
  items: ImmutableList<MochiTabItem>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
  behavior: MochiTabBarBehavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
  background: Color = MochiDefaults.groupedBackground(),
  topBar: (@Composable (index: Int) -> Unit)? = null,
  content: @Composable (index: Int) -> Unit,
) {
  if (items.isEmpty()) return
  val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
  val motionPolicy = rememberTguMotionPolicy()
  val performanceTier = LocalTguPerformanceTier.current
  val barMaterials = remember(performanceTier) { resolveTguFloatingBarMaterials(performanceTier) }
  val globalMaterials = remember(performanceTier) { resolveTguMochiMaterials(performanceTier) }

  if (motionPolicy.enableTabPageTransition) {
    val scaffoldState = rememberMochiTabScaffoldState(initialIndex = safeIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val needsTabOverlayGlass = globalMaterials.sheetGlass != null ||
      globalMaterials.alertGlass != null ||
      globalMaterials.menuGlass != null
    val topBarBackdrop = if (barMaterials.bar != null) {
      rememberMochiBackdrop(background)
    } else {
      null
    }

    LaunchedEffect(safeIndex) {
      if (scaffoldState.selectedIndex != safeIndex) {
        scaffoldState.select(safeIndex)
      }
    }

    MochiPageMenuHost(modifier = modifier.fillMaxSize()) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .background(background),
      ) {
        if (topBar != null) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .zIndex(1f),
          ) {
            if (topBarBackdrop != null) {
              Box(
                modifier = Modifier
                  .matchParentSize()
                  .background(background)
                  .mochiBackdropSource(topBarBackdrop),
              )
            }
            MochiMaterialsScope(barMaterials) {
              CompositionLocalProvider(LocalMochiBackdrop provides topBarBackdrop) {
                topBar(safeIndex)
              }
            }
          }
        }
        // Keep MochiTabScaffold (and its internal floating Liquid Glass MochiTabBar +
        // mochiBottomBackdropSource) OUTSIDE any full-screen mochiBackdropSource so opening
        // in-tab sheets never triggers nested offscreen glass capture or breaks MochiSheet's
        // SharedBackdropPyramid.isFullyFrozen() fast path.
        MochiMaterialsScope(barMaterials) {
          MochiTabScaffold(
            items = items,
            modifier = Modifier
              .weight(1f)
              .fillMaxWidth(),
            state = scaffoldState,
            onSelect = { idx ->
              val clamped = idx.coerceIn(0, items.lastIndex)
              if (clamped != safeIndex) {
                latestOnSelect(clamped)
              }
            },
            behavior = behavior,
            background = background,
            swipeBetweenTabs = true,
            collapseOnScroll = false,
          ) { pageIdx ->
            val tabOverlayBackdrop = if (needsTabOverlayGlass) {
              rememberMochiBackdrop(background)
            } else {
              null
            }
            val tabOverlayDemand = remember { TguOverlayBackdropDemand() }
            // Restore global materials (bar = null) inside tab bodies and capture only this tab's
            // clean content subtree on demand while an in-tab sheet/dialog/menu is mounted.
            MochiMaterialsScope(globalMaterials) {
              TguDemandBackdropBox(
                backdrop = tabOverlayBackdrop,
                demand = tabOverlayDemand,
                modifier = Modifier.fillMaxSize(),
              ) {
                CompositionLocalProvider(
                  LocalUseNativeMochiTabScaffold provides true,
                  LocalTguTabPageIndex provides pageIdx,
                  LocalMochiBackdrop provides null,
                  LocalTguOverlayBackdrop provides tabOverlayBackdrop,
                  LocalTguOverlayBackdropDemand provides if (tabOverlayBackdrop != null) tabOverlayDemand else null,
                ) {
                  content(pageIdx)
                }
              }
            }
          }
        }
      }
    }
    return
  }

  val holder = rememberSaveableStateHolder()
  val registry = remember { TguTabReselectRegistry() }
  val scope = rememberCoroutineScope()
  val density = LocalDensity.current
  val navBottomPx = WindowInsets.navigationBars.getBottom(density)
  val estimatedBarPx = navBottomPx + with(density) { (behavior.height + 24.dp).roundToPx() }
  var measuredBarPx by remember { mutableIntStateOf(estimatedBarPx) }
  val safeHorizontal = WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures)

  val triggerReselect: (Int) -> Unit = { idx ->
    registry.handlers[idx]?.let { action ->
      scope.launch { action() }
    }
  }

  MochiPageMenuHost(modifier = modifier.fillMaxSize()) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .background(background)
        .windowInsetsPadding(safeHorizontal.only(WindowInsetsSides.Horizontal)),
    ) {
    val useRail = MochiDefaults.widthClass(maxWidth) != MochiWidthClass.Compact
    val bottomInset = if (useRail) 0.dp else with(density) { measuredBarPx.toDp() }
    val barBackdrop = if (barMaterials.bar != null) rememberMochiBackdrop(background) else null
    val topBarBackdrop = if (barBackdrop != null) rememberMochiBackdrop(background) else null
    val railOverlayDemand = remember { TguOverlayBackdropDemand() }
    val effectiveBarMaterials = if (barBackdrop != null) barMaterials else globalMaterials

    CompositionLocalProvider(
      LocalMochiBottomBarInset provides bottomInset,
      LocalTguTabReselectRegistry provides registry,
      LocalUseNativeMochiTabScaffold provides false,
    ) {
      if (useRail) {
        Row(modifier = Modifier.fillMaxSize()) {
          MochiNavigationRail(
            items = items,
            selectedIndex = safeIndex,
            onSelect = { idx ->
              if (idx == safeIndex) triggerReselect(idx) else onSelect(idx)
            },
            modifier = Modifier.fillMaxHeight(),
          )
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
          ) {
            if (topBar != null) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .zIndex(1f),
              ) {
                if (topBarBackdrop != null) {
                  Box(
                    modifier = Modifier
                      .matchParentSize()
                      .background(background)
                      .mochiBackdropSource(topBarBackdrop),
                  )
                }
                MochiMaterialsScope(effectiveBarMaterials) {
                  CompositionLocalProvider(LocalMochiBackdrop provides topBarBackdrop) {
                    topBar(safeIndex)
                  }
                }
              }
            }
            TguDemandBackdropBox(
              backdrop = barBackdrop,
              demand = railOverlayDemand,
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            ) {
              CompositionLocalProvider(
                LocalMochiBackdrop provides null,
                LocalTguOverlayBackdrop provides barBackdrop,
                LocalTguOverlayBackdropDemand provides if (barBackdrop != null) railOverlayDemand else null,
                LocalTguTabPageIndex provides safeIndex,
              ) {
                holder.SaveableStateProvider(safeIndex) {
                  content(safeIndex)
                }
              }
            }
          }
        }
      } else {
        Column(modifier = Modifier.fillMaxSize()) {
          if (topBar != null) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .zIndex(1f),
            ) {
              if (topBarBackdrop != null) {
                Box(
                  modifier = Modifier
                    .matchParentSize()
                    .background(background)
                    .mochiBackdropSource(topBarBackdrop),
                )
              }
              MochiMaterialsScope(effectiveBarMaterials) {
                CompositionLocalProvider(LocalMochiBackdrop provides topBarBackdrop) {
                  topBar(safeIndex)
                }
              }
            }
          }
          Box(
            modifier = Modifier
              .weight(1f)
              .fillMaxWidth(),
          ) {
            Box(
              modifier = Modifier
                .fillMaxSize()
                .then(if (barBackdrop != null) Modifier.mochiBackdropSource(barBackdrop) else Modifier),
            ) {
              CompositionLocalProvider(
                LocalMochiBackdrop provides null,
                LocalTguOverlayBackdrop provides barBackdrop,
                LocalTguOverlayBackdropDemand provides null,
                LocalTguTabPageIndex provides safeIndex,
              ) {
                holder.SaveableStateProvider(safeIndex) {
                  content(safeIndex)
                }
              }
            }
            MochiMaterialsScope(effectiveBarMaterials) {
              CompositionLocalProvider(LocalMochiBackdrop provides barBackdrop) {
                MochiTabBar(
                  selectedIndex = safeIndex,
                  onSelect = onSelect,
                  onReselect = triggerReselect,
                  items = items,
                  behavior = behavior,
                  backdrop = barBackdrop,
                  modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { size ->
                      if (size.height > 0 && size.height != measuredBarPx) {
                        measuredBarPx = size.height
                      }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .mochiHideWhenCovered(),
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

/**
 * Flicker-free wrapper over [MochiListSection] that defaults `animateHeight = false` so dynamic
 * data/background sync updates inside scrolling lists never trigger offscreen clip-layer height jumps.
 */
@Composable
fun TguMochiListSection(
  modifier: Modifier = Modifier,
  header: String? = null,
  footer: String? = null,
  colors: MochiListColors = MochiListDefaults.colors(),
  animateHeight: Boolean = false,
  content: @Composable () -> Unit,
) {
  MochiListSection(
    modifier = modifier,
    header = header,
    footer = footer,
    colors = colors,
    animateHeight = animateHeight,
    content = content,
  )
}

/**
 * Flicker-free wrapper over [MochiListCard] defaulting `animateHeight = false`.
 */
@Composable
fun TguMochiListCard(
  modifier: Modifier = Modifier,
  colors: MochiListColors = MochiListDefaults.colors(),
  showDividers: Boolean = true,
  animateHeight: Boolean = false,
  content: @Composable () -> Unit,
) {
  MochiListCard(
    modifier = modifier,
    colors = colors,
    showDividers = showDividers,
    animateHeight = animateHeight,
    content = content,
  )
}

/**
 * Flicker-free wrapper over [MochiListRow] that renders [status], [value], and [trailing] inside
 * a single vertically centered `trailing` row instead of passing [value] into Mochi 0.7.0's
 * `ListBlurText`/`MochiBlurCrossfade` (which has a 1-frame vertical jump and 480ms blur crossfade)
 * or passing [status] into Mochi 0.7.0's `status` slot (which misaligns chips downward alongside
 * multi-line subtitles).
 */
/**
 * Computes an adaptive horizontal budget for [TguMochiListRow]'s trailing [value] slot from the
 * actual measured [rowWidthDp], [fontScale], and row chrome so trailing marquee values use
 * available horizontal space on wide cards while NEVER encroaching on or truncating left-side
 * labels (e.g. `"考试时间"`, `"考场地点"`) inside narrower `MochiSheet` rows or large font scales.
 */
fun resolveTguListRowValueMaxWidth(
  title: String,
  hasSubtitle: Boolean,
  hasStatus: Boolean,
  hasTrailing: Boolean,
  hasChevron: Boolean,
  rowWidthDp: Dp = Dp.Unspecified,
  fontScale: Float = 1f,
  hasLeading: Boolean = false,
  leadingSize: Dp = 0.dp,
): Dp {
  val titleUnits = tguVisualTextUnits(title)
  val clampedFontScale = fontScale.coerceIn(0.85f, 1.5f)
  val titleReserveDp = ((titleUnits * 9.2f + 12f) * clampedFontScale).dp.coerceIn(72.dp, 168.dp)
  var chromeReserveDp = 48.dp
  if (hasLeading) chromeReserveDp += leadingSize.coerceAtLeast(20.dp) + 14.dp
  if (hasChevron) chromeReserveDp += 22.dp
  if (hasStatus) chromeReserveDp += 72.dp
  if (hasTrailing) chromeReserveDp += 44.dp

  val upperCap = when {
    hasStatus || hasTrailing -> if (titleUnits <= 10) 156.dp else 136.dp
    !hasSubtitle && !hasChevron && titleUnits <= 10 -> 224.dp
    !hasSubtitle && titleUnits <= 10 -> 200.dp
    titleUnits <= 12 -> 176.dp
    else -> 156.dp
  }
  val effectiveRowWidthDp = if (rowWidthDp != Dp.Unspecified && rowWidthDp > 0.dp) {
    rowWidthDp
  } else {
    320.dp
  }
  return (effectiveRowWidthDp - chromeReserveDp - titleReserveDp).coerceIn(76.dp, upperCap)
}

@Composable
fun TguMochiListRow(
  title: String,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  subtitle: String? = null,
  value: String? = null,
  leading: (@Composable () -> Unit)? = null,
  trailing: (@Composable () -> Unit)? = null,
  chevron: Boolean = false,
  checked: Boolean = false,
  loading: Boolean = false,
  enabled: Boolean = true,
  destructive: Boolean = false,
  colors: MochiListColors = MochiListDefaults.colors(),
  titleTrailing: (@Composable () -> Unit)? = null,
  status: (@Composable () -> Unit)? = null,
  leadingStyle: MochiListLeadingStyle = MochiListLeadingStyle.Symbol,
  leadingSize: Dp = MochiListDefaults.LeadingSize,
) {
  val density = LocalDensity.current
  var rowWidthPx by remember { mutableIntStateOf(0) }
  val rowWidthDp = if (rowWidthPx > 0) with(density) { rowWidthPx.toDp() } else Dp.Unspecified
  val valueTextColor = if (enabled) colors.secondary else colors.secondary.copy(alpha = 0.45f)
  val valueMaxWidth = resolveTguListRowValueMaxWidth(
    title = title,
    hasSubtitle = subtitle != null,
    hasStatus = status != null,
    hasTrailing = trailing != null,
    hasChevron = chevron,
    rowWidthDp = rowWidthDp,
    fontScale = density.fontScale,
    hasLeading = leading != null,
    leadingSize = leadingSize,
  )
  val mergedTrailing: (@Composable () -> Unit)? = if (status != null || value != null || trailing != null) {
    {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (status != null) {
          status()
        }
        if (value != null) {
          TguMochiAnimatedText(
            text = value,
            style = MochiTheme.textStyles.subhead.copy(fontFeatureSettings = "tnum"),
            color = valueTextColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            contentAlignment = Alignment.CenterEnd,
            enableNumericWheel = true,
            globalTierOnly = true,
            marqueeOnOverflow = true,
            label = "tgu_list_row_value",
            modifier = Modifier.widthIn(max = valueMaxWidth),
          )
        }
        if (trailing != null) {
          trailing()
        }
      }
    }
  } else {
    null
  }

  MochiListRow(
    title = title,
    modifier = modifier.onSizeChanged { size ->
      if (size.width != rowWidthPx) {
        rowWidthPx = size.width
      }
    },
    onClick = onClick,
    subtitle = subtitle,
    value = null,
    leading = leading,
    trailing = mergedTrailing,
    chevron = chevron,
    checked = checked,
    loading = loading,
    enabled = enabled,
    destructive = destructive,
    colors = colors,
    titleTrailing = titleTrailing,
    status = null,
    leadingStyle = leadingStyle,
    leadingSize = leadingSize,
  )
}

/**
 * Flicker-free picker list row replacing Mochi 0.7.0's `MochiListPickerRow` (which internally
 * triggers `MochiBlurText` blur/jump on option selection).
 */
@Composable
fun TguMochiListPickerRow(
  title: String,
  options: ImmutableList<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  colors: MochiListColors = MochiListDefaults.colors(),
) {
  if (options.isEmpty()) return
  val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
  val density = LocalDensity.current
  var rowWidthPx by remember { mutableIntStateOf(0) }
  val rowWidthDp = if (rowWidthPx > 0) with(density) { rowWidthPx.toDp() } else Dp.Unspecified
  var expanded by remember { mutableStateOf(false) }
  TguHoldOverlayBackdropDemand(active = expanded)
  val menuItems = remember(options) {
    options.map { option -> MochiItem(label = option) }.toImmutableList()
  }

  TguMochiListRow(
    title = title,
    modifier = modifier.onSizeChanged { size ->
      if (size.width != rowWidthPx) {
        rowWidthPx = size.width
      }
    },
    enabled = enabled,
    colors = colors,
    onClick = if (enabled) {
      { expanded = true }
    } else {
      null
    },
    trailing = {
      CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
        MochiDropdown(
          expanded = expanded,
          onExpandedChange = { expanded = it },
          items = menuItems,
          selectedIndex = safeIndex,
          enabled = enabled,
          behavior = MochiDropdownDefaults.behavior(
            openMode = MochiOpenMode.Cover,
            align = MochiAlign.End,
          ),
          onItemClick = { idx ->
            expanded = false
            if (idx in options.indices && idx != safeIndex) {
              onSelect(idx)
            }
          },
        ) {
          val pickerValueMaxWidth = resolveTguListRowValueMaxWidth(
            title = title,
            hasSubtitle = false,
            hasStatus = false,
            hasTrailing = false,
            hasChevron = true,
            rowWidthDp = rowWidthDp,
            fontScale = density.fontScale,
          )
          TguMochiAnimatedText(
            text = options[safeIndex],
            style = MochiTheme.textStyles.subhead.copy(fontFeatureSettings = "tnum"),
            color = colors.secondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            contentAlignment = Alignment.CenterEnd,
            enableNumericWheel = true,
            globalTierOnly = true,
            marqueeOnOverflow = true,
            label = "tgu_picker_row_value",
            modifier = Modifier.widthIn(max = pickerValueMaxWidth),
          )
        }
      }
    },
  )
}

/**
 * Unified pure-Mochi secondary full-screen workbench scaffold.
 * Renders a top [MochiTitleBar] with [MochiBackButton], optional trailing actions, and an optional
 * centered floating [MochiTabBar] using `iconOnlyBehavior(selectedLabelOnly = true)` with scoped
 * real Liquid Glass when [enableBackdropSampling] is true (pass `false` for routes embedding an
 * inline WebView/TextureView to remain Vulkan-safe).
 */
@Composable
fun TguMochiSecondaryScaffold(
  title: String,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  subTabs: ImmutableList<MochiTabItem> = persistentListOf(),
  selectedSubTabIndex: Int = 0,
  onSelectSubTab: (Int) -> Unit = {},
  onReselectSubTab: ((Int) -> Unit)? = null,
  showSubTabBar: Boolean = subTabs.isNotEmpty(),
  enableBackdropSampling: Boolean = true,
  trailingActions: (@Composable RowScope.() -> Unit)? = null,
  content: @Composable (bottomClearance: Dp) -> Unit,
) {
  val performanceTier = LocalTguPerformanceTier.current
  val motionPolicy = rememberTguMotionPolicy()
  val currentMaterials = MochiTheme.materials
  val barMaterials = remember(performanceTier) { resolveTguFloatingBarMaterials(performanceTier) }
  val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val hasSubBar = showSubTabBar && subTabs.isNotEmpty()
  val bottomClearance = if (hasSubBar) navBottom + 96.dp else navBottom + 24.dp
  val groupedBg = MochiDefaults.groupedBackground()
  // Always instantiate barBackdrop when the performance tier enables Liquid Glass so MochiTitleBar
  // and MochiTabBar maintain identical glass chrome across every secondary workbench.
  // Keep a single stable composition tree across enableBackdropSampling toggles (e.g. Parcel
  // Tab 0 <-> Tab 1 WebView <-> Tab 2) so MochiTitleBar, MochiTabBar indicator animations, and
  // screen-local remember state are never disposed/reset. When enableBackdropSampling is false,
  // scoping MochiPageMenuHost under MochiMaterials() forces glassOn(GlassRole.Menu) = false so
  // MochiPageMenuHost allocates menuBackdrop = null and never attaches mochiBackdropSource around
  // WebViews, even if a top-bar overflow menu opens.
  val barBackdrop = if (barMaterials.bar != null) {
    rememberMochiBackdrop(groupedBg)
  } else {
    null
  }
  val effectiveBarMaterials = if (barBackdrop != null) {
    barMaterials
  } else {
    resolveTguMochiMaterials(performanceTier)
  }
  val hostMaterials = if (enableBackdropSampling) currentMaterials else MochiMaterials()

  MochiMaterialsScope(hostMaterials) {
    MochiPageMenuHost(modifier = modifier.fillMaxSize()) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .background(groupedBg),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f),
        ) {
          MochiMaterialsScope(effectiveBarMaterials) {
            CompositionLocalProvider(LocalMochiBackdrop provides barBackdrop) {
              MochiTitleBar(
                title = title,
                subtitle = subtitle,
                backdrop = barBackdrop,
                navigationIcon = {
                  MochiBackButton(onClick = onNavigateBack)
                },
                actions = trailingActions,
              )
            }
          }
        }
        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        ) {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .then(
                if (enableBackdropSampling && barBackdrop != null) {
                  Modifier.mochiBackdropSource(barBackdrop)
                } else {
                  Modifier
                },
              ),
          ) {
            // Never expose barBackdrop via LocalMochiBackdrop inside its own mochiBackdropSource
            // subtree: inline glass controls (e.g. MochiSearchBar) would draw barBackdrop.layer
            // into itself and overflow HWUI RenderNode::prepareTreeImpl. Expose it via
            // LocalTguOverlayBackdrop (null on WebView tabs) so InWindowOverlay popups (dropdowns,
            // dialogs, sheets) render genuine AGSL Liquid Glass with zero self-sampling cycles.
            CompositionLocalProvider(
              LocalMochiBackdrop provides null,
              LocalTguOverlayBackdrop provides if (enableBackdropSampling) barBackdrop else null,
              LocalTguOverlayBackdropDemand provides null,
            ) {
              content(bottomClearance)
            }
          }
          if (subTabs.isNotEmpty()) {
            val safeSubTabIndex = selectedSubTabIndex.coerceIn(0, subTabs.lastIndex)
            if (motionPolicy.enablePageMotion) {
              androidx.compose.animation.AnimatedVisibility(
                visible = showSubTabBar,
                enter = slideInVertically(animationSpec = TguMochiMotion.pageOffset) { (it * 0.85f).toInt() } +
                  scaleIn(initialScale = 0.94f, animationSpec = TguMochiMotion.present) +
                  fadeIn(animationSpec = TguMochiMotion.fadeIn),
                exit = slideOutVertically(animationSpec = TguMochiMotion.settleOffset) { (it * 0.85f).toInt() } +
                  scaleOut(targetScale = 0.94f, animationSpec = TguMochiMotion.settle) +
                  fadeOut(animationSpec = TguMochiMotion.fadeOut),
                label = "secondary_sub_tab_bar_visibility",
                modifier = Modifier.align(Alignment.BottomCenter),
              ) {
                MochiMaterialsScope(effectiveBarMaterials) {
                  CompositionLocalProvider(LocalMochiBackdrop provides barBackdrop) {
                    MochiTabBar(
                      selectedIndex = safeSubTabIndex,
                      onSelect = onSelectSubTab,
                      onReselect = onReselectSubTab,
                      items = subTabs,
                      behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
                      backdrop = barBackdrop,
                      modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .mochiHideWhenCovered(),
                    )
                  }
                }
              }
            } else if (showSubTabBar) {
              MochiMaterialsScope(effectiveBarMaterials) {
                CompositionLocalProvider(LocalMochiBackdrop provides barBackdrop) {
                  MochiTabBar(
                    selectedIndex = safeSubTabIndex,
                    onSelect = onSelectSubTab,
                    onReselect = onReselectSubTab,
                    items = subTabs,
                    behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
                    backdrop = barBackdrop,
                    modifier = Modifier
                      .align(Alignment.BottomCenter)
                      .padding(horizontal = 16.dp, vertical = 10.dp)
                      .mochiHideWhenCovered(),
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
 * Boolean-driven [MochiSheet] host synced cleanly to ViewModel state without double-dismiss races
 * or dead taps during exit animations.
 *
 * Notifies [onDismiss] on the exact frame user-initiated dismissal begins (`sheetState.isVisible`
 * transitions `true -> false`) while keeping Mochi's smooth slide-out animation running, so taps
 * passing through Mochi's overlay mid-close can immediately re-open or switch sheet content
 * (canceling the exit spring seamlessly).
 */
/**
 * Guards against Mochi 0.7.0's `MochiSheet` cold-start 0-height layout bug: on the very first open
 * of a fresh `MochiSheetState` (`state.height == 0f`), Mochi's internal `Column` `LayoutElement`
 * measures sheet content with `Constraints.fixed(width, 0)` before `onSizeChanged` sets
 * `state.height > 0f`, leaving the header and body collapsed to `0px` height while the Liquid Glass
 * shell + grabber still slide into view. Nudging `maxHeight` by 1px for a single recovery frame
 * after `state.height > 0f` forces Mochi's own `LayoutElement` to re-run with full native detents
 * and IME handling.
 */
private fun Modifier.tguSheetColdStartRemeasureNudge(phase: Int): Modifier =
  if (phase == 1) {
    this.layout { measurable, constraints ->
      val targetHeight = (constraints.maxHeight - 1).coerceAtLeast(0)
      val nudgedConstraints = if (constraints.hasFixedHeight && constraints.maxHeight > 1) {
        Constraints.fixed(constraints.maxWidth, targetHeight)
      } else {
        constraints.copy(
          minHeight = constraints.minHeight.coerceAtMost(targetHeight),
          maxHeight = targetHeight,
        )
      }
      val placeable = measurable.measure(nudgedConstraints)
      layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(0, 0)
      }
    }
  } else {
    this
  }

@Composable
fun TguMochiSheet(
  visible: Boolean,
  title: String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  detents: List<MochiSheetDetent> = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  initialDetent: MochiSheetDetent = detents.firstOrNull() ?: MochiSheetDetent.Large,
  navigator: MochiNavigator? = null,
  actions: (@Composable () -> Unit)? = null,
  contentPadding: PaddingValues? = null,
  verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
  onHidden: () -> Unit = {},
  reopenKey: Any? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val sheetState: MochiSheetState = rememberMochiSheetState(detents = detents, initial = initialDetent)
  val latestVisible by rememberUpdatedState(visible)
  val latestOnDismiss by rememberUpdatedState(onDismiss)
  val latestOnHidden by rememberUpdatedState(onHidden)

  LaunchedEffect(visible, reopenKey) {
    if (visible && !sheetState.isVisible) {
      sheetState.show()
    } else if (!visible && sheetState.isVisible) {
      sheetState.hide()
    }
  }

  var hadBeenVisible by remember { mutableStateOf(false) }
  LaunchedEffect(sheetState.isVisible) {
    if (sheetState.isVisible) {
      hadBeenVisible = true
    } else if (hadBeenVisible) {
      hadBeenVisible = false
      if (latestVisible && !sheetState.isVisible) {
        latestOnDismiss()
      }
    }
  }

  val dismissSheet: () -> Unit = {
    sheetState.hide()
    if (latestVisible) {
      latestOnDismiss()
    }
  }

  val overlayBackdrop = LocalTguOverlayBackdrop.current
  val overlayDemand = LocalTguOverlayBackdropDemand.current
  var coldStartRemeasurePhase by remember { mutableIntStateOf(0) }
  var observedZeroHeight by remember { mutableStateOf(false) }
  DisposableEffect(overlayDemand, visible) {
    if (visible && overlayDemand != null) {
      overlayDemand.acquire()
      onDispose { overlayDemand.release() }
    } else {
      onDispose {}
    }
  }

  CompositionLocalProvider(LocalMochiBackdrop provides overlayBackdrop) {
    MochiSheet(
      state = sheetState,
      modifier = modifier.tguSheetColdStartRemeasureNudge(coldStartRemeasurePhase),
      navigator = navigator,
      onDismiss = {
        if (latestVisible && !sheetState.isVisible) {
          latestOnDismiss()
        }
        if (!sheetState.isVisible) {
          latestOnHidden()
        }
      },
    ) {
      // Hold parent demand through the entire MochiSheet lifetime (including ~350ms exit spring)
      // and rely on MochiPageMenuHost's lazy on-demand menuBackdrop (fallbackReaders > 0) instead
      // of eagerly attaching a full-sheet offscreen mochiBackdropSource on every sheet frame.
      DisposableEffect(overlayDemand) {
        if (overlayDemand != null) {
          overlayDemand.acquire()
          onDispose { overlayDemand.release() }
        } else {
          onDispose {}
        }
      }
      LaunchedEffect(observedZeroHeight) {
        if (observedZeroHeight) {
          try {
            repeat(4) { attempt ->
              withFrameNanos { }
              if (!observedZeroHeight) return@LaunchedEffect
              coldStartRemeasurePhase = if (attempt % 2 == 0) 1 else 2
            }
          } finally {
            coldStartRemeasurePhase = 0
          }
        } else if (coldStartRemeasurePhase != 0) {
          coldStartRemeasurePhase = 0
        }
      }
      MochiPageMenuHost(
        modifier = Modifier
          .fillMaxSize()
          .onSizeChanged { size ->
            val isCollapsed = size.width > 0 && size.height == 0
            if (observedZeroHeight != isCollapsed) {
              observedZeroHeight = isCollapsed
            }
          },
      ) {
        CompositionLocalProvider(
          LocalTguSheetDismiss provides dismissSheet,
          LocalMochiBackdrop provides null,
          LocalTguOverlayBackdrop provides null,
          LocalTguOverlayBackdropDemand provides null,
        ) {
          MochiSheetScaffold(
            header = {
              MochiSheetHeader(
                title = title,
                navigationIcon = {
                  MochiBarIconButton(onClick = dismissSheet) {
                    TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭")
                  }
                },
                actions = actions,
              )
            },
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
          )
        }
      }
    }
  }
}

/**
 * Payload-retaining [TguMochiSheet] that keeps the last non-null [value] alive while the sheet
 * plays its slide-out exit animation, eliminating blank-body flashes on close while allowing
 * instant mid-close re-open/switch when another item is tapped.
 */
@Composable
fun <T : Any> TguMochiPayloadSheet(
  value: T?,
  title: (T) -> String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  detents: List<MochiSheetDetent> = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  initialDetent: MochiSheetDetent = detents.firstOrNull() ?: MochiSheetDetent.Large,
  navigator: MochiNavigator? = null,
  actions: (@Composable (T) -> Unit)? = null,
  contentPadding: PaddingValues? = null,
  verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
  requestKey: Any? = null,
  content: @Composable ColumnScope.(T) -> Unit,
) {
  var retained by remember { mutableStateOf<T?>(null) }
  if (value != null) {
    retained = value
  }
  val active = retained
  TguMochiSheet(
    visible = value != null,
    title = active?.let(title).orEmpty(),
    onDismiss = onDismiss,
    modifier = modifier,
    detents = detents,
    initialDetent = initialDetent,
    navigator = navigator,
    actions = if (actions != null && active != null) {
      { actions(active) }
    } else {
      null
    },
    contentPadding = contentPadding,
    verticalArrangement = verticalArrangement,
    reopenKey = requestKey ?: value,
    onHidden = {
      if (value == null) retained = null
    },
  ) {
    active?.let { current ->
      TguMochiSegmentContent(
        targetState = current,
        direction = 0,
        allowScale = false,
        contentKey = { title(it) },
        label = "tgu_payload_sheet_body",
      ) { payload ->
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = verticalArrangement,
        ) {
          content(payload)
        }
      }
    }
  }
}

/**
 * Boolean-driven lazy [MochiSheet] host for long lists using [MochiLazySheetScaffold].
 */
@Composable
fun TguMochiLazySheet(
  visible: Boolean,
  title: String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  detents: List<MochiSheetDetent> = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
  initialDetent: MochiSheetDetent = detents.firstOrNull() ?: MochiSheetDetent.Large,
  listState: LazyListState = rememberLazyListState(),
  actions: (@Composable () -> Unit)? = null,
  onHidden: () -> Unit = {},
  reopenKey: Any? = null,
  content: LazyListScope.() -> Unit,
) {
  val sheetState = rememberMochiSheetState(detents = detents, initial = initialDetent)
  val latestVisible by rememberUpdatedState(visible)
  val latestOnDismiss by rememberUpdatedState(onDismiss)
  val latestOnHidden by rememberUpdatedState(onHidden)

  LaunchedEffect(visible, reopenKey) {
    if (visible && !sheetState.isVisible) {
      sheetState.show()
    } else if (!visible && sheetState.isVisible) {
      sheetState.hide()
    }
  }

  var hadBeenVisible by remember { mutableStateOf(false) }
  LaunchedEffect(sheetState.isVisible) {
    if (sheetState.isVisible) {
      hadBeenVisible = true
    } else if (hadBeenVisible) {
      hadBeenVisible = false
      if (latestVisible && !sheetState.isVisible) {
        latestOnDismiss()
      }
    }
  }

  val dismissSheet: () -> Unit = {
    sheetState.hide()
    if (latestVisible) {
      latestOnDismiss()
    }
  }

  val overlayBackdrop = LocalTguOverlayBackdrop.current
  val overlayDemand = LocalTguOverlayBackdropDemand.current
  var coldStartRemeasurePhase by remember { mutableIntStateOf(0) }
  var observedZeroHeight by remember { mutableStateOf(false) }
  DisposableEffect(overlayDemand, visible) {
    if (visible && overlayDemand != null) {
      overlayDemand.acquire()
      onDispose { overlayDemand.release() }
    } else {
      onDispose {}
    }
  }

  CompositionLocalProvider(LocalMochiBackdrop provides overlayBackdrop) {
    MochiSheet(
      state = sheetState,
      modifier = modifier.tguSheetColdStartRemeasureNudge(coldStartRemeasurePhase),
      onDismiss = {
        if (latestVisible && !sheetState.isVisible) {
          latestOnDismiss()
        }
        if (!sheetState.isVisible) {
          latestOnHidden()
        }
      },
    ) {
      DisposableEffect(overlayDemand) {
        if (overlayDemand != null) {
          overlayDemand.acquire()
          onDispose { overlayDemand.release() }
        } else {
          onDispose {}
        }
      }
      LaunchedEffect(observedZeroHeight) {
        if (observedZeroHeight) {
          try {
            repeat(4) { attempt ->
              withFrameNanos { }
              if (!observedZeroHeight) return@LaunchedEffect
              coldStartRemeasurePhase = if (attempt % 2 == 0) 1 else 2
            }
          } finally {
            coldStartRemeasurePhase = 0
          }
        } else if (coldStartRemeasurePhase != 0) {
          coldStartRemeasurePhase = 0
        }
      }
      MochiPageMenuHost(
        modifier = Modifier
          .fillMaxSize()
          .onSizeChanged { size ->
            val isCollapsed = size.width > 0 && size.height == 0
            if (observedZeroHeight != isCollapsed) {
              observedZeroHeight = isCollapsed
            }
          },
      ) {
        CompositionLocalProvider(
          LocalTguSheetDismiss provides dismissSheet,
          LocalMochiBackdrop provides null,
          LocalTguOverlayBackdrop provides null,
          LocalTguOverlayBackdropDemand provides null,
        ) {
          MochiLazySheetScaffold(
            header = {
              MochiSheetHeader(
                title = title,
                navigationIcon = {
                  MochiBarIconButton(onClick = dismissSheet) {
                    TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭")
                  }
                },
                actions = actions,
              )
            },
            listState = listState,
            content = content,
          )
        }
      }
    }
  }
}

/**
 * Standard alert/notice dialog built on [MochiDialog].
 */
@Composable
fun TguMochiDialog(
  visible: Boolean,
  title: String,
  onDismissRequest: () -> Unit,
  actions: ImmutableList<MochiDialogAction>,
  modifier: Modifier = Modifier,
  message: String? = null,
  dismissOnOutsideTap: Boolean = false,
) {
  TguHoldOverlayBackdropDemand(active = visible)
  CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
    MochiDialog(
      visible = visible,
      onDismissRequest = onDismissRequest,
      title = title,
      actions = actions,
      modifier = modifier,
      message = message,
      dismissOnOutsideTap = dismissOnOutsideTap,
    )
  }
}

/**
 * Destructive or explicit confirmation dialog built on [MochiConfirmationDialog].
 */
@Composable
fun TguMochiConfirmDialog(
  visible: Boolean,
  title: String,
  confirmLabel: String,
  onConfirm: () -> Unit,
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  message: String? = null,
  cancelLabel: String = "取消",
  destructive: Boolean = false,
) {
  val role = if (destructive) MochiDialogActionRole.Destructive else MochiDialogActionRole.Primary
  TguHoldOverlayBackdropDemand(active = visible)
  CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
    MochiConfirmationDialog(
      visible = visible,
      onDismissRequest = onDismissRequest,
      title = title,
      message = message,
      modifier = modifier,
      actions = persistentListOf(
        MochiDialogAction(label = cancelLabel, role = MochiDialogActionRole.Cancel, onClick = onDismissRequest),
        MochiDialogAction(label = confirmLabel, role = role, onClick = onConfirm),
      ),
    )
  }
}

/**
 * Unified centered empty state rendered statically without Mochi 0.7.0's `MochiBlurVisibility`
 * mount-frame jump.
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
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp, vertical = 32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (!iconName.isNullOrBlank()) {
      TguIcon(
        name = iconName,
        contentDescription = null,
        size = 36.dp,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
      )
    }
    Text(
      text = title,
      style = MochiTheme.textStyles.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
      ),
      color = MochiTheme.colorScheme.onSurface,
    )
    if (!message.isNullOrBlank()) {
      Text(
        text = message,
        style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
        color = MochiTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (!actionLabel.isNullOrBlank() && onAction != null) {
      MochiButton(
        onClick = onAction,
        style = MochiButtonStyle.Tonal,
        modifier = Modifier.padding(top = 6.dp),
      ) {
        Text(actionLabel)
      }
    }
  }
}
