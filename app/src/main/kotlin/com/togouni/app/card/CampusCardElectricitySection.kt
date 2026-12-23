package com.togouni.app.card

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.togouni.core.designsystem.charts.TguChartPoint
import com.togouni.core.designsystem.charts.TguLineTrendChart
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.TguMotion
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
import kotlinx.coroutines.delay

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

  TguBentoCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
          contentColor = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(32.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
          }
        }
        Text("宿舍电费", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
      }
      if (picker.isEditing) {
        TextButton(onClick = onCancelPicker) { Text("取消") }
      } else if (savedElectricity != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onRefreshSaved,
            enabled = !picker.isLoading,
            modifier = Modifier.size(44.dp),
          ) {
            if (picker.isLoading) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = "刷新电量", modifier = Modifier.size(19.dp))
            }
          }
          Box {
            IconButton(
              onClick = { showMoreMenu = true },
              modifier = Modifier.size(44.dp),
            ) {
              Icon(Icons.Rounded.MoreVert, contentDescription = "更多电费选项", modifier = Modifier.size(19.dp))
            }
            DropdownMenu(
              expanded = showMoreMenu,
              onDismissRequest = { showMoreMenu = false },
            ) {
              DropdownMenuItem(
                text = { Text("切换宿舍房间") },
                leadingIcon = { Icon(Icons.Rounded.HomeWork, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                  showMoreMenu = false
                  onStartPicker()
                },
              )
              DropdownMenuItem(
                text = { Text("官方网页电费页") },
                leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                  showMoreMenu = false
                  onOpenWebCharge()
                },
              )
              DropdownMenuItem(
                text = { Text("去微信缴费") },
                leadingIcon = { Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                  showMoreMenu = false
                  onOpenWeChat()
                },
              )
              if (isBiometricCardPinEnabled && biometricSupported) {
                DropdownMenuItem(
                  text = { Text("关闭指纹/面容快捷支付") },
                  leadingIcon = { Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp)) },
                  onClick = {
                    showMoreMenu = false
                    onDisableBiometricCardPin()
                  },
                )
              }
              if (developerModeEnabled) {
                DropdownMenuItem(
                  text = { Text(if (isDiagRunning) "正在诊断协议…" else "卡账户协议诊断") },
                  leadingIcon = { Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp)) },
                  enabled = !isDiagRunning && !isRechargePreparing,
                  onClick = {
                    showMoreMenu = false
                    onDiagnoseCardPay()
                  },
                )
              }
            }
          }
        }
      }
    }

    if (picker.isEditing) {
      Spacer(modifier = Modifier.height(8.dp))
      val visibleLevels = picker.levels.filter { it.level !in picker.hiddenLevels }
      val selectedTrail = visibleLevels.filter { !picker.selectedValues[it.code].isNullOrBlank() }
      val activeLevel = visibleLevels.firstOrNull { picker.selectedValues[it.code].isNullOrBlank() }
        ?: visibleLevels.lastOrNull()

      if (picker.isLoading && visibleLevels.isEmpty()) {
        Row(
          modifier = Modifier.padding(vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "正在加载楼栋列表…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FilledTonalButton(onClick = onStartPicker) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("重试")
          }
        }
      } else {
        if (selectedTrail.isNotEmpty()) {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
          ) {
            selectedTrail.forEachIndexed { idx, lvl ->
              if (idx > 0) {
                Icon(
                  imageVector = Icons.Rounded.ChevronRight,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(15.dp),
                )
              }
              val labelText = picker.selectedLabels[lvl.code] ?: picker.selectedValues[lvl.code].orEmpty()
              Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                  .clip(RoundedCornerShape(50))
                  .clickable(enabled = !picker.isLoading) { onRewindLevel(lvl.level) },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = cleanCampusPrefix(labelText),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                  )
                  Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "重选${lvl.name}",
                    tint = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.size(13.dp),
                  )
                }
              }
            }
          }
          Spacer(modifier = Modifier.height(10.dp))
        }

        if (activeLevel != null) {
          val options = picker.optionsByLevel[activeLevel.level].orEmpty()
          Text(
            text = "选择${activeLevel.name}",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(6.dp))

          if (picker.isLoading) {
            Row(
              modifier = Modifier.padding(vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = if (picker.isFinalQuerying) "正在查询宿舍电费…" else "正在加载${activeLevel.name}…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          } else if (options.isNotEmpty()) {
            var filterQuery by remember(activeLevel.code, options) { mutableStateOf("") }
            if (options.size > 6) {
              OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("搜索${activeLevel.name}（共 ${options.size} 项）") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = if (filterQuery.isNotEmpty()) {
                  {
                    IconButton(onClick = { filterQuery = "" }, modifier = Modifier.size(28.dp)) {
                      Icon(Icons.Rounded.Close, contentDescription = "清空搜索", modifier = Modifier.size(16.dp))
                    }
                  }
                } else {
                  null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
              )
            } else {
              val optionPairs = remember(filtered) { filtered.chunked(2) }
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                      Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                          MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                          MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                        },
                        contentColor = if (isSelected) {
                          MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                          MaterialTheme.colorScheme.onSurface
                        },
                        border = if (isSelected) {
                          BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                        } else {
                          null
                        },
                        modifier = Modifier
                          .weight(1f)
                          .clip(RoundedCornerShape(12.dp))
                          .clickable { onSelectOption(activeLevel, opt) },
                      ) {
                        Text(
                          text = stripCampusName(opt.name).ifBlank { opt.name },
                          style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                          ),
                          color = if (isSelected) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                          } else {
                            MaterialTheme.colorScheme.onSurface
                          },
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                          modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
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
              OutlinedTextField(
                value = manualText,
                onValueChange = { manualText = it },
                label = { Text("输入${activeLevel.name}") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
              )
              Button(
                onClick = { onSubmitManualInput(activeLevel, manualText) },
                enabled = manualText.isNotBlank(),
              ) {
                Text(if (isFinalLevel) "查询" else "下一步")
              }
            }
          }
        }
      }
    } else if (savedElectricity != null) {
      val cleanRoomHeader = savedElectricity.roomLabel.let(::stripCampusName).takeIf(String::isNotBlank)
      if (cleanRoomHeader != null) {
        Spacer(modifier = Modifier.height(6.dp))
        TguStatusPill(
          label = cleanRoomHeader,
          dotColor = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(enabled = !picker.isLoading) { onStartPicker() },
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
      if (savedElectricity.summaryValue.isNotBlank()) {
        val formattedKwh = formatElectricityKwh(savedElectricity.summaryValue)
        val yuanEstimate = estimateElectricityYuanLabel(savedElectricity.summaryValue)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier = Modifier
              .width(4.dp)
              .fillMaxHeight()
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.tertiary),
          )
          Spacer(modifier = Modifier.width(12.dp))
          Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = formattedKwh,
              style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
              color = MaterialTheme.colorScheme.tertiary,
              maxLines = 1,
            )
            if (!yuanEstimate.isNullOrBlank()) {
              Text(
                text = yuanEstimate,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
      val cleanDetails = remember(savedElectricity.details) {
        savedElectricity.details.entries.mapNotNull { (k, v) ->
          val cleaned = if (k.contains("电量") || k.contains("剩余")) formatElectricityKwh(v) else stripCampusName(v)
          if (cleaned.isBlank()) null else k to cleaned
        }
      }
      if (cleanDetails.isNotEmpty()) {
        Spacer(modifier = Modifier.height(6.dp))
        cleanDetails.forEach { (k, v) ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = k,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(0.38f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
              text = v,
              style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
              modifier = Modifier.weight(0.62f),
              textAlign = TextAlign.End,
            )
          }
        }
      }
      savedElectricity.tipInfo?.takeIf { it.isNotBlank() }?.let { tip ->
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = tip,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      // V1.5 Dorm Electricity Trend & Burn-Rate Prediction (local Room daily snapshots)
      val currentRoomKey = remember(savedElectricity.selectedParams, savedElectricity.roomLabel) {
        buildElectricityRoomKey(savedElectricity.selectedParams, savedElectricity.roomLabel)
      }
      var trendWindowDays by remember { mutableIntStateOf(14) }
      val roomSnapshots = remember(electricitySnapshots, currentRoomKey) {
        electricitySnapshots.filter { it.roomKey == currentRoomKey }
      }
      val usageAnalysis = remember(roomSnapshots, trendWindowDays) {
        ElectricityUsageAnalyzer.analyze(roomSnapshots, windowDays = trendWindowDays)
      }
      if (usageAnalysis.hasTrendData) {
        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "电量趋势曲线",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            val burnMeta = buildList {
              usageAnalysis.avgDailyConsumptionKwh?.let { add("日均约 ${"%.1f".format(it)} 度") }
              usageAnalysis.estimatedRemainingDays?.let { add("预计可用约 ${it} 天") }
            }.joinToString(" · ")
            if (burnMeta.isNotBlank()) {
              Text(
                text = burnMeta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
          }
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
          ) {
            Row(
              modifier = Modifier.padding(3.dp),
              horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              listOf(14 to "14天", 30 to "30天").forEach { (days, label) ->
                val selected = trendWindowDays == days
                Surface(
                  shape = RoundedCornerShape(11.dp),
                  color = if (selected) MaterialTheme.colorScheme.tertiaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                  contentColor = if (selected) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { trendWindowDays = days },
                ) {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                  )
                }
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val trendPoints = remember(usageAnalysis.points) {
          usageAnalysis.points.map { snap ->
            val shortDay = snap.dayKey.takeLast(5).replace('-', '/')
            TguChartPoint(
              label = shortDay,
              value = snap.remainingKwh.toFloat(),
              valueText = "${"%.1f".format(snap.remainingKwh)} 度",
            )
          }
        }
        TguLineTrendChart(
          points = trendPoints,
          chartHeight = 112.dp,
          lineColor = MaterialTheme.colorScheme.tertiary,
          includeZero = false,
          valueFormatter = { "${"%.1f".format(it)} 度" },
        )
      }
      AnimatedVisibility(
        visible = showSuccessBanner,
        enter = TguMotion.expandableEnter(),
        exit = TguMotion.expandableExit(),
      ) {
        Column {
          Spacer(modifier = Modifier.height(10.dp))
          val semantic = MaterialTheme.tguSemanticColors
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = semantic.successContainer,
            contentColor = semantic.onSuccessContainer,
            border = BorderStroke(1.dp, semantic.success.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = semantic.onSuccessContainer,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = payFlow.lastSuccessTitle.orEmpty(),
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                  color = semantic.onSuccessContainer,
                )
                payFlow.lastSuccessDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                  Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              IconButton(
                onClick = { dismissedSuccessAtMs = payFlow.lastSuccessAtMs },
                modifier = Modifier.size(28.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "关闭提示",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }
        }
      }
      Spacer(modifier = Modifier.height(12.dp))
      val isBridgeWaiting = payFlow.stage == ElectricityPayStage.PREPARING_BRIDGE ||
        payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN ||
        payFlow.stage == ElectricityPayStage.CHECKING_ARRIVAL
      if (isBridgeWaiting) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
          contentColor = MaterialTheme.colorScheme.onSurface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (payFlow.amountYuan.isNotBlank()) "支付宝充值 · ¥${payFlow.amountYuan}" else "等待支付宝充值到账",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (payFlow.stage == ElectricityPayStage.PREPARING_BRIDGE ||
                payFlow.stage == ElectricityPayStage.CHECKING_ARRIVAL
              ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              }
            }
            Text(
              text = "充值前 ${MoneyFen(payFlow.baselineSpendableFen).formatYuan()} · 当前 ${MoneyFen(payFlow.latestSpendableFen).formatYuan()}（含过渡）",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            payFlow.statusHint?.takeIf { it.isNotBlank() }?.let { hint ->
              Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            payFlow.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = onCheckAlipayBridgeArrival,
                enabled = payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("检测到账", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
              }
              FilledTonalButton(
                onClick = onOpenAlipayCardRecharge,
                enabled = payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("再开支付宝", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
              }
              TextButton(
                onClick = onCancelPayFlow,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
              ) {
                Text("取消")
              }
            }
            if (payFlow.stage == ElectricityPayStage.WAITING_ALIPAY_RETURN) {
              OutlinedButton(
                onClick = { showDirectCardDialog = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("未识别到账？手动输入金额继续支付")
              }
            }
          }
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = onStartQuickAlipayBridge,
            enabled = !picker.isLoading && !isRechargePreparing,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.weight(1.15f),
          ) {
            Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("支付宝一键充", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
          }
          FilledTonalButton(
            onClick = { showDirectCardDialog = true },
            enabled = !picker.isLoading && !isRechargePreparing,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f),
          ) {
            if (isRechargePreparing) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Icon(
                imageVector = if (isBiometricCardPinEnabled && biometricSupported) {
                  Icons.Rounded.Fingerprint
                } else {
                  Icons.Rounded.CreditCard
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("卡余额直扣", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
      if (isDiagRunning) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "正在脱敏诊断卡账户协议（不扣款 · 自动撤单）…",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      Spacer(modifier = Modifier.height(8.dp))
      Button(
        onClick = onStartPicker,
        enabled = !picker.isLoading,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(Icons.Rounded.HomeWork, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("选择宿舍房间查询电费")
      }
    }

    if (!picker.tipInfo.isNullOrBlank()) {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = picker.tipInfo,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (!picker.errorMessage.isNullOrBlank()) {
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = picker.errorMessage,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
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
