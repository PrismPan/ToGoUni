package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AssignmentTurnedIn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.togouni.app.system.ClassReminderScheduler
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguModalBottomSheet
import com.togouni.core.designsystem.components.TguSheetHeightMode
import com.togouni.core.designsystem.motion.tguStaggeredReveal
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.TodayWidgetCatalog
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetDefaults
import com.togouni.core.model.TodayWidgetSize
import com.togouni.core.model.TodayWidgetType
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private val TODAY_CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

private data class PackedWidgetRow(
  val items: List<TodayWidgetConfig>,
  val fullWidth: Boolean,
)

private fun packWidgetRows(
  widgets: List<TodayWidgetConfig>,
  columns: Int,
): List<PackedWidgetRow> {
  val enabled = widgets.filter { it.enabled }
  if (enabled.isEmpty()) return emptyList()
  // Portrait phones always use at least a 2-column Bento grid so WIDE (2x1) vs COMPACT (1x1) is always distinct.
  val effectiveCols = columns.coerceAtLeast(2)
  val rows = mutableListOf<PackedWidgetRow>()
  val compactBuffer = mutableListOf<TodayWidgetConfig>()

  fun flushCompact() {
    if (compactBuffer.isNotEmpty()) {
      compactBuffer.chunked(effectiveCols).forEach { chunk ->
        rows += PackedWidgetRow(items = chunk, fullWidth = false)
      }
      compactBuffer.clear()
    }
  }

  enabled.forEach { cfg ->
    val isWide = cfg.size == TodayWidgetSize.WIDE || !cfg.type.supportsCompact
    if (isWide) {
      flushCompact()
      rows += PackedWidgetRow(items = listOf(cfg), fullWidth = true)
    } else {
      compactBuffer += cfg
      if (compactBuffer.size == effectiveCols) flushCompact()
    }
  }
  flushCompact()
  return rows
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TodayTab(
  state: TguHubUiState,
  columns: Int,
  contentPadding: PaddingValues,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onOpenCampusCard: () -> Unit,
  onCycleCampusCardMode: () -> Unit,
  onOpenWidgetCustomizer: () -> Unit,
  onOpenUjing: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenChaoxing: () -> Unit,
  onOpenParcel: () -> Unit = {},
  onOpenTimetable: () -> Unit,
  onOpenSecondaryService: (CampusConnectorId) -> Unit = {},
  onShowBanner: (String) -> Unit = {},
) {
  val view = LocalView.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val bentoColumns = columns.coerceAtLeast(2)
  val wideCardPadding = if (state.layoutMode == TguLayoutMode.COMPACT_GRID) 14.dp else 16.dp
  val compactCardPadding = 13.dp
  var hasPlayedReveal by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) { hasPlayedReveal = true }
  val revealEnabled = !hasPlayedReveal
  var liveNow by remember { mutableStateOf(LocalDateTime.now(TODAY_CHINA_ZONE)) }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        liveNow = LocalDateTime.now(TODAY_CHINA_ZONE)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(Unit) {
    while (true) {
      val current = LocalDateTime.now(TODAY_CHINA_ZONE)
      liveNow = current
      val delayMs = ((60 - current.second) * 1000L - current.nano / 1_000_000L).coerceIn(500L, 60_000L)
      delay(delayMs)
    }
  }
  val liveMinute = remember(liveNow) { liveNow.truncatedTo(ChronoUnit.MINUTES) }
  var activePeekWidget by remember { mutableStateOf<TodayWidgetType?>(null) }
  val openPeek: (TodayWidgetType) -> Unit = { type ->
    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    liveNow = LocalDateTime.now(TODAY_CHINA_ZONE)
    activePeekWidget = type
  }
  val upcoming = remember(state.courses, state.bellSlots, state.currentWeek, state.totalWeeks, liveMinute) {
    ClassReminderScheduler.findNextUpcomingSession(
      courses = state.courses,
      bellSlots = state.bellSlots,
      currentWeek = state.currentWeek,
      now = liveNow,
      totalWeeks = state.totalWeeks,
    )
  }
  val rows = remember(state.todayWidgets, bentoColumns) {
    packWidgetRows(state.todayWidgets, bentoColumns)
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (rows.isEmpty()) {
      item {
        TguBentoCard {
          Text("已隐藏全部主页小组件", style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "点击下方按钮重新启用或调整主页小组件布局。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(10.dp))
          FilledTonalButton(onClick = onOpenWidgetCustomizer) {
            Icon(Icons.Rounded.DashboardCustomize, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("自定义主页小组件")
          }
        }
      }
    }

    items(
      count = rows.size,
      key = { idx -> rows[idx].items.joinToString("_") { "${it.type.name}_${it.size.name}" } },
    ) { rowIdx ->
      val row = rows[rowIdx]
      if (row.fullWidth) {
        val cfg = row.items.first()
        RenderTodayWidget(
          cfg = cfg,
          isWide = true,
          cardPadding = wideCardPadding,
          state = state,
          upcoming = upcoming,
          now = liveNow,
          modifier = Modifier
            .fillMaxWidth()
            .tguStaggeredReveal(index = rowIdx, enabled = revealEnabled),
          onOpenPayCode = onOpenPayCode,
          onOpenAuthCode = onOpenAuthCode,
          onOpenCampusCard = { openPeek(TodayWidgetType.CAMPUS_CARD) },
          onCycleCampusCardMode = onCycleCampusCardMode,
          onOpenUjing = { openPeek(TodayWidgetType.LAUNDRY) },
          onQuickScanUjing = onQuickScanUjing,
          onOpenChaoxing = { openPeek(TodayWidgetType.CHAOXING_TODO) },
          onOpenParcel = { openPeek(TodayWidgetType.PARCEL_PICKUP) },
          onOpenTimetable = { openPeek(TodayWidgetType.NEXT_CLASS) },
          onOpenGpa = { openPeek(TodayWidgetType.GPA) },
        )
      } else {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max)
            .tguStaggeredReveal(index = rowIdx, enabled = revealEnabled),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          row.items.forEach { cfg ->
            RenderTodayWidget(
              cfg = cfg,
              isWide = false,
              cardPadding = compactCardPadding,
              state = state,
              upcoming = upcoming,
              now = liveNow,
              modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .heightIn(min = 116.dp),
              onOpenPayCode = onOpenPayCode,
              onOpenAuthCode = onOpenAuthCode,
              onOpenCampusCard = { openPeek(TodayWidgetType.CAMPUS_CARD) },
              onCycleCampusCardMode = onCycleCampusCardMode,
              onOpenUjing = { openPeek(TodayWidgetType.LAUNDRY) },
              onQuickScanUjing = onQuickScanUjing,
              onOpenChaoxing = { openPeek(TodayWidgetType.CHAOXING_TODO) },
              onOpenParcel = { openPeek(TodayWidgetType.PARCEL_PICKUP) },
              onOpenTimetable = { openPeek(TodayWidgetType.NEXT_CLASS) },
              onOpenGpa = { openPeek(TodayWidgetType.GPA) },
            )
          }
          repeat(bentoColumns - row.items.size) {
            Spacer(modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }

  activePeekWidget?.let { peekType ->
    val peekHiddenSections = state.todayWidgets
      .firstOrNull { it.type == peekType }
      ?.hiddenPeekSections
      .orEmpty()
    TguModalBottomSheet(
      onDismissRequest = { activePeekWidget = null },
      heightMode = TguSheetHeightMode.COMPACT_CONTENT,
    ) {
      TodayWidgetPeekSheetContent(
        widgetType = peekType,
        state = state,
        upcoming = upcoming,
        now = liveNow,
        hiddenSections = peekHiddenSections,
        onDismiss = { activePeekWidget = null },
        onOpenPayCode = onOpenPayCode,
        onOpenAuthCode = onOpenAuthCode,
        onQuickScanUjing = onQuickScanUjing,
        onOpenTimetable = onOpenTimetable,
        onOpenSecondaryService = { connectorId ->
          when (connectorId) {
            CampusConnectorId.PARCEL -> onOpenParcel()
            else -> onOpenSecondaryService(connectorId)
          }
        },
        onShowBanner = onShowBanner,
      )
    }
  }
}

@Composable
private fun RenderTodayWidget(
  cfg: TodayWidgetConfig,
  isWide: Boolean,
  cardPadding: androidx.compose.ui.unit.Dp,
  state: TguHubUiState,
  upcoming: ClassReminderScheduler.UpcomingCourse?,
  now: LocalDateTime,
  modifier: Modifier,
  onOpenPayCode: () -> Unit,
  onOpenAuthCode: () -> Unit,
  onOpenCampusCard: () -> Unit,
  onCycleCampusCardMode: () -> Unit,
  onOpenUjing: () -> Unit,
  onQuickScanUjing: () -> Unit,
  onOpenChaoxing: () -> Unit,
  onOpenParcel: () -> Unit,
  onOpenTimetable: () -> Unit,
  onOpenGpa: () -> Unit,
) {
  when (cfg.type) {
    TodayWidgetType.NEXT_CLASS -> when (cfg.styleKey) {
      "BIG_CLOCK" -> NextClassBigClockWidget(
        state = state,
        upcoming = upcoming,
        now = now,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenTimetable,
      )
      "DAY_LIST" -> NextClassDayListWidget(
        state = state,
        upcoming = upcoming,
        now = now,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenTimetable,
      )
      else -> NextClassBoardingWidget(
        state = state,
        upcoming = upcoming,
        now = now,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenTimetable,
      )
    }
    TodayWidgetType.QUICK_ACTIONS -> QuickActionsDockWidget(
      hasPendingDdl = state.chaoxingTodos.any { it.isPending },
      modifier = modifier,
      onOpenPayCode = onOpenPayCode,
      onOpenAuthCode = onOpenAuthCode,
      onQuickScanUjing = onQuickScanUjing,
      onOpenChaoxing = onOpenChaoxing,
    )
    TodayWidgetType.CAMPUS_CARD -> when (cfg.styleKey) {
      "DUAL_SPLIT" -> CampusCardDualSplitWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenCampusCard,
      )
      "QUICK_PAY" -> CampusCardQuickPayWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onOpenPayCode = onOpenPayCode,
        onClick = onOpenCampusCard,
      )
      else -> CampusCardInstrumentWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onCycleMode = onCycleCampusCardMode,
        onClick = onOpenCampusCard,
      )
    }
    TodayWidgetType.GPA -> when (cfg.styleKey) {
      "CREDIT_BAR" -> GpaCreditBarWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenGpa,
      )
      "MINIMAL" -> GpaMinimalWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenGpa,
      )
      else -> GpaCompassWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenGpa,
      )
    }
    TodayWidgetType.LAUNDRY -> when (cfg.styleKey) {
      "WALLET_SCAN" -> LaundryWalletScanWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onQuickScanUjing = onQuickScanUjing,
        onClick = onOpenUjing,
      )
      else -> LaundryRadarWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenUjing,
      )
    }
    TodayWidgetType.CHAOXING_TODO -> when (cfg.styleKey) {
      "FOCUS_ONE" -> ChaoxingFocusOneWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenChaoxing,
      )
      else -> ChaoxingDdlChecklistWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenChaoxing,
      )
    }
    TodayWidgetType.PARCEL_PICKUP -> when (cfg.styleKey) {
      "CODE_WALL" -> ParcelCodeWallWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenParcel,
      )
      else -> ParcelPickupTicketWidget(
        state = state,
        isWide = isWide,
        cardPadding = cardPadding,
        modifier = modifier,
        onClick = onOpenParcel,
      )
    }
  }
}

@Composable
fun HomeWidgetCustomizerSheetContent(
  widgets: List<TodayWidgetConfig>,
  onToggleEnabled: (TodayWidgetType, Boolean) -> Unit,
  onToggleSize: (TodayWidgetType) -> Unit,
  onMoveWidget: (TodayWidgetType, delta: Int) -> Unit,
  onResetDefaults: () -> Unit,
  onSetStyle: (TodayWidgetType, String) -> Unit = { _, _ -> },
  onTogglePeekSection: (TodayWidgetType, String) -> Unit = { _, _ -> },
  onApplyPreset: (String) -> Unit = {},
) {
  val view = LocalView.current
  var inspectedType by remember { mutableStateOf<TodayWidgetType?>(null) }
  var showResetConfirm by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp)
      .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Rounded.DashboardCustomize,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
          Text("自定义主页小组件", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(
            text = "点击名称定制主页样式与二级抽屉模块",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(modifier = Modifier.width(6.dp))
      TextButton(onClick = { showResetConfirm = true }) {
        Text("恢复默认", maxLines = 1, softWrap = false)
      }
    }

    val activePresetKey = remember(widgets) {
      when (widgets) {
        TodayWidgetDefaults.defaultWidgets() -> "DEFAULT"
        TodayWidgetDefaults.minimalPreset() -> "MINIMAL"
        TodayWidgetDefaults.commandCenterPreset() -> "COMMAND"
        else -> null
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      listOf(
        Triple("DEFAULT", "均衡默认", "微仪表"),
        Triple("MINIMAL", "极简壁纸", "通透大字"),
        Triple("COMMAND", "信息流全览", "高密度"),
      ).forEach { (presetKey, label, sub) ->
        val isActive = activePresetKey == presetKey
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
          } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
          },
          contentColor = if (isActive) {
            MaterialTheme.colorScheme.onPrimaryContainer
          } else {
            MaterialTheme.colorScheme.onSurface
          },
          border = if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
          modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onApplyPreset(presetKey)
            },
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(
              text = label,
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = sub,
              style = MaterialTheme.typography.labelSmall,
              color = if (isActive) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              maxLines = 1,
            )
          }
        }
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 420.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      itemsIndexed(widgets, key = { _, item -> item.type.name }) { idx, cfg ->
        val widgetIcon = when (cfg.type) {
          TodayWidgetType.NEXT_CLASS -> Icons.Rounded.Schedule
          TodayWidgetType.QUICK_ACTIONS -> Icons.Rounded.QrCode2
          TodayWidgetType.CAMPUS_CARD -> Icons.Rounded.AccountBalanceWallet
          TodayWidgetType.GPA -> Icons.Rounded.School
          TodayWidgetType.LAUNDRY -> Icons.Rounded.LocalLaundryService
          TodayWidgetType.CHAOXING_TODO -> Icons.Rounded.AssignmentTurnedIn
          TodayWidgetType.PARCEL_PICKUP -> Icons.Rounded.Inventory2
        }
        val styleLabel = TodayWidgetCatalog.styleLabel(cfg.type, cfg.styleKey)
        val hasCustomization = TodayWidgetCatalog.stylesFor(cfg.type).size > 1 ||
          TodayWidgetCatalog.peekSectionsFor(cfg.type).isNotEmpty()

        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = if (cfg.enabled) {
                  MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                } else {
                  MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (cfg.enabled) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(32.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = widgetIcon,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                  )
                }
              }
              Text(
                text = cfg.type.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              Switch(
                checked = cfg.enabled,
                onCheckedChange = { onToggleEnabled(cfg.type, it) },
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                if (cfg.type.supportsCompact) {
                  val isWide = cfg.size == TodayWidgetSize.WIDE
                  Surface(
                    shape = CircleShape,
                    color = if (isWide && cfg.enabled) {
                      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                    } else {
                      MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (isWide && cfg.enabled) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                      .clip(CircleShape)
                      .clickable(enabled = cfg.enabled) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onToggleSize(cfg.type)
                      },
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.SyncAlt,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                      )
                      Text(
                        text = if (isWide) "宽卡" else "小卡",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        softWrap = false,
                      )
                    }
                  }
                } else {
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                  ) {
                    Text(
                      text = "固定通栏",
                      style = MaterialTheme.typography.labelSmall,
                      modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                      maxLines = 1,
                      softWrap = false,
                    )
                  }
                }
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primary.copy(alpha = if (cfg.enabled) 0.12f else 0.06f),
                  contentColor = if (cfg.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = hasCustomization) {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      inspectedType = cfg.type
                    },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    if (hasCustomization) {
                      Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                      )
                    }
                    Text(
                      text = styleLabel,
                      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                  onClick = { onMoveWidget(cfg.type, -1) },
                  enabled = idx > 0,
                  modifier = Modifier.size(32.dp),
                ) {
                  Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上移${cfg.type.title}", modifier = Modifier.size(18.dp))
                }
                IconButton(
                  onClick = { onMoveWidget(cfg.type, 1) },
                  enabled = idx < widgets.lastIndex,
                  modifier = Modifier.size(32.dp),
                ) {
                  Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下移${cfg.type.title}", modifier = Modifier.size(18.dp))
                }
              }
            }
          }
        }
      }
    }
  }

  if (showResetConfirm) {
    AlertDialog(
      onDismissRequest = { showResetConfirm = false },
      title = { Text("恢复默认主页布局") },
      text = { Text("将重置所有主页小组件的显示开关、样式、二级模块、顺序与尺寸为默认配置，确定继续吗？") },
      confirmButton = {
        Button(
          onClick = {
            showResetConfirm = false
            onResetDefaults()
          },
        ) {
          Text("确认恢复")
        }
      },
      dismissButton = {
        TextButton(onClick = { showResetConfirm = false }) { Text("取消") }
      },
    )
  }

  inspectedType?.let { targetType ->
    val cfg = widgets.firstOrNull { it.type == targetType } ?: return@let
    val styleOptions = TodayWidgetCatalog.stylesFor(cfg.type)
    val peekSections = TodayWidgetCatalog.peekSectionsFor(cfg.type)
    AlertDialog(
      onDismissRequest = { inspectedType = null },
      title = {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("${cfg.type.title} · 个性化", style = MaterialTheme.typography.titleLarge)
        }
      },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (styleOptions.isNotEmpty()) {
            Text(
              text = "主页卡片样式",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = MaterialTheme.colorScheme.primary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              styleOptions.forEach { option ->
                val selected = cfg.styleKey == option.key ||
                  (option.key == "DEFAULT" && styleOptions.none { it.key == cfg.styleKey })
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                  },
                  border = if (selected) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                  } else {
                    null
                  },
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                      view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                      onSetStyle(cfg.type, option.key)
                    },
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = option.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                      Text(
                        text = option.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    if (selected) {
                      Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "已选中",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                      )
                    }
                  }
                }
              }
            }
          }

          if (peekSections.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "二级抽屉显示模块",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "自由开关点击卡片后弹出的速览抽屉内容",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              peekSections.forEach { section ->
                val isVisible = section.key !in cfg.hiddenPeekSections
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surfaceContainerLow,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text = section.label,
                      style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                      modifier = Modifier.weight(1f),
                    )
                    Switch(
                      checked = isVisible,
                      onCheckedChange = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onTogglePeekSection(cfg.type, section.key)
                      },
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(onClick = { inspectedType = null }) { Text("完成") }
      },
    )
  }
}

internal fun weekdayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
  1 -> "周一"
  2 -> "周二"
  3 -> "周三"
  4 -> "周四"
  5 -> "周五"
  6 -> "周六"
  7 -> "周日"
  else -> "周$dayOfWeek"
}
