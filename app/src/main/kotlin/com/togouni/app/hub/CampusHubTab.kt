package com.togouni.app.hub

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.core.designsystem.components.TguBentoCard
import com.togouni.core.designsystem.components.TguLayoutMode
import com.togouni.core.designsystem.components.TguStatusPill
import com.togouni.core.designsystem.motion.tguBounceClick
import com.togouni.core.designsystem.motion.tguStaggeredReveal
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.formatElectricityKwh

private data class ServiceCardSummary(
  val primaryMetric: String,
  val secondaryMetric: String,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CampusHubTab(
  state: TguHubUiState,
  columns: Int,
  contentPadding: PaddingValues,
  onConnectorClick: (CampusConnectorDescriptor) -> Unit,
  onOpenPayCode: () -> Unit = {},
  onQuickScanUjing: () -> Unit = {},
  onTriggerJwxsSync: () -> Unit = {},
  onOpenDiagnostics: () -> Unit = {},
) {
  val view = LocalView.current
  var hasPlayedReveal by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) { hasPlayedReveal = true }
  val revealEnabled = !hasPlayedReveal
  val healthById = remember(state.connectorHealth) { state.connectorHealth.associateBy { it.id } }
  val descById = remember(state.descriptors) { state.descriptors.associateBy { it.id } }
  val cardPadding = if (state.layoutMode == TguLayoutMode.COMPACT_GRID) 14.dp else 16.dp
  val semantic = MaterialTheme.tguSemanticColors

  val activeCoreIds = listOf(
    CampusConnectorId.JWXS,
    CampusConnectorId.WXYKT,
    CampusConnectorId.UJING,
    CampusConnectorId.CHAOXING,
  )
  val connectedCount = activeCoreIds.count { healthById[it]?.status == ConnectorStatus.HEALTHY }
  val warningCount = activeCoreIds.count {
    val st = healthById[it]?.status
    st == ConnectorStatus.SESSION_EXPIRED || st == ConnectorStatus.DEGRADED || st == ConnectorStatus.ERROR
  }

  val academicGroup = listOfNotNull(
    descById[CampusConnectorId.JWXS],
    descById[CampusConnectorId.CHAOXING],
  )
  val lifeGroup = listOfNotNull(
    descById[CampusConnectorId.WXYKT],
    descById[CampusConnectorId.UJING],
  )
  val parcelDesc = descById[CampusConnectorId.PARCEL]

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Expressive Bento 2.0 Hero KPI Card + Symmetric 2-Button Primary Action Row
    item(key = "campus_status_ribbon") {
      TguBentoCard(
        modifier = Modifier.tguStaggeredReveal(index = 0, enabled = revealEnabled),
        contentPadding = 18.dp,
        onClick = onOpenDiagnostics,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "校园服务工作台",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
              Text(
                text = "$connectedCount",
                style = MaterialTheme.typography.displayMedium.copy(
                  fontWeight = FontWeight.ExtraBold,
                  letterSpacing = (-1).sp,
                ),
                color = if (connectedCount > 0) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.onSurface
                },
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "/4 核心服务在线",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            TguStatusPill(
              label = when {
                warningCount > 0 -> "$warningCount 项待体检"
                connectedCount == 4 -> "全部就绪"
                connectedCount > 0 -> "点击体检"
                else -> "待登录接入"
              },
              dotColor = when {
                warningCount > 0 -> semantic.warning
                connectedCount > 0 -> semantic.success
                else -> MaterialTheme.colorScheme.primary
              },
            )
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier
                .clip(CircleShape)
                .tguBounceClick(pressedScale = 0.93f) {
                  view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                  onTriggerJwxsSync()
                },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Refresh,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = "同步教务",
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                  maxLines = 1,
                  softWrap = false,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onOpenPayCode()
            },
            modifier = Modifier.weight(1.1f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "校园码",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
          }
          FilledTonalButton(
            onClick = {
              view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
              onQuickScanUjing()
            },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
          ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "扫 U 净",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
          }
        }
      }
    }

    // 2. Academic & Study Group
    if (academicGroup.isNotEmpty()) {
      item(key = "campus_group_academic") {
        Box(modifier = Modifier.tguStaggeredReveal(index = 1, enabled = revealEnabled)) {
          ServiceGroupSection(
            title = "学业与教务",
            descriptors = academicGroup,
            columns = columns,
            cardPadding = cardPadding,
            state = state,
            healthById = healthById,
            onConnectorClick = onConnectorClick,
          )
        }
      }
    }

    // 3. Campus Life & Spending Group
    if (lifeGroup.isNotEmpty()) {
      item(key = "campus_group_life") {
        Box(modifier = Modifier.tguStaggeredReveal(index = 2, enabled = revealEnabled)) {
          ServiceGroupSection(
            title = "校园生活与消费",
            descriptors = lifeGroup,
            columns = columns,
            cardPadding = cardPadding,
            state = state,
            healthById = healthById,
            onConnectorClick = onConnectorClick,
          )
        }
      }
    }

    // 4. Parcel Hub (V2.0 Bento 2.0 Ticket-Style Entry Card)
    if (parcelDesc != null) {
      item(key = "campus_group_tools") {
        val pendingPickups = remember(state.parcelPickupItems) {
          state.parcelPickupItems.filter { it.status == ParcelPickupStatus.PENDING }
        }
        val activeWaybillCount = remember(state.parcelWaybills) {
          state.parcelWaybills.count { !it.isArchived }
        }
        val firstPending = pendingPickups.firstOrNull()
        val parcelPrimary = when {
          pendingPickups.isNotEmpty() -> "${pendingPickups.size} 件待取 · ${firstPending?.pickupCode.orEmpty()}"
          activeWaybillCount > 0 -> "$activeWaybillCount 个在途运单"
          else -> "本机取件码看板已就绪"
        }
        val parcelSubtitle = when {
          firstPending != null -> "${firstPending.stationName} · 淘宝/菜鸟 · 拼多多身份码"
          else -> "淘宝/菜鸟 · 拼多多官方身份码 · 运单追踪"
        }
        val parcelPillLabel = when {
          pendingPickups.isNotEmpty() -> "${pendingPickups.size} 件待取"
          activeWaybillCount > 0 -> "$activeWaybillCount 运单"
          else -> "已就绪"
        }
        val accentColor = if (pendingPickups.isNotEmpty()) {
          MaterialTheme.colorScheme.tertiary
        } else {
          MaterialTheme.colorScheme.primary
        }

        Column(
          modifier = Modifier.tguStaggeredReveal(index = 3, enabled = revealEnabled),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "快递与效率工具",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TguBentoCard(
            contentPadding = cardPadding,
            onClick = { onConnectorClick(parcelDesc) },
          ) {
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
                  .background(accentColor),
              )
              Spacer(modifier = Modifier.width(12.dp))
              Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.14f),
                contentColor = accentColor,
                modifier = Modifier.size(36.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.Inventory2,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
              Spacer(modifier = Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = parcelDesc.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  TguStatusPill(
                    label = parcelPillLabel,
                    dotColor = if (pendingPickups.isNotEmpty()) semantic.warning else semantic.success,
                  )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  text = parcelPrimary,
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = accentColor,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = parcelSubtitle,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(modifier = Modifier.width(4.dp))
              Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ServiceGroupSection(
  title: String,
  descriptors: List<CampusConnectorDescriptor>,
  columns: Int,
  cardPadding: Dp,
  state: TguHubUiState,
  healthById: Map<CampusConnectorId, ConnectorHealth>,
  onConnectorClick: (CampusConnectorDescriptor) -> Unit,
) {
  val effectiveCols = columns.coerceIn(1, 2)
  val rows = descriptors.chunked(effectiveCols)
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    rows.forEach { rowItems ->
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        rowItems.forEach { desc ->
          val status = healthById[desc.id]?.status ?: ConnectorStatus.NOT_CONFIGURED
          val summary = resolveServiceSummary(desc.id, state)
          val icon = connectorIcon(desc.id)
          val accent = connectorAccentColor(desc.id)
          TguBentoCard(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight(),
            contentPadding = cardPadding,
            onClick = { onConnectorClick(desc) },
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.14f),
                contentColor = accent,
                modifier = Modifier.size(34.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                  )
                }
              }
              TguStatusPill(
                label = campusServiceStatusLabel(status),
                dotColor = statusColor(status),
              )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = desc.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = summary.primaryMetric,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
              color = accent,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = summary.secondaryMetric,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        repeat(effectiveCols - rowItems.size) {
          Spacer(modifier = Modifier.weight(1f))
        }
      }
    }
  }
}

private fun connectorIcon(id: CampusConnectorId): ImageVector = when (id) {
  CampusConnectorId.JWXS -> Icons.Rounded.School
  CampusConnectorId.WXYKT -> Icons.Rounded.AccountBalanceWallet
  CampusConnectorId.UJING -> Icons.Rounded.LocalLaundryService
  CampusConnectorId.CHAOXING -> Icons.AutoMirrored.Rounded.MenuBook
  CampusConnectorId.PARCEL -> Icons.Rounded.Inventory2
}

@Composable
private fun connectorAccentColor(id: CampusConnectorId): Color = when (id) {
  CampusConnectorId.JWXS -> MaterialTheme.colorScheme.primary
  CampusConnectorId.CHAOXING -> MaterialTheme.colorScheme.secondary
  CampusConnectorId.WXYKT -> MaterialTheme.colorScheme.tertiary
  CampusConnectorId.UJING -> MaterialTheme.colorScheme.primary
  CampusConnectorId.PARCEL -> MaterialTheme.colorScheme.tertiary
}

private fun resolveServiceSummary(
  id: CampusConnectorId,
  state: TguHubUiState,
): ServiceCardSummary = when (id) {
  CampusConnectorId.JWXS -> {
    val primary = state.gpaSummary?.let { "GPA ${"%.2f".format(it.gpa)} · 第 ${state.currentWeek} 周" }
      ?: "第 ${state.currentWeek} / ${state.totalWeeks} 周"
    val secondary = when {
      state.jwxsAcademic.grades.isNotEmpty() ->
        "${state.jwxsAcademic.grades.size} 门成绩 · ${state.savedJwxsExams.size} 场考试"
      state.savedJwxsExams.isNotEmpty() -> "${state.savedJwxsExams.size} 场考试已缓存"
      state.courses.isNotEmpty() -> "已同步 ${state.courses.size} 节课程 · 成绩/方案/教室"
      else -> "成绩走势 · 培养方案 · 空教室"
    }
    ServiceCardSummary(primary, secondary)
  }
  CampusConnectorId.CHAOXING -> {
    val pending = state.chaoxingTodos.count { it.isPending }
    val signIn = state.chaoxingNotices.count { it.isSignInRelated }
    val primary = if (state.isChaoxingAuthenticated) "$pending 项待交 DDL" else "未绑定账号"
    val secondary = when {
      !state.isChaoxingAuthenticated -> "支持账号与网页统一认证登录"
      signIn > 0 -> "$signIn 条签到相关通知 · ${state.chaoxingNotices.size} 条通知"
      else -> "已同步 ${state.chaoxingCourses.size} 门课程"
    }
    ServiceCardSummary(primary, secondary)
  }
  CampusConnectorId.WXYKT -> {
    val primary = state.wallet?.totalAssets?.formatYuan() ?: if (state.isWxyktAuthenticated) "待刷新余额" else "未绑定一卡通"
    val elec = state.savedElectricity?.summaryValue?.let(::formatElectricityKwh).orEmpty()
    val secondary = when {
      elec.isNotBlank() -> "宿舍剩余 $elec"
      state.transactions.isNotEmpty() -> "含 ${state.transactions.size} 条流水与图表"
      else -> "付款码 · 电费直扣 · 消费分析"
    }
    ServiceCardSummary(primary, secondary)
  }
  CampusConnectorId.UJING -> {
    val primary = state.ujingBalance?.totalBalance?.formatYuan()
      ?: if (state.ujingHub.isAuthenticated) "已登录 U 净" else "未登录 U 净"
    val active = state.activeUjingSession
    val watchCount = state.ujingTrackedMachines.count {
      it.active && it.trackMode == UjingTrackMode.IDLE_WATCH
    }
    val secondary = when {
      active != null -> {
        val remain = active.remainingMinutesAt(System.currentTimeMillis())
        if (remain > 0) "运行中 · 约剩 $remain 分钟" else "洗涤已到时 · 请及时取衣"
      }
      watchCount > 0 -> "空闲盯梢中（$watchCount 台）"
      state.ujingPreferredStoreName.isNotBlank() -> state.ujingPreferredStoreName
      else -> "洗烘雷达 · 饮水 · 洗浴 · 吹风 · 统计"
    }
    ServiceCardSummary(primary, secondary)
  }
  CampusConnectorId.PARCEL -> {
    val pending = state.parcelPickupItems.count { it.status == ParcelPickupStatus.PENDING }
    val primary = if (pending > 0) "$pending 件待取" else "暂无待取"
    ServiceCardSummary(primary, "取件码看板 · 淘宝/菜鸟 · 拼多多身份码")
  }
}

private fun campusServiceStatusLabel(status: ConnectorStatus): String = when (status) {
  ConnectorStatus.HEALTHY -> "已连接"
  ConnectorStatus.NOT_CONFIGURED -> "未登录"
  ConnectorStatus.SESSION_EXPIRED -> "需重登"
  ConnectorStatus.DEGRADED -> "部分受限"
  ConnectorStatus.ERROR -> "连接异常"
}
