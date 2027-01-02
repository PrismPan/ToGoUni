package com.togouni.core.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiSegmentContent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiLazySheetScaffold
import ui.feice.mochi.basic.MochiPageMenuHost
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.navigation.MochiNavigator

/**
 * Allows sheet interior buttons ("取消", post-save close) to trigger Mochi's smooth slide-out
 * exit animation instead of snapping [visible] to false immediately.
 */
val LocalTguSheetDismiss = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Guards against `MochiSheet` cold-start 0-height layout collapse on the first open of a fresh
 * `MochiSheetState` (`state.height == 0f`) where the internal `Column` can measure at `0px` height
 * before `onSizeChanged` publishes the sheet height. Nudging `maxHeight` by 1px for a single
 * recovery frame forces a clean remeasure with full native detents and IME handling.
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

/**
 * Unified lifecycle, demand-driven Liquid Glass backdrop, and cold-start recovery host shared by
 * [TguMochiSheet] and [TguMochiLazySheet].
 */
@Composable
private fun TguMochiSheetHost(
  visible: Boolean,
  onDismiss: () -> Unit,
  modifier: Modifier,
  detents: List<MochiSheetDetent>,
  initialDetent: MochiSheetDetent,
  navigator: MochiNavigator?,
  onHidden: () -> Unit,
  reopenKey: Any?,
  scaffoldContent: @Composable (dismissSheet: () -> Unit) -> Unit,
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
      // and rely on MochiPageMenuHost's lazy on-demand menuBackdrop instead of eagerly attaching
      // a full-sheet offscreen mochiBackdropSource on every sheet frame.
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
      // Latch-only mount gate scoped inside MochiSheet: prevents MochiSheetScaffold /
      // MochiLazySheetScaffold from measuring headerPx = 0 during the cold-start 0px frame,
      // while NEVER unmounting during exit animations (zero white-flash close).
      var hasMeasuredSheetHeight by remember { mutableStateOf(false) }
      MochiPageMenuHost(
        modifier = Modifier
          .fillMaxSize()
          .onSizeChanged { size ->
            val isCollapsed = size.width > 0 && size.height == 0
            if (observedZeroHeight != isCollapsed) {
              observedZeroHeight = isCollapsed
            }
            if (!hasMeasuredSheetHeight && size.width > 0 && size.height > 0) {
              hasMeasuredSheetHeight = true
            }
          },
      ) {
        if (hasMeasuredSheetHeight) {
          CompositionLocalProvider(
            LocalTguSheetDismiss provides dismissSheet,
            LocalMochiBackdrop provides null,
            LocalTguOverlayBackdrop provides null,
            LocalTguOverlayBackdropDemand provides null,
          ) {
            scaffoldContent(dismissSheet)
          }
        }
      }
    }
  }
}

/**
 * Boolean-driven [MochiSheet] host synced cleanly to ViewModel state without double-dismiss races
 * or dead taps during exit animations.
 */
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
  TguMochiSheetHost(
    visible = visible,
    onDismiss = onDismiss,
    modifier = modifier,
    detents = detents,
    initialDetent = initialDetent,
    navigator = navigator,
    onHidden = onHidden,
    reopenKey = reopenKey,
  ) { dismissSheet ->
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val minClearancePx = with(density) { 8.dp.toPx() }
    val maxDeficitPx = with(density) { 120.dp.toPx() }
    var headerBottomInWindow by remember { mutableFloatStateOf(Float.NaN) }
    var bodyUncompensatedTopInWindow by remember { mutableFloatStateOf(Float.NaN) }
    var clearanceDeficitPx by remember { mutableFloatStateOf(0f) }

    fun recomputeClearanceDeficit() {
      if (scrollState.value != 0) return
      val headerBottom = headerBottomInWindow
      val bodyTop = bodyUncompensatedTopInWindow
      if (headerBottom.isNaN() || bodyTop.isNaN()) return
      val nextDeficit = (headerBottom + minClearancePx - bodyTop).coerceIn(0f, maxDeficitPx)
      if (kotlin.math.abs(nextDeficit - clearanceDeficitPx) > 1f) {
        clearanceDeficitPx = nextDeficit
      }
    }

    MochiSheetScaffold(
      header = {
        MochiSheetHeader(
          title = title,
          modifier = Modifier.onGloballyPositioned { coords ->
            if (coords.size.height > 0) {
              headerBottomInWindow = coords.boundsInWindow().bottom
              recomputeClearanceDeficit()
            }
          },
          navigationIcon = {
            MochiBarIconButton(onClick = dismissSheet) {
              TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭")
            }
          },
          actions = actions,
        )
      },
      scrollState = scrollState,
      contentPadding = contentPadding,
      verticalArrangement = verticalArrangement,
    ) {
      val clearanceTopDp = with(density) { clearanceDeficitPx.toDp() }
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .onGloballyPositioned { coords ->
            if (scrollState.value == 0) {
              bodyUncompensatedTopInWindow = coords.boundsInWindow().top
              recomputeClearanceDeficit()
            }
          }
          .padding(top = clearanceTopDp),
        verticalArrangement = verticalArrangement,
        content = content,
      )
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
  itemSpacing: Dp = 12.dp,
  actions: (@Composable () -> Unit)? = null,
  onHidden: () -> Unit = {},
  reopenKey: Any? = null,
  content: LazyListScope.() -> Unit,
) {
  TguMochiSheetHost(
    visible = visible,
    onDismiss = onDismiss,
    modifier = modifier,
    detents = detents,
    initialDetent = initialDetent,
    navigator = null,
    onHidden = onHidden,
    reopenKey = reopenKey,
  ) { dismissSheet ->
    val density = LocalDensity.current
    val widthHost = remember { TguListContainerWidthHost() }
    CompositionLocalProvider(
      LocalMochiListItemSpacing provides itemSpacing,
      LocalTguListContainerWidthHost provides widthHost,
    ) {
      MochiLazySheetScaffold(
        modifier = Modifier.onSizeChanged { size ->
          if (size.width > 0) {
            val innerWidthDp = (with(density) { size.width.toDp() } - 32.dp).coerceAtLeast(0.dp)
            if (innerWidthDp != widthHost.widthDp) {
              widthHost.widthDp = innerWidthDp
            }
          }
        },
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
        verticalArrangement = Arrangement.spacedBy(itemSpacing),
        content = content,
      )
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
