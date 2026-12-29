package com.togouni.app.card

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.togouni.app.hub.ElectricityPayFlowState
import com.togouni.app.hub.ElectricityPayStage
import com.togouni.app.hub.ElectricityPickerState
import com.togouni.connector.wxykt.ElectricityLevelDef
import com.togouni.connector.wxykt.ElectricityOption
import com.togouni.core.designsystem.charts.TguMochiLineChart
import com.togouni.core.designsystem.components.TguMochiEmptyState
import com.togouni.core.designsystem.components.TguMochiIconDropdown
import com.togouni.core.designsystem.components.TguMochiListCard
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.designsystem.motion.TguMochiExpandable
import com.togouni.core.designsystem.motion.tguMochiBounce
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ElectricityDailySnapshot
import com.togouni.core.model.ElectricityUsageAnalyzer
import com.togouni.core.model.MoneyFen
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.WalletSnapshot
import com.togouni.core.model.buildElectricityRoomKey
import com.togouni.core.model.estimateElectricityYuanLabel
import com.togouni.core.model.formatElectricityKwh
import com.togouni.core.model.stripCampusName
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonGroup
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiRemovableChip
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DormElectricityCard(
  wallet: WalletSnapshot?,
  savedElectricity: SavedElectricityState?,
  electricitySnapshots: List<ElectricityDailySnapshot> = emptyList(),
  picker: ElectricityPickerState,
  payFlow: ElectricityPayFlowState,
  isBiometricCardPinEnabled: Boolean,
  onStartPicker: () -> Unit,
  onCancelPicker: () -> Unit,
  onSelectOption: (ElectricityLevelDef, ElectricityOption) -> Unit,
  onSubmitManualInput: (ElectricityLevelDef, String) -> Unit,
  onRewindLevel: (Int) -> Unit,
  onRefreshSaved: () -> Unit,
  onRechargeElectricity: (amountYuan: String) -> Unit,
  onStartQuickAlipayBridge: () -> Unit,
  onStartDirectCardPay: (amountYuan: String) -> Unit,
  onCheckAlipayBridgeArrival: () -> Unit,
  onUpdateReadyPayAmount: (amountYuan: String) -> Unit,
  onConsumeBiometricPromptPending: () -> Unit,
  onSubmitBiometricPay: () -> Unit,
  onReportBiometricError: (String) -> Unit = {},
  onDisableBiometricCardPin: () -> Unit,
  onSubmitNativePin: (cardPin: String, enableBiometricOnSuccess: Boolean) -> Unit,
  onCancelPayFlow: () -> Unit,
  onOpenAlipayCardRecharge: () -> Unit,
  isRechargePreparing: Boolean = false,
  isDiagRunning: Boolean = false,
  diagReport: String? = null,
  developerModeEnabled: Boolean = false,
  onDiagnoseCardPay: () -> Unit = {},
  onDismissDiagReport: () -> Unit = {},
  onOpenWebCharge: () -> Unit,
  onOpenWeChat: () -> Unit,
) {
  var showDirectCardDialog by remember { mutableStateOf(false) }
  var showMoreMenu by remember { mutableStateOf(false) }
  var rechargeAmountDraft by rememberSaveable { mutableStateOf("50") }
  val context = LocalContext.current
  val biometricSupported = remember(context) { TguBiometricAuth.isBiometricAvailable(context) }
  var dismissedSuccessAtMs by remember { mutableStateOf(0L) }
  val showSuccessBanner = !payFlow.lastSuccessTitle.isNullOrBlank() &&
    payFlow.lastSuccessAtMs > 0L &&
    payFlow.lastSuccessAtMs != dismissedSuccessAtMs

  LaunchedEffect(payFlow.lastSuccessAtMs) {
    if (payFlow.lastSuccessAtMs > 0L && payFlow.lastSuccessAtMs != dismissedSuccessAtMs) {
      delay(8_000L)
      dismissedSuccessAtMs = payFlow.lastSuccessAtMs
    }
  }

  val menuItems = remember(
    isBiometricCardPinEnabled,
    biometricSupported,
    developerModeEnabled,
    isDiagRunning,
    isRechargePreparing,
  ) {
    buildList {
      add(
        MochiItem(
          label = "切换宿舍房间",
          icon = { tint -> TguIcon(TguIconNames.HOME_BUILDING, null, size = 18.dp, tint = tint) },
          onClick = onStartPicker,
        ),
      )
      add(
        MochiItem(
          label = "官方网页电费页",
          icon = { tint -> TguIcon(TguIconNames.GLOBE, null, size = 18.dp, tint = tint) },
          onClick = onOpenWebCharge,
        ),
      )
      add(
        MochiItem(
          label = "去微信缴费",
          icon = { tint -> TguIcon(TguIconNames.WALLET, null, size = 18.dp, tint = tint) },
          onClick = onOpenWeChat,
        ),
      )
      if (developerModeEnabled) {
        add(
          MochiItem(
            label = if (isDiagRunning) "正在诊断协议…" else "卡账户协议诊断",
            icon = { tint -> TguIcon(TguIconNames.BUG, null, size = 18.dp, tint = tint) },
            onClick = { if (!isDiagRunning && !isRechargePreparing) onDiagnoseCardPay() },
          ),
        )
      }
    }.toImmutableList()
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    if (picker.isEditing) {
      TguMochiListCard(showDividers = false) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "绑定宿舍房间",
              style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MochiTheme.colorScheme.onSurface,
            )
            MochiButton(onClick = onCancelPicker, style = MochiButtonStyle.Text) {
              Text("取消")
            }
          }
          Spacer(modifier = Modifier.height(10.dp))
          val visibleLevels = picker.levels.filter { it.level !in picker.hiddenLevels }
          val selectedTrail = visibleLevels.filter { !picker.selectedValues[it.code].isNullOrBlank() }
          val activeLevel = visibleLevels.firstOrNull { picker.selectedValues[it.code].isNullOrBlank() }
            ?: visibleLevels.lastOrNull()

          if (picker.isLoading && visibleLevels.isEmpty()) {
            Row(
              modifier = Modifier.padding(vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "正在加载楼栋列表…",
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
            }
          } else if (visibleLevels.isEmpty()) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "未能加载宿舍列表",
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
              )
              MochiButton(onClick = onStartPicker, style = MochiButtonStyle.Tonal) {
                Text("重试", maxLines = 1, softWrap = false)
              }
            }
          } else {
            if (selectedTrail.isNotEmpty()) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
              ) {
                selectedTrail.forEach { lvl ->
                  val labelText = picker.selectedLabels[lvl.code] ?: picker.selectedValues[lvl.code].orEmpty()
                  MochiRemovableChip(
                    label = cleanCampusPrefix(labelText),
                    enabled = !picker.isLoading,
                    onRemove = { onRewindLevel(lvl.level) },
                  )
                }
              }
              Spacer(modifier = Modifier.height(10.dp))
            }

            if (activeLevel != null) {
              val options = picker.optionsByLevel[activeLevel.level].orEmpty()
              Text(
                text = "选择${activeLevel.name}",
                style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MochiTheme.colorScheme.onSurface,
              )
              Spacer(modifier = Modifier.height(8.dp))

              if (picker.isLoading) {
                Row(
                  modifier = Modifier.padding(vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = if (picker.isFinalQuerying) "正在查询宿舍电费…" else "正在加载${activeLevel.name}…",
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                  )
                }
              } else if (options.isNotEmpty()) {
                var filterQuery by remember(activeLevel.code, options) { mutableStateOf("") }
                if (options.size > 6) {
                  MochiSearchBar(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it },
                    placeholder = "搜索${activeLevel.name}（共 ${options.size} 项）",
                    modifier = Modifier.fillMaxWidth(),
                  )
                  Spacer(modifier = Modifier.height(8.dp))
                }

                val filtered = remember(options, filterQuery) {
                  val q = filterQuery.trim()
                  if (q.isEmpty()) {
                    options
                  } else {
                    options.filter {
                      it.name.contains(q, ignoreCase = true) || it.value.contains(q, ignoreCase = true)
                    }
                  }
                }

                if (filtered.isEmpty()) {
                  Text(
                    text = "未找到匹配的${activeLevel.name}",
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                  )
                } else {
                  val optionPairs = remember(filtered) { filtered.chunked(2) }
                  LazyColumn(
                    modifier = Modifier
                      .fillMaxWidth()
                      .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    flingBehavior = MochiScrollDefaults.flingBehavior(),
                  ) {
                    items(
                      items = optionPairs,
                      key = { pair -> "${activeLevel.code}_${pair.first().value}" },
                    ) { pair ->
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                      ) {
                        pair.forEach { opt ->
                          val isSelected = picker.selectedValues[activeLevel.code] == opt.value
                          MochiSurface(
                            shape = MochiRoundedRectangle(12.dp),
                            color = if (isSelected) {
                              MochiTheme.colorScheme.primaryContainer
                            } else {
                              MochiTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (isSelected) {
                              MochiTheme.colorScheme.onPrimaryContainer
                            } else {
                              MochiTheme.colorScheme.onSurface
                            },
                            onClick = { onSelectOption(activeLevel, opt) },
                            modifier = Modifier.weight(1f),
                          ) {
                            Text(
                              text = stripCampusName(opt.name).ifBlank { opt.name },
                              style = MochiTheme.textStyles.bodySmall.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                              ),
                              color = if (isSelected) {
                                MochiTheme.colorScheme.onPrimaryContainer
                              } else {
                                MochiTheme.colorScheme.onSurface
                              },
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                              modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                          }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                      }
                    }
                  }
                }
              } else {
                var manualText by remember(activeLevel.code) {
                  mutableStateOf(picker.selectedValues[activeLevel.code].orEmpty())
                }
                val maxLevel = picker.levels.maxOfOrNull { it.level } ?: picker.levels.size
                val isFinalLevel = activeLevel.level >= maxLevel && !(picker.moreImpl && activeLevel.level == 1)
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  MochiTextField(
                    value = manualText,
                    onValueChange = { manualText = it },
                    placeholder = "输入${activeLevel.name}",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                  )
                  MochiButton(
                    onClick = { onSubmitManualInput(activeLevel, manualText) },
                    enabled = manualText.isNotBlank(),
                  ) {
                    Text(if (isFinalLevel) "查询" else "下一步")
                  }
                }
              }
            }
          }
        }
      }
    } else if (savedElectricity != null) {
      val cleanRoomHeader = savedElectricity.roomLabel.let(::stripCampusName).takeIf(String::isNotBlank)
      val formattedKwh = savedElectricity.summaryValue.takeIf { it.isNotBlank() }?.let(::formatElectricityKwh)
      val yuanEstimate = savedElectricity.summaryValue.takeIf { it.isNotBlank() }?.let(::estimateElectricityYuanLabel)
      val cleanDetails = remember(savedElectricity.details) {
        savedElectricity.details.entries.mapNotNull { (k, v) ->
          val cleaned = if (k.contains("电量") || k.contains("剩余")) formatElectricityKwh(v) else stripCampusName(v)
          if (cleaned.isBlank()) null else k to cleaned
        }
      }

      // Main Mochi grouped section for dorm electricity readout + room details
      TguMochiListSection(
        header = "宿舍电费",
        footer = savedElectricity.tipInfo?.takeIf { it.isNotBlank() },
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              if (cleanRoomHeader != null) {
                Text(
                  text = cleanRoomHeader,
                  style = MochiTheme.textStyles.subhead,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = mochiPressIndication(shape = MochiTheme.shapes.small),
                    enabled = !picker.isLoading,
                    onClick = onStartPicker,
                  ),
                )
              }
              if (formattedKwh != null) {
                Text(
                  text = formattedKwh,
                  style = MochiTheme.textStyles.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                  ),
                  color = MochiTheme.colorScheme.onSurface,
                  maxLines = 1,
                )
              }
              if (!yuanEstimate.isNullOrBlank()) {
                Text(
                  text = yuanEstimate,
                  style = MochiTheme.textStyles.footnote,
                  color = MochiTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              MochiIconButton(
                onClick = onRefreshSaved,
                enabled = !picker.isLoading,
                size = MochiButtonDefaults.IconSizeSmall,
                style = MochiButtonStyle.Text,
              ) {
                if (picker.isLoading) {
                  MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
                } else {
                  TguIcon(name = TguIconNames.REFRESH, contentDescription = "刷新电量", size = 18.dp)
                }
              }
              TguMochiIconDropdown(
                expanded = showMoreMenu,
                onExpandedChange = { showMoreMenu = it },
                items = menuItems,
                onItemClick = { idx ->
                  showMoreMenu = false
                  menuItems.getOrNull(idx)?.onClick?.invoke()
                },
                size = MochiButtonDefaults.IconSizeSmall,
              ) {
                TguIcon(name = TguIconNames.MORE, contentDescription = "更多电费选项", size = 18.dp)
              }
            }
          }
        }

        cleanDetails.forEach { (k, v) ->
          TguMochiListRow(
            title = k,
            value = v,
          )
        }
      }

      TguMochiExpandable(
        visible = showSuccessBanner,
        label = "electricity_pay_success",
      ) {
        val semantic = MochiTheme.tguSemanticColors
        MochiSurface(
          shape = MochiRoundedRectangle(18.dp),
          color = semantic.successContainer,
          contentColor = semantic.onSuccessContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TguIcon(
              name = TguIconNames.CHECK_CIRCLE,
              contentDescription = null,
              tint = semantic.onSuccessContainer,
              size = 20.dp,
              modifier = Modifier.tguMochiBounce(trigger = payFlow.lastSuccessAtMs),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = payFlow.lastSuccessTitle.orEmpty(),
                style = MochiTheme.textStyles.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = semantic.onSuccessContainer,
              )
              payFlow.lastSuccessDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                  text = detail,
                  style = MochiTheme.textStyles.labelSmall,
                  color = semantic.onSuccessContainer.copy(alpha = 0.85f),
                )
              }
            }
            MochiIconButton(
              onClick = { dismissedSuccessAtMs = payFlow.lastSuccessAtMs },
              size = MochiButtonDefaults.IconSizeSmall,
              style = MochiButtonStyle.Text,
            ) {
              TguIcon(
                name = TguIconNames.CLOSE,
                contentDescription = "关闭提示",
                tint = semantic.onSuccessContainer,
                size = 16.dp,
              )
            }
          }
        }
      }

      val isBridgeWaiting = payFlow.stage == ElectricityPayStage.PREPARING_BRIDGE ||
        payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN ||
        payFlow.stage == ElectricityPayStage.CHECKING_ARRIVAL
      if (isBridgeWaiting) {
        TguMochiListCard(showDividers = false) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (payFlow.amountYuan.isNotBlank()) "支付宝充值 ¥${payFlow.amountYuan}" else "等待支付宝充值到账",
                style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MochiTheme.colorScheme.onSurface,
              )
              if (payFlow.stage == ElectricityPayStage.PREPARING_BRIDGE ||
                payFlow.stage == ElectricityPayStage.CHECKING_ARRIVAL
              ) {
                MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
              }
            }
            Text(
              text = "充值前 ${MoneyFen(payFlow.baselineSpendableFen).formatYuan()} · 当前 ${MoneyFen(payFlow.latestSpendableFen).formatYuan()}（含过渡）",
              style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"),
              color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            payFlow.statusHint?.takeIf { it.isNotBlank() }?.let { hint ->
              Text(
                text = hint,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurface,
              )
            }
            payFlow.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
              Text(
                text = err,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.error,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              MochiButton(
                onClick = onCheckAlipayBridgeArrival,
                enabled = payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("检测到账", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
              }
              MochiButton(
                onClick = onOpenAlipayCardRecharge,
                enabled = payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN,
                style = MochiButtonStyle.Tonal,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("再开支付宝", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
              }
              MochiButton(
                onClick = onCancelPayFlow,
                style = MochiButtonStyle.Text,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
              ) {
                Text("取消")
              }
            }
            if (payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN) {
              MochiButton(
                onClick = { showDirectCardDialog = true },
                style = MochiButtonStyle.Tonal,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("未识别到账？手动输入金额继续支付")
              }
            }
          }
        }
      } else {
        MochiButtonGroup(modifier = Modifier.fillMaxWidth()) {
          MochiButton(
            onClick = onStartQuickAlipayBridge,
            enabled = !picker.isLoading && !isRechargePreparing,
            modifier = Modifier.weight(1.1f),
          ) {
            Text("支付宝一键充", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
          }
          MochiButton(
            onClick = { showDirectCardDialog = true },
            enabled = !picker.isLoading && !isRechargePreparing,
            style = MochiButtonStyle.Tonal,
            modifier = Modifier.weight(1f),
          ) {
            if (isRechargePreparing) {
              MochiProgressRing(progress = null, size = 16.dp, strokeWidth = 2.dp)
            } else {
              Text("卡余额直扣", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }

      // Room Electricity Trend & Burn-Rate Prediction (Room daily snapshots)
      val currentRoomKey = remember(savedElectricity.selectedParams, savedElectricity.roomLabel) {
        buildElectricityRoomKey(savedElectricity.selectedParams, savedElectricity.roomLabel)
      }
      var trendWindowIndex by remember { mutableIntStateOf(0) } // 0 = 14天, 1 = 30天
      val trendWindowDays = if (trendWindowIndex == 0) 14 else 30
      val roomSnapshots = remember(electricitySnapshots, currentRoomKey) {
        electricitySnapshots.filter { it.roomKey == currentRoomKey }
      }
      val usageAnalysis = remember(roomSnapshots, trendWindowDays) {
        ElectricityUsageAnalyzer.analyze(roomSnapshots, windowDays = trendWindowDays)
      }
      if (usageAnalysis.hasTrendData) {
        val burnMeta = buildList {
          usageAnalysis.avgDailyConsumptionKwh?.let { add("日均约 ${"%.1f".format(it)} 度") }
          usageAnalysis.estimatedRemainingDays?.let { add("预计可用约 ${it} 天") }
        }.joinToString(" · ").ifBlank { null }

        TguMochiListSection(
          header = "电量趋势",
          footer = burnMeta,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            MochiSegmentedControl(
              selectedIndex = trendWindowIndex,
              onSelect = { trendWindowIndex = it },
              items = persistentListOf("近 14 天", "近 30 天"),
              modifier = Modifier.fillMaxWidth(),
            )
            val trendPoints = remember(usageAnalysis.points) {
              usageAnalysis.points.map { snap ->
                val shortDay = snap.dayKey.takeLast(5).replace('-', '/')
                MochiChartPoint(label = shortDay, value = snap.remainingKwh.toFloat())
              }.toImmutableList()
            }
            TguMochiLineChart(
              points = trendPoints,
              color = MochiTheme.colorScheme.primary,
              includeZero = false,
              valueFormatter = { "${"%.1f".format(it)} 度" },
              modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
            )
          }
        }
      }

      if (isDiagRunning) {
        Row(
          modifier = Modifier.padding(horizontal = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiProgressRing(progress = null, size = 14.dp, strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "正在脱敏诊断卡账户协议（不扣款并自动撤单）…",
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      TguMochiEmptyState(
        title = "尚未绑定宿舍房间",
        message = "选择宿舍楼与房间后即可查询实时剩余电量与用电趋势。",
        iconName = TguIconNames.ELECTRICITY,
        actionLabel = "选择宿舍房间查询电费",
        onAction = onStartPicker,
      )
    }

    if (!picker.tipInfo.isNullOrBlank()) {
      Text(
        text = picker.tipInfo,
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
      )
    }

    if (!picker.errorMessage.isNullOrBlank()) {
      Text(
        text = picker.errorMessage,
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 4.dp),
      )
    }
  }

  if (showDirectCardDialog && savedElectricity != null) {
    DirectCardElectricityDialog(
      savedElectricity = savedElectricity,
      wallet = wallet,
      rechargeAmountDraft = rechargeAmountDraft,
      onAmountDraftChange = { rechargeAmountDraft = it },
      isBiometricCardPinEnabled = isBiometricCardPinEnabled,
      biometricSupported = biometricSupported,
      isRechargePreparing = isRechargePreparing,
      onDismiss = { showDirectCardDialog = false },
      onStartDirectCardPay = onStartDirectCardPay,
      onRechargeElectricity = onRechargeElectricity,
    )
  }

  val showPinDialog = payFlow.stage == ElectricityPayStage.READY_FOR_PIN ||
    payFlow.stage == ElectricityPayStage.SUBMITTING_PIN
  if (showPinDialog) {
    NativeElectricityPinDialog(
      payFlow = payFlow,
      isBiometricCardPinEnabled = isBiometricCardPinEnabled,
      biometricSupported = biometricSupported,
      onUpdateReadyPayAmount = onUpdateReadyPayAmount,
      onConsumeBiometricPromptPending = onConsumeBiometricPromptPending,
      onSubmitBiometricPay = onSubmitBiometricPay,
      onReportBiometricError = onReportBiometricError,
      onSubmitNativePin = onSubmitNativePin,
      onCancelPayFlow = onCancelPayFlow,
      onRechargeElectricity = onRechargeElectricity,
    )
  }

  if (!diagReport.isNullOrBlank()) {
    ElectricityDiagReportDialog(
      diagReport = diagReport,
      onDismiss = onDismissDiagReport,
    )
  }
}
