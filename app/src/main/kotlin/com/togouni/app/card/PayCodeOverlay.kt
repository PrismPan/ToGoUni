package com.togouni.app.card

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.system.BarcodeBitmaps
import com.togouni.connector.wxykt.PayCodeReceipt
import com.togouni.connector.wxykt.PayCodeSocketClient
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.TguMochiMotion
import com.togouni.core.designsystem.motion.rememberTguMotionPolicy
import com.togouni.core.designsystem.motion.tguMochiBounce
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusCodeMode
import com.togouni.core.model.PayCodeBatch
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiWavyProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * In-window full-screen PayCode overlay sitting strictly above MochiNavHost.
 * Applies max screen brightness while foreground-active, opt-in FLAG_SECURE when enabled
 * in Settings, off-main-thread ZXing rendering, and single-socket POS settlement push.
 */
@Composable
fun PayCodeOverlay(
  visible: Boolean,
  mode: CampusCodeMode,
  batch: PayCodeBatch?,
  isLoading: Boolean,
  errorMessage: String?,
  antiScreenshotEnabled: Boolean,
  socketClientProvider: () -> PayCodeSocketClient,
  onSelectMode: (CampusCodeMode) -> Unit,
  onForceRefreshBatch: () -> Unit,
  onOpenCardLogin: () -> Unit,
  onPaymentSuccess: () -> Unit = {},
  onDismiss: () -> Unit,
) {
  BackHandler(enabled = visible, onBack = onDismiss)
  val policy = rememberTguMotionPolicy()

  AnimatedVisibility(
    visible = visible,
    enter = if (policy.enablePageMotion) {
      fadeIn(TguMochiMotion.fadeIn) + scaleIn(TguMochiMotion.present, initialScale = 0.94f)
    } else {
      fadeIn(snap())
    },
    exit = if (policy.enablePageMotion) {
      fadeOut(TguMochiMotion.fadeOut) + scaleOut(TguMochiMotion.quickSettle, targetScale = 0.96f)
    } else {
      fadeOut(snap())
    },
  ) {
    val socketClient = remember(socketClientProvider) { socketClientProvider() }
    PayCodeOverlayContent(
      mode = mode,
      batch = batch,
      isLoading = isLoading,
      errorMessage = errorMessage,
      antiScreenshotEnabled = antiScreenshotEnabled,
      socketClient = socketClient,
      onSelectMode = onSelectMode,
      onForceRefreshBatch = onForceRefreshBatch,
      onOpenCardLogin = onOpenCardLogin,
      onPaymentSuccess = onPaymentSuccess,
      onDismiss = onDismiss,
    )
  }
}

@Composable
private fun PayCodeOverlayContent(
  mode: CampusCodeMode,
  batch: PayCodeBatch?,
  isLoading: Boolean,
  errorMessage: String?,
  antiScreenshotEnabled: Boolean,
  socketClient: PayCodeSocketClient,
  onSelectMode: (CampusCodeMode) -> Unit,
  onForceRefreshBatch: () -> Unit,
  onOpenCardLogin: () -> Unit,
  onPaymentSuccess: () -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val latestOnPaymentSuccess by rememberUpdatedState(onPaymentSuccess)
  val latestOnForceRefreshBatch by rememberUpdatedState(onForceRefreshBatch)
  val modeOrder = remember { listOf(CampusCodeMode.PAY_CODE, CampusCodeMode.AUTH_CODE) }
  val modeLabels = remember { persistentListOf("付款码", "身份码") }
  val modePagerState = rememberPagerState(
    initialPage = modeOrder.indexOf(mode).coerceAtLeast(0),
    pageCount = { modeOrder.size },
  )
  var modeScrollJob by remember { mutableStateOf<Job?>(null) }
  var lastSyncedMode by remember { mutableStateOf(mode) }
  val visualMode by remember {
    derivedStateOf { modeOrder[modePagerState.targetPage.coerceIn(0, modeOrder.lastIndex)] }
  }

  fun navigateToMode(targetMode: CampusCodeMode) {
    val targetPage = modeOrder.indexOf(targetMode).coerceAtLeast(0)
    lastSyncedMode = targetMode
    if (mode != targetMode) onSelectMode(targetMode)
    modeScrollJob?.cancel()
    modeScrollJob = scope.launch {
      modePagerState.animateScrollToPage(targetPage, animationSpec = TguMochiMotion.page)
    }
  }

  LaunchedEffect(modePagerState) {
    snapshotFlow { modePagerState.isScrollInProgress to modePagerState.currentPage }
      .distinctUntilChanged()
      .collect { (scrolling, page) ->
        if (!scrolling) {
          val settled = modeOrder.getOrNull(page) ?: return@collect
          if (settled != lastSyncedMode) {
            lastSyncedMode = settled
            if (mode != settled) onSelectMode(settled)
          }
        }
      }
  }

  LaunchedEffect(mode) {
    if (mode != lastSyncedMode) {
      navigateToMode(mode)
    }
  }

  var isForegroundActive by remember {
    mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
  }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> isForegroundActive = true
        Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isForegroundActive = false
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  var consumedCount by remember(mode, batch?.fetchedAtEpochMs) { mutableIntStateOf(0) }
  var slotAnchorEpochMs by remember(mode, batch?.fetchedAtEpochMs) {
    mutableLongStateOf(batch?.fetchedAtEpochMs ?: System.currentTimeMillis())
  }
  // Only advances when the active slot index changes or on resume/manual rotate (NEVER at 1Hz).
  var slotEvalEpochMs by remember(mode, batch?.fetchedAtEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }
  var latestReceipt by remember(mode, batch?.fetchedAtEpochMs) { mutableStateOf<PayCodeReceipt?>(null) }
  var socketConnected by remember { mutableStateOf(false) }
  var autoRefreshedBatchKey by remember(mode) { mutableStateOf<Long?>(null) }

  fun advanceToNextCode(clearReceipt: Boolean) {
    val now = System.currentTimeMillis()
    val autoSteps = batch?.autoRotationSteps(now, slotAnchorEpochMs) ?: 0
    consumedCount += autoSteps + 1
    slotAnchorEpochMs = now
    slotEvalEpochMs = now
    if (clearReceipt) latestReceipt = null
  }

  LaunchedEffect(isForegroundActive) {
    if (isForegroundActive) {
      slotEvalEpochMs = System.currentTimeMillis()
    }
  }

  DisposableEffect(socketClient) {
    onDispose {
      socketConnected = false
      socketClient.close()
    }
  }

  // Apply FLAG_SECURE while overlay stays mounted (protects recents snapshot even when paused).
  DisposableEffect(antiScreenshotEnabled) {
    val window = context.findActivity()?.window
    val hadSecureFlag = ((window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
    if (window != null && antiScreenshotEnabled) {
      window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    onDispose {
      if (window != null && antiScreenshotEnabled && !hadSecureFlag) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      }
    }
  }

  // Apply max screen brightness ONLY while app is in foreground (restored on pause/lock/dispose).
  DisposableEffect(isForegroundActive) {
    val window = context.findActivity()?.window
    val prevBrightness = window?.attributes?.screenBrightness
      ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    if (window != null && isForegroundActive) {
      val attrs = WindowManager.LayoutParams().apply {
        copyFrom(window.attributes)
        screenBrightness = 1.0f
      }
      window.attributes = attrs
    }
    onDispose {
      if (window != null && isForegroundActive) {
        val restored = WindowManager.LayoutParams().apply {
          copyFrom(window.attributes)
          screenBrightness = prevBrightness
        }
        window.attributes = restored
      }
    }
  }

  val activeBarcode = batch?.activeCodeAt(
    nowEpochMs = slotEvalEpochMs,
    consumedCount = consumedCount,
    rotationAnchorEpochMs = slotAnchorEpochMs,
  )

  LaunchedEffect(isForegroundActive, mode, batch?.fetchedAtEpochMs, activeBarcode, isLoading, errorMessage) {
    val fetchedAt = batch?.fetchedAtEpochMs ?: return@LaunchedEffect
    if (isForegroundActive && activeBarcode == null && !isLoading && errorMessage.isNullOrBlank() && autoRefreshedBatchKey != fetchedAt) {
      autoRefreshedBatchKey = fetchedAt
      latestOnForceRefreshBatch()
    }
  }

  // Render QR + Code128 off main thread while retaining previous bitmap for smooth rotation.
  var renderedBitmaps by remember(mode) { mutableStateOf<Pair<ImageBitmap, ImageBitmap>?>(null) }
  LaunchedEffect(mode, activeBarcode) {
    val code = activeBarcode
    if (code == null) {
      renderedBitmaps = null
      return@LaunchedEffect
    }
    val next = withContext(Dispatchers.Default) {
      runCatching {
        BarcodeBitmaps.renderCode128(code).asImageBitmap() to
          BarcodeBitmaps.renderQrCode(code).asImageBitmap()
      }.getOrNull()
    }
    if (next != null) {
      renderedBitmaps = next
    }
  }

  // Connect WebSocket ONLY in foreground PAY_CODE mode.
  LaunchedEffect(isForegroundActive, mode, activeBarcode) {
    if (!isForegroundActive || mode != CampusCodeMode.PAY_CODE) {
      if (socketConnected) {
        socketClient.close()
        socketConnected = false
      }
      return@LaunchedEffect
    }
    val code = activeBarcode ?: return@LaunchedEffect
    if (!socketConnected) {
      socketConnected = true
      socketClient.connect(scope, code)
    } else {
      socketClient.subscribeBarcode(code)
    }
  }

  LaunchedEffect(socketClient) {
    socketClient.receipts.collect { receipt ->
      latestReceipt = receipt
      advanceToNextCode(clearReceipt = false)
      latestOnPaymentSuccess()
    }
  }

  val scrimInteraction = remember { MutableInteractionSource() }
  val cardInteraction = remember { MutableInteractionSource() }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.62f))
      .systemBarsPadding()
      .clickable(
        interactionSource = scrimInteraction,
        indication = null,
        onClick = onDismiss,
      ),
    contentAlignment = Alignment.Center,
  ) {
    MochiSurface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp, vertical = 16.dp)
        .clickable(
          interactionSource = cardInteraction,
          indication = null,
          onClick = {},
        ),
      shape = MochiRoundedRectangle(28.dp),
      color = MochiTheme.colorScheme.surfaceContainerLow,
      contentColor = MochiTheme.colorScheme.onSurface,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(
            state = rememberScrollState(),
            flingBehavior = MochiScrollDefaults.flingBehavior(),
          )
          .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (visualMode == CampusCodeMode.PAY_CODE) "校园付款码" else "校园身份码",
              style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
              color = MochiTheme.colorScheme.onSurface,
            )
            Text(
              text = if (visualMode == CampusCodeMode.PAY_CODE) {
                "食堂与商超 POS 扫码消费"
              } else {
                "门禁、图书馆与校内身份核验"
              },
              style = MochiTheme.textStyles.labelSmall,
              color = MochiTheme.colorScheme.onSurfaceVariant,
            )
          }
          MochiIconButton(
            onClick = onDismiss,
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Tonal,
          ) {
            TguIcon(name = TguIconNames.CLOSE, contentDescription = "关闭校园码", size = 18.dp)
          }
        }

        Spacer(modifier = Modifier.height(12.dp))

        MochiSegmentedControl(
          selectedIndex = modeOrder.indexOf(visualMode).coerceAtLeast(0),
          onSelect = { idx -> navigateToMode(modeOrder[idx]) },
          items = modeLabels,
          modifier = Modifier.fillMaxWidth(),
        )

        TguMochiExpandable(
          visible = mode == CampusCodeMode.PAY_CODE && latestReceipt != null,
          label = "pay_code_receipt",
        ) {
          val r = latestReceipt ?: return@TguMochiExpandable
          val semantic = MochiTheme.tguSemanticColors
          MochiSurface(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 10.dp)
              .tguMochiBounce(trigger = r),
            shape = MochiRoundedRectangle(14.dp),
            color = semantic.successContainer,
            contentColor = semantic.onSuccessContainer,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TguIcon(
                name = TguIconNames.CHECK_CIRCLE,
                contentDescription = null,
                tint = semantic.onSuccessContainer,
                size = 18.dp,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "支付成功 ${r.amount.formatYuan()}（${r.payName}）",
                style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = semantic.onSuccessContainer,
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(14.dp))

        HorizontalPager(
          state = modePagerState,
          beyondViewportPageCount = 0,
          verticalAlignment = Alignment.Top,
          modifier = Modifier.fillMaxWidth(),
        ) { page ->
          val pageMode = modeOrder[page]
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            if (pageMode != mode) {
              Box(modifier = Modifier.height(260.dp), contentAlignment = Alignment.Center) {
                MochiProgressRing(progress = null, size = 28.dp, strokeWidth = 2.5.dp)
              }
            } else {
              when {
                isLoading && activeBarcode == null -> {
                  Box(modifier = Modifier.height(260.dp), contentAlignment = Alignment.Center) {
                    MochiProgressRing(progress = null, size = 32.dp, strokeWidth = 3.dp)
                  }
                }
                activeBarcode != null -> {
                  Column(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clip(MochiRoundedRectangle(20.dp))
                      .background(Color.White)
                      .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    val bitmaps = renderedBitmaps
                    if (bitmaps == null) {
                      Box(modifier = Modifier.height(296.dp), contentAlignment = Alignment.Center) {
                        MochiProgressRing(progress = null, size = 30.dp, strokeWidth = 3.dp)
                      }
                    } else {
                      Image(
                        bitmap = bitmaps.first,
                        contentDescription = "一卡通条形码",
                        modifier = Modifier
                          .fillMaxWidth()
                          .height(68.dp),
                      )
                      Spacer(modifier = Modifier.height(12.dp))
                      Image(
                        bitmap = bitmaps.second,
                        contentDescription = "一卡通二维码",
                        modifier = Modifier.size(216.dp),
                      )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                      text = activeBarcode.chunked(4).joinToString(" "),
                      style = MochiTheme.textStyles.labelLarge.copy(fontFeatureSettings = "tnum"),
                      color = Color(0xFF1A1C1E),
                    )
                  }

                  Spacer(modifier = Modifier.height(12.dp))
                  PayCodeCountdownSection(
                    batch = batch,
                    slotAnchorEpochMs = slotAnchorEpochMs,
                    isForegroundActive = isForegroundActive,
                    antiScreenshotEnabled = antiScreenshotEnabled,
                    onSlotBoundaryCrossed = { nowMs -> slotEvalEpochMs = nowMs },
                  )
                  if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                      text = errorMessage,
                      style = MochiTheme.textStyles.bodySmall,
                      color = MochiTheme.colorScheme.error,
                    )
                  }
                  Spacer(modifier = Modifier.height(14.dp))
                  MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
                    MochiButton(
                      onClick = { advanceToNextCode(clearReceipt = true) },
                      style = MochiButtonStyle.Tonal,
                      modifier = Modifier.weight(1f),
                    ) {
                      Text("换一个码", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    MochiButton(
                      onClick = {
                        latestReceipt = null
                        onForceRefreshBatch()
                      },
                      enabled = !isLoading,
                      style = MochiButtonStyle.Tonal,
                      modifier = Modifier.weight(1f),
                    ) {
                      Text("拉取新批次", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                  }
                }
                batch != null && errorMessage.isNullOrBlank() -> {
                  Column(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    Text(
                      text = "当前批次离线码已用完或过期",
                      style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
                      color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                    MochiButton(onClick = onForceRefreshBatch, enabled = !isLoading) {
                      Text(if (mode == CampusCodeMode.PAY_CODE) "拉取新批次付款码" else "拉取新批次身份码")
                    }
                  }
                }
                else -> {
                  Column(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    Text(
                      text = errorMessage ?: if (mode == CampusCodeMode.PAY_CODE) {
                        "尚未绑定校园一卡通，无法生成付款码"
                      } else {
                        "尚未绑定校园一卡通，无法生成身份码"
                      },
                      style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
                      color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                    MochiButtonGroup {
                      MochiButton(
                        onClick = onForceRefreshBatch,
                        enabled = !isLoading,
                        style = MochiButtonStyle.Tonal,
                      ) {
                        Text("重试", maxLines = 1, softWrap = false)
                      }
                      MochiButton(onClick = onOpenCardLogin) {
                        Text("去登录一卡通", maxLines = 1, softWrap = false)
                      }
                    }
                  }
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
 * Isolated 1-second countdown scope so 1Hz timer ticks only recompose this progress bar & label
 * instead of the entire PayCodeOverlay, HorizontalPager, and ZXing barcode images.
 */
@Composable
private fun PayCodeCountdownSection(
  batch: PayCodeBatch,
  slotAnchorEpochMs: Long,
  isForegroundActive: Boolean,
  antiScreenshotEnabled: Boolean,
  onSlotBoundaryCrossed: (Long) -> Unit,
) {
  val latestOnBoundary by rememberUpdatedState(onSlotBoundaryCrossed)
  var nowMs by remember(batch.fetchedAtEpochMs, slotAnchorEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }

  LaunchedEffect(isForegroundActive, batch.fetchedAtEpochMs, slotAnchorEpochMs) {
    if (!isForegroundActive) return@LaunchedEffect
    var lastStep = batch.autoRotationSteps(System.currentTimeMillis(), slotAnchorEpochMs)
    while (true) {
      delay(1_000L)
      val current = System.currentTimeMillis()
      nowMs = current
      val step = batch.autoRotationSteps(current, slotAnchorEpochMs)
      if (step != lastStep) {
        lastStep = step
        latestOnBoundary(current)
      }
    }
  }

  val interval = batch.refreshIntervalSeconds.coerceAtLeast(1)
  val elapsedSec = ((nowMs - slotAnchorEpochMs).coerceAtLeast(0L) / 1000L).toInt()
  val secondsRemaining = interval - (elapsedSec % interval)
  val intervalFloat = interval.toFloat()

  MochiWavyProgressBar(
    progress = (secondsRemaining / intervalFloat).coerceIn(0f, 1f),
    active = false,
    amplitude = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  )
  Spacer(modifier = Modifier.height(6.dp))
  Text(
    text = if (antiScreenshotEnabled) {
      "${secondsRemaining}s 后自动换码，已开启防截屏与高亮模式"
    } else {
      "${secondsRemaining}s 后自动换码，高亮模式（防截屏可在设置开启）"
    },
    style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
    color = MochiTheme.colorScheme.onSurfaceVariant,
  )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
