package com.togouni.core.designsystem.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiAnimatedText
import com.togouni.core.designsystem.motion.rememberTguChevronRotation
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiOpenMode
import ui.feice.mochi.basic.MochiPopoverButton
import ui.feice.mochi.basic.MochiTabRow
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * Pure Mochi scrollable underline filter bar backed directly by [MochiTabRow].
 * Replaces cluttered pill rows / wrapped chip grids for multi-option counted filters
 * (e.g. homework status, classroom floors/buildings, library reading rooms).
 */
@Composable
fun TguMochiFilterTabBar(
  items: ImmutableList<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  scrollable: Boolean = true,
) {
  if (items.isEmpty()) return
  val view = LocalView.current
  val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
  MochiTabRow(
    tabs = items,
    selectedIndex = safeIndex,
    onSelect = { idx ->
      if (idx in items.indices && idx != safeIndex) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onSelect(idx)
      }
    },
    modifier = modifier.fillMaxWidth(),
    enabled = enabled,
    scrollable = scrollable,
  )
}

/**
 * Pure Mochi Liquid Glass dropdown filter control backed directly by [MochiDropdown].
 * Uses a clean ceramic card trigger surface (matching list cards in light/dark mode) while
 * bridging [LocalTguOverlayBackdrop] into [LocalMochiBackdrop] so the floating menu renders
 * genuine AGSL Liquid Glass with native Cover morphing and zero RenderNode cycles.
 */
@Composable
fun TguMochiFilterDropdown(
  options: ImmutableList<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
  leadingIconName: String? = null,
  enabled: Boolean = true,
) {
  if (options.isEmpty()) return
  val view = LocalView.current
  val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
  var expanded by remember { mutableStateOf(false) }
  TguHoldOverlayBackdropDemand(active = expanded)
  val chevronRotation = rememberTguChevronRotation(expanded)
  val menuItems = remember(options) {
    options.map { label -> MochiItem(label = label) }.toImmutableList()
  }
  val scheme = MochiTheme.colorScheme
  val triggerContainer = if (scheme.isDark) scheme.surfaceContainerHigh else MochiDefaults.groupedContainer()
  val dropdownColors = MochiDropdownDefaults.dropdownColors(
    buttonColor = triggerContainer,
    buttonContentColor = scheme.onSurface,
  )

  CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
    MochiDropdown(
      expanded = expanded,
      onExpandedChange = { expanded = it },
      items = menuItems,
      selectedIndex = safeIndex,
      enabled = enabled,
      colors = dropdownColors,
      behavior = MochiDropdownDefaults.behavior(
        openMode = MochiOpenMode.Cover,
        align = MochiAlign.End,
      ),
      buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
      buttonMinHeight = 40.dp,
      buttonCornerRadius = MochiDropdownDefaults.ButtonCornerRadius,
      onItemClick = { idx ->
        expanded = false
        if (idx in options.indices && idx != safeIndex) {
          view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
          onSelect(idx)
        }
      },
      modifier = modifier,
    ) {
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
          if (!leadingIconName.isNullOrBlank()) {
            TguIcon(
              name = leadingIconName,
              contentDescription = null,
              tint = scheme.primary,
              size = 15.dp,
            )
          }
          TguMochiAnimatedText(
            text = options[safeIndex],
            style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            enableNumericWheel = true,
            globalTierOnly = true,
            marqueeOnOverflow = true,
            label = "tgu_filter_dropdown_label",
          )
        }
        TguIcon(
          name = TguIconNames.CHEVRON_DOWN,
          contentDescription = null,
          tint = scheme.onSurfaceVariant,
          size = 15.dp,
          modifier = Modifier.rotate(chevronRotation),
        )
      }
    }
  }
}

/**
 * Pure Mochi Liquid Glass capsule popover filter control backed directly by [MochiPopoverButton].
 * Shares the exact capsule geometry (`40.dp` height, [MochiDropdownDefaults.ButtonCornerRadius]),
 * ceramic trigger colors, and `Cover` Liquid Glass morph ("从哪来回哪去") with
 * [TguMochiFilterDropdown] so complex inline selectors (such as multi-period ranges) morph
 * smoothly out of the filter capsule instead of pushing page layout downward.
 */
@Composable
fun TguMochiFilterPopover(
  expanded: Boolean,
  onExpandedChange: (Boolean) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  leadingIconName: String? = null,
  active: Boolean = false,
  enabled: Boolean = true,
  popoverWidth: Dp = 312.dp,
  align: MochiAlign = MochiAlign.Start,
  popoverContent: @Composable ColumnScope.() -> Unit,
) {
  val scheme = MochiTheme.colorScheme
  TguHoldOverlayBackdropDemand(active = expanded)
  val chevronRotation = rememberTguChevronRotation(expanded)
  val triggerContainer = when {
    active && scheme.isDark -> scheme.surfaceContainerHighest
    scheme.isDark -> scheme.surfaceContainerHigh
    else -> MochiDefaults.groupedContainer()
  }
  val dropdownColors = MochiDropdownDefaults.dropdownColors(
    buttonColor = triggerContainer,
    buttonContentColor = scheme.onSurface,
  )

  CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
    MochiPopoverButton(
      expanded = expanded,
      onExpandedChange = onExpandedChange,
      popover = popoverContent,
      modifier = modifier,
      enabled = enabled,
      width = popoverWidth,
      contentPadding = PaddingValues(14.dp),
      colors = dropdownColors,
      behavior = MochiDropdownDefaults.behavior(
        openMode = MochiOpenMode.Cover,
        align = align,
      ),
      buttonPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
      buttonMinHeight = 40.dp,
    ) {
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
          if (!leadingIconName.isNullOrBlank()) {
            TguIcon(
              name = leadingIconName,
              contentDescription = null,
              tint = scheme.primary,
              size = 15.dp,
            )
          }
          TguMochiAnimatedText(
            text = label,
            style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = scheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            enableNumericWheel = true,
            globalTierOnly = true,
            marqueeOnOverflow = true,
            label = "tgu_filter_popover_label",
          )
        }
        TguIcon(
          name = TguIconNames.CHEVRON_DOWN,
          contentDescription = null,
          tint = scheme.onSurfaceVariant,
          size = 15.dp,
          modifier = Modifier.rotate(chevronRotation),
        )
      }
    }
  }
}

/**
 * Pure Mochi Liquid Glass circular icon dropdown trigger for inline list-card overflow actions
 * (e.g. Ujing saved devices, Electricity room card).
 * Gives the trigger a clear, tactile circular surface (`surfaceContainerHigh`) so it never blends
 * invisibly into light tonal or white list cards, preserving Mochi's Cover morph ("从哪来回哪去")
 * while rendering the expanded menu with genuine AGSL Liquid Glass via [LocalTguOverlayBackdrop].
 */
@Composable
fun TguMochiIconDropdown(
  expanded: Boolean,
  onExpandedChange: (Boolean) -> Unit,
  items: ImmutableList<MochiItem>,
  onItemClick: (Int) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  selectedIndex: Int = -1,
  size: Dp = MochiButtonDefaults.IconSizeSmall,
  align: MochiAlign = MochiAlign.End,
  content: @Composable () -> Unit,
) {
  val scheme = MochiTheme.colorScheme
  TguHoldOverlayBackdropDemand(active = expanded)
  val buttonColor = if (scheme.isDark) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh
  val colors = MochiDropdownDefaults.iconDropdownColors(
    buttonColor = buttonColor,
    buttonContentColor = scheme.onSurfaceVariant,
  )

  CompositionLocalProvider(LocalMochiBackdrop provides LocalTguOverlayBackdrop.current) {
    MochiIconDropdown(
      expanded = expanded,
      onExpandedChange = onExpandedChange,
      items = items,
      onItemClick = onItemClick,
      modifier = modifier,
      enabled = enabled,
      selectedIndex = selectedIndex,
      colors = colors,
      behavior = MochiDropdownDefaults.iconBehavior(
        openMode = MochiOpenMode.Cover,
        align = align,
      ),
      size = size,
      icon = content,
    )
  }
}
