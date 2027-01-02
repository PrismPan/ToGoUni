package com.togouni.core.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.motion.TguMochiAnimatedText
import com.togouni.core.designsystem.motion.tguVisualTextUnits
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiOpenMode
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.LocalMochiSegmentedLists
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionScope
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * Shares the measured container width of [TguMochiListSection] / [TguMochiListCard] /
 * [TguMochiLazyColumn] / [TguMochiLazySheet] with nested [TguMochiListRow] and
 * [TguMochiListPickerRow] instances without attaching per-row `onSizeChanged` modifiers.
 * Keeping `modifier === Modifier` on [MochiListRow] preserves Mochi 0.8.8's `info.rowPlain`
 * zero-`clipPath` scrolling fast path while giving newly scrolled rows exact Frame-0 budgets.
 */
@Stable
internal class TguListContainerWidthHost {
  var widthDp by mutableStateOf(Dp.Unspecified)
}

internal val LocalTguListContainerWidthHost = staticCompositionLocalOf<TguListContainerWidthHost?> { null }

/**
 * Standard Mochi [LazyColumn] host that guarantees uniform [MochiScrollDefaults.flingBehavior]
 * physics and provides [LocalMochiListItemSpacing] + [LocalTguListContainerWidthHost] automatically
 * so nested [tguMochiListSection] / [mochiListSection] groups join cleanly in both grouped-card
 * and segmented-row modes while keeping Mochi 0.8.8's zero-clip row fast path active.
 */
@Composable
fun TguMochiLazyColumn(
  modifier: Modifier = Modifier,
  state: LazyListState = rememberLazyListState(),
  contentPadding: PaddingValues = PaddingValues(0.dp),
  itemSpacing: Dp = 20.dp,
  horizontalAlignment: Alignment.Horizontal = Alignment.Start,
  content: LazyListScope.() -> Unit,
) {
  val density = LocalDensity.current
  val layoutDirection = LocalLayoutDirection.current
  val horizontalPadDp = contentPadding.calculateStartPadding(layoutDirection) +
    contentPadding.calculateEndPadding(layoutDirection)
  val widthHost = remember { TguListContainerWidthHost() }
  CompositionLocalProvider(
    LocalMochiListItemSpacing provides itemSpacing,
    LocalTguListContainerWidthHost provides widthHost,
  ) {
    LazyColumn(
      state = state,
      modifier = modifier.onSizeChanged { size ->
        if (size.width > 0) {
          val innerWidthDp = (with(density) { size.width.toDp() } - horizontalPadDp).coerceAtLeast(0.dp)
          if (innerWidthDp != widthHost.widthDp) {
            widthHost.widthDp = innerWidthDp
          }
        }
      },
      contentPadding = contentPadding,
      verticalArrangement = Arrangement.spacedBy(itemSpacing),
      horizontalAlignment = horizontalAlignment,
      flingBehavior = MochiScrollDefaults.flingBehavior(),
      content = content,
    )
  }
}

/**
 * Lazy grouped section DSL delegating directly to Mochi 0.8.8's [mochiListSection] so long lists
 * recycle individual rows while preserving outer section corners, segmented 2dp gaps, and headers.
 */
fun LazyListScope.tguMochiListSection(
  key: Any,
  header: String? = null,
  footer: String? = null,
  colors: MochiListColors? = null,
  content: MochiListSectionScope.() -> Unit,
) {
  mochiListSection(
    key = key,
    header = header,
    footer = footer,
    colors = colors,
    content = content,
  )
}

/**
 * Wrapper over [MochiListSection] that defaults `animateHeight = false` so dynamic data/background
 * sync updates inside scrolling lists never trigger offscreen clip-layer height jumps, while
 * measuring section width once to preserve Mochi 0.8.8's zero-clip `rowPlain` fast path on rows.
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
  val density = LocalDensity.current
  val widthHost = remember { TguListContainerWidthHost() }
  CompositionLocalProvider(LocalTguListContainerWidthHost provides widthHost) {
    MochiListSection(
      modifier = modifier.onSizeChanged { size ->
        if (size.width > 0) {
          val measuredDp = with(density) { size.width.toDp() }
          if (measuredDp != widthHost.widthDp) {
            widthHost.widthDp = measuredDp
          }
        }
      },
      header = header,
      footer = footer,
      colors = colors,
      animateHeight = animateHeight,
      content = content,
    )
  }
}

/**
 * Wrapper over [MochiListCard] defaulting `animateHeight = false` and sharing measured card width
 * with nested rows so [MochiListRow] keeps `modifier === Modifier` (`rowPlain = true`).
 */
@Composable
fun TguMochiListCard(
  modifier: Modifier = Modifier,
  colors: MochiListColors = MochiListDefaults.colors(),
  showDividers: Boolean = true,
  animateHeight: Boolean = false,
  content: @Composable () -> Unit,
) {
  val density = LocalDensity.current
  val widthHost = remember { TguListContainerWidthHost() }
  CompositionLocalProvider(LocalTguListContainerWidthHost provides widthHost) {
    MochiListCard(
      modifier = modifier.onSizeChanged { size ->
        if (size.width > 0) {
          val measuredDp = with(density) { size.width.toDp() }
          if (measuredDp != widthHost.widthDp) {
            widthHost.widthDp = measuredDp
          }
        }
      },
      colors = colors,
      showDividers = showDividers,
      animateHeight = animateHeight,
      content = content,
    )
  }
}

/**
 * Computes an adaptive horizontal budget for [TguMochiListRow]'s trailing [value] slot from the
 * actual measured [rowWidthDp], [fontScale], [segmented] list mode, and row chrome so trailing
 * marquee values use available horizontal space on wide cards while NEVER encroaching on or
 * truncating left-side labels inside narrower `MochiSheet` rows or large font scales.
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
  segmented: Boolean = false,
): Dp {
  val titleUnits = tguVisualTextUnits(title)
  val clampedFontScale = fontScale.coerceIn(0.85f, 1.5f)
  val maxTitleReserveDp = if (hasLeading) 132.dp else 168.dp
  val titleReserveDp = ((titleUnits * 9.2f + 12f) * clampedFontScale).dp.coerceIn(72.dp, maxTitleReserveDp)
  val effectiveChevron = hasChevron && !segmented
  var chromeReserveDp = 48.dp
  if (hasLeading) {
    val leadMin = if (segmented) 40.dp else 20.dp
    val leadGap = if (segmented) 16.dp else 14.dp
    chromeReserveDp += leadingSize.coerceAtLeast(leadMin) + leadGap
  }
  if (effectiveChevron) chromeReserveDp += 22.dp
  if (hasStatus) chromeReserveDp += 72.dp
  if (hasTrailing) chromeReserveDp += 44.dp

  val upperCap = when {
    hasStatus || hasTrailing -> if (titleUnits <= 10) 156.dp else 136.dp
    !hasSubtitle && !effectiveChevron && titleUnits <= 10 -> 224.dp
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

/**
 * Unified list row built on [MochiListRow] that merges [status], [value], and [trailing] inside a
 * single vertically centered trailing container with dynamic row-width marquee budgeting and
 * tabular numerals (`tnum`), cooperating cleanly with both grouped and Mochi 0.8.8 segmented rows.
 */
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
  val segmented = LocalMochiSegmentedLists.current
  val widthHost = LocalTguListContainerWidthHost.current
  val needsFallbackMeasure = widthHost == null && value != null
  var fallbackRowWidthPx by remember { mutableIntStateOf(0) }
  val valueTextColor = if (enabled) colors.secondary else colors.secondary.copy(alpha = 0.45f)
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
          val rowWidthDp = when {
            widthHost != null -> widthHost.widthDp
            fallbackRowWidthPx > 0 -> with(density) { fallbackRowWidthPx.toDp() }
            else -> Dp.Unspecified
          }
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
            segmented = segmented,
          )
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
            maxWidthHint = valueMaxWidth,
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

  val rowModifier = if (needsFallbackMeasure) {
    modifier.onSizeChanged { size ->
      if (size.width != fallbackRowWidthPx) {
        fallbackRowWidthPx = size.width
      }
    }
  } else {
    modifier
  }

  MochiListRow(
    title = title,
    modifier = rowModifier,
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
 * Picker list row backed by [TguMochiListRow] and Cover-mode Liquid Glass [MochiDropdown] with
 * dynamic row-width marquee budgeting and demand-driven backdrop capture.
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
  val segmented = LocalMochiSegmentedLists.current
  val widthHost = LocalTguListContainerWidthHost.current
  var fallbackRowWidthPx by remember { mutableIntStateOf(0) }
  var expanded by remember { mutableStateOf(false) }
  TguHoldOverlayBackdropDemand(active = expanded)
  val menuItems = remember(options) {
    options.map { option -> MochiItem(label = option) }.toImmutableList()
  }
  val rowModifier = if (widthHost == null) {
    modifier.onSizeChanged { size ->
      if (size.width != fallbackRowWidthPx) {
        fallbackRowWidthPx = size.width
      }
    }
  } else {
    modifier
  }

  TguMochiListRow(
    title = title,
    modifier = rowModifier,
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
          val rowWidthDp = when {
            widthHost != null -> widthHost.widthDp
            fallbackRowWidthPx > 0 -> with(density) { fallbackRowWidthPx.toDp() }
            else -> Dp.Unspecified
          }
          val pickerValueMaxWidth = resolveTguListRowValueMaxWidth(
            title = title,
            hasSubtitle = false,
            hasStatus = false,
            hasTrailing = false,
            hasChevron = true,
            rowWidthDp = rowWidthDp,
            fontScale = density.fontScale,
            segmented = segmented,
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
            maxWidthHint = pickerValueMaxWidth,
            label = "tgu_picker_row_value",
            modifier = Modifier.widthIn(max = pickerValueMaxWidth),
          )
        }
      }
    },
  )
}
