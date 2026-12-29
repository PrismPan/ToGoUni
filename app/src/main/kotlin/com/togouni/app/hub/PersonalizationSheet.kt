package com.togouni.app.hub

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguMochiListPickerRow
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.performance.VisualPerformanceTier
import com.togouni.core.designsystem.performance.recommendPerformanceTier
import com.togouni.core.designsystem.theme.LocalTguThemeRevealState
import com.togouni.core.designsystem.theme.TguFontFamily
import com.togouni.core.designsystem.theme.TguThemeMode
import com.togouni.core.designsystem.theme.resolveTguEffectiveDark
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiSelectFrame
import ui.feice.mochi.basic.MochiSelectionCheck
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.revealIfShadeChanges
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/**
 * Pure Mochi-native appearance & performance settings content rendered inside [TguMochiSheet].
 * Replaces legacy custom wallpaper & Haze blur controls with Monet dynamic theme mode,
 * AMOLED pure-black dark canvas, 3-tier Mochi Liquid Glass / graphics quality mapping,
 * and adaptive layout density.
 */
@Composable
fun PersonalizationSheetContent(
  state: TguHubUiState,
  currentColumns: Int,
  onSelectTheme: (TguThemeMode) -> Unit,
  onTogglePureBlackDark: (Boolean) -> Unit,
  onSelectFontFamily: (TguFontFamily) -> Unit = {},
  onSelectLayoutMode: (TguLayoutMode) -> Unit,
  onSelectPerformanceTier: (VisualPerformanceTier) -> Unit,
) {
  val context = LocalContext.current
  val systemDark = isSystemInDarkTheme()
  val revealState = LocalTguThemeRevealState.current
  val recommendedTier = remember(context) {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    recommendPerformanceTier(
      isLowRamDevice = am?.isLowRamDevice == true,
      isPowerSaveMode = pm?.isPowerSaveMode == true,
    )
  }

  val themeModes = remember { TguThemeMode.entries }

  val fontFamilies = remember { TguFontFamily.entries }
  val fontFamilyLabels = remember { fontFamilies.map { it.label }.toImmutableList() }
  val selectedFontIndex = fontFamilies.indexOf(state.fontFamily).coerceAtLeast(0)

  val layoutModes = remember { listOf(TguLayoutMode.AUTO, TguLayoutMode.COMPACT_GRID) }
  val layoutLabels = remember { layoutModes.map { it.label }.toImmutableList() }
  val selectedLayoutIndex = layoutModes.indexOf(state.layoutMode).coerceAtLeast(0)
  val colors = MochiTheme.colorScheme

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(20.dp),
  ) {
    // Visual miniature theme preview cards with MochiSelectFrame + MochiSelectionCheck
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        themeModes.forEach { mode ->
          val selected = state.themeMode == mode
          Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            MochiSelectFrame(
              selected = selected,
              onClick = {
                val fromDark = resolveTguEffectiveDark(state.themeMode, systemDark)
                val toDark = resolveTguEffectiveDark(mode, systemDark)
                revealState.revealIfShadeChanges(fromDark = fromDark, toDark = toDark) {
                  onSelectTheme(mode)
                }
              },
              modifier = Modifier
                .fillMaxWidth()
                .height(86.dp),
            ) {
              ThemeModeMiniPreview(
                mode = mode,
                pureBlackDark = state.pureBlackDark,
                accentColor = colors.primary,
              )
            }
            Text(
              text = mode.label,
              style = MochiTheme.textStyles.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              ),
              color = if (selected) colors.onSurface else colors.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
            )
            MochiSelectionCheck(selected = selected)
          }
        }
      }
    }

    TguMochiListSection(
      header = "主题与色彩",
      footer = "自动跟随系统 Material You 壁纸取色，切换深浅色时原位平滑揭开。",
    ) {
      TguMochiListRow(
        title = "纯黑深色画布",
        subtitle = "深色模式下页面背景使用纯黑，保留卡片层级",
        trailing = {
          MochiSwitch(
            checked = state.pureBlackDark,
            onCheckedChange = onTogglePureBlackDark,
          )
        },
      )
    }

    TguMochiListSection(
      header = "液态玻璃与性能",
      footer = "当前设备推荐「${recommendedTier.label}」。可按设备性能与续航偏好随时切换。",
    ) {
      VisualPerformanceTier.entries.forEach { tier ->
        val isSelected = state.visualPerformanceTier == tier
        val isRecommended = tier == recommendedTier
        TguMochiListRow(
          title = tier.label,
          subtitle = tier.subtitle,
          titleTrailing = if (isRecommended) {
            { TguMochiStatusChip(text = "推荐", tone = TguMochiTone.PRIMARY) }
          } else {
            null
          },
          checked = isSelected,
          onClick = { onSelectPerformanceTier(tier) },
        )
      }
    }

    TguMochiListSection(
      header = "字体与排版",
      footer = "Google Sans 仅优化数字与拉丁字形，中文自动回退系统字体；当前屏幕有效列数：$currentColumns 列。",
    ) {
      TguMochiListPickerRow(
        title = "应用字体",
        options = fontFamilyLabels,
        selectedIndex = selectedFontIndex,
        onSelect = { idx -> onSelectFontFamily(fontFamilies[idx]) },
      )
      TguMochiListPickerRow(
        title = "内容排布",
        options = layoutLabels,
        selectedIndex = selectedLayoutIndex,
        onSelect = { idx -> onSelectLayoutMode(layoutModes[idx]) },
      )
    }
  }
}

@Composable
private fun ThemeModeMiniPreview(
  mode: TguThemeMode,
  pureBlackDark: Boolean,
  accentColor: Color,
) {
  val lightBg = Color(0xFFF2F2F7)
  val lightCard = Color(0xFFFFFFFF)
  val lightLine = Color(0xFFD1D1D6)
  val darkBg = if (pureBlackDark) Color(0xFF000000) else Color(0xFF141418)
  val darkCard = Color(0xFF232329)
  val darkLine = Color(0xFF484852)

  when (mode) {
    TguThemeMode.SYSTEM -> {
      Row(modifier = Modifier.fillMaxSize()) {
        MiniThemeHalf(
          bg = lightBg,
          card = lightCard,
          line = lightLine,
          accent = accentColor,
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
        )
        MiniThemeHalf(
          bg = darkBg,
          card = darkCard,
          line = darkLine,
          accent = accentColor,
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
        )
      }
    }
    TguThemeMode.LIGHT -> MiniThemeHalf(
      bg = lightBg,
      card = lightCard,
      line = lightLine,
      accent = accentColor,
      modifier = Modifier.fillMaxSize(),
    )
    TguThemeMode.DARK -> MiniThemeHalf(
      bg = darkBg,
      card = darkCard,
      line = darkLine,
      accent = accentColor,
      modifier = Modifier.fillMaxSize(),
    )
  }
}

@Composable
private fun MiniThemeHalf(
  bg: Color,
  card: Color,
  line: Color,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  val cardShape = remember { MochiRoundedRectangle(8.dp) }
  Column(
    modifier = modifier
      .background(bg)
      .padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth(0.52f)
        .height(6.dp)
        .clip(MochiCapsule)
        .background(accent),
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
        .clip(cardShape)
        .background(card)
        .padding(6.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(0.75f)
          .height(5.dp)
          .clip(MochiCapsule)
          .background(line),
      )
      Box(
        modifier = Modifier
          .fillMaxWidth(0.48f)
          .height(4.dp)
          .clip(MochiCapsule)
          .background(line.copy(alpha = 0.65f)),
      )
    }
    Box(
      modifier = Modifier
        .align(Alignment.CenterHorizontally)
        .width(26.dp)
        .height(5.dp)
        .clip(MochiCapsule)
        .background(card),
    )
  }
}
