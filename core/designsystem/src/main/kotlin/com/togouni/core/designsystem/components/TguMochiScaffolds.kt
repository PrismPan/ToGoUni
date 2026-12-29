package com.togouni.core.designsystem.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.performance.LocalTguPerformanceTier
import com.togouni.core.designsystem.theme.resolveTguFloatingBarMaterials
import com.togouni.core.designsystem.theme.resolveTguMochiMaterials
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiPageMenuHost
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarBehavior
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiNavigationRail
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
 * Stable semantic `navId` tokens shared across root and secondary top-bar controls inside
 * [ui.feice.mochi.navigation.MochiNavHost] so Mochi's shared-bar morph smoothly pairs trailing
 * action capsules and icons across depth pushes and pops.
 */
object TguNavIds {
  const val TRAILING_GROUP = "tgu.bar.trailing.group"
  const val ACTION_PRIMARY = "tgu.bar.action.primary"
  const val ACTION_SECONDARY = "tgu.bar.action.secondary"
  const val ACTION_HEALTH = "tgu.bar.action.health"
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
  val safeSubTabIndex = if (subTabs.isNotEmpty()) selectedSubTabIndex.coerceIn(0, subTabs.lastIndex) else 0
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
 * Unified secondary workbench tab page transition host powered by Mochi's physics springs
 * ([TguMochiMotion.pageOffset] / [TguMochiMotion.page] / [TguMochiMotion.fadeIn] /
 * [TguMochiMotion.fadeOut]) and [rememberSaveableStateHolder].
 *
 * Replaces raw `HorizontalPager` across all five secondary services so jumping across arbitrary
 * Tags (`0 -> 2`, `0 -> 3`, `0 -> 4`, rapid taps) always transitions directly from the current
 * page to the target page with directional depth-slide spring physics—eliminating Compose
 * `HorizontalPager`'s `MaxPagesForAnimateScroll = 3` snap-jumps, skipped-page cold composition
 * drops, sub-pixel tails, and competing coroutine cancellations. Supports cooperative horizontal
 * swipe between adjacent tabs when [swipeEnabled] is true without hijacking child horizontal
 * scrollers (`LazyRow`, `MochiTabRow`, `Slider`). Under `LITE` or system reduce-motion,
 * short-circuits cleanly to a zero-overhead state-holder switch.
 */
@Composable
fun TguMochiSecondaryTabHost(
  selectedIndex: Int,
  pageCount: Int,
  onSelectPage: (Int) -> Unit,
  modifier: Modifier = Modifier,
  swipeEnabled: Boolean = true,
  content: @Composable (page: Int) -> Unit,
) {
  if (pageCount <= 0) return
  val safeIndex = selectedIndex.coerceIn(0, pageCount - 1)
  val motionPolicy = rememberTguMotionPolicy()
  val stateHolder = rememberSaveableStateHolder()
  val latestIndex by rememberUpdatedState(safeIndex)
  val latestOnSelect by rememberUpdatedState(onSelectPage)
  val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }

  val swipeModifier = if (swipeEnabled && pageCount > 1) {
    Modifier.pointerInput(pageCount, swipeThresholdPx) {
      val slop = viewConfiguration.touchSlop
      awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var totalDx = 0f
        var totalDy = 0f
        var lockedVertical = false
        var triggered = false
        while (true) {
          val event = awaitPointerEvent()
          val change = event.changes.firstOrNull { it.id == down.id } ?: break
          if (!change.pressed) break
          if (change.isConsumed) {
            lockedVertical = true
            break
          }
          val delta = change.positionChange()
          totalDx += delta.x
          totalDy += delta.y
          if (!lockedVertical && abs(totalDy) > slop && abs(totalDy) > abs(totalDx) * 1.15f) {
            lockedVertical = true
          }
          if (!lockedVertical && !triggered && abs(totalDx) >= swipeThresholdPx && abs(totalDx) > abs(totalDy) * 1.4f) {
            val current = latestIndex
            val next = if (totalDx < 0f) current + 1 else current - 1
            if (next in 0 until pageCount) {
              triggered = true
              change.consume()
              latestOnSelect(next)
            }
            break
          }
        }
      }
    }
  } else {
    Modifier
  }

  if (motionPolicy.enableTabPageTransition) {
    AnimatedContent(
      targetState = safeIndex,
      transitionSpec = {
        val dir = if (targetState >= initialState) 1 else -1
        ContentTransform(
          targetContentEnter = slideInHorizontally(animationSpec = TguMochiMotion.pageOffset) { width ->
            (width * 0.22f * dir).toInt()
          } + scaleIn(
            initialScale = 0.97f,
            animationSpec = TguMochiMotion.page,
          ) + fadeIn(animationSpec = TguMochiMotion.fadeIn),
          initialContentExit = slideOutHorizontally(animationSpec = TguMochiMotion.pageOffset) { width ->
            (-width * 0.16f * dir).toInt()
          } + scaleOut(
            targetScale = 0.97f,
            animationSpec = TguMochiMotion.settle,
          ) + fadeOut(animationSpec = TguMochiMotion.fadeOut),
          sizeTransform = SizeTransform(clip = false),
        )
      },
      label = "tgu_secondary_tab_host",
      modifier = modifier.then(swipeModifier),
    ) { page ->
      stateHolder.SaveableStateProvider(page) {
        content(page)
      }
    }
  } else {
    Box(modifier = modifier.then(swipeModifier)) {
      stateHolder.SaveableStateProvider(safeIndex) {
        content(safeIndex)
      }
    }
  }
}
