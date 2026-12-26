package com.togouni.app.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.togouni.core.designsystem.components.ShieldHealthState
import com.togouni.core.designsystem.components.TguMochiListRow
import com.togouni.core.designsystem.components.TguMochiListSection
import com.togouni.core.designsystem.components.TguMochiStatusChip
import com.togouni.core.designsystem.components.TguMochiTone
import com.togouni.core.designsystem.components.TguTabReselectHandler
import com.togouni.core.designsystem.icons.TguIcon
import com.togouni.core.designsystem.icons.TguIconNames
import com.togouni.core.model.CampusConnectorDescriptor
import com.togouni.core.model.CampusConnectorId
import com.togouni.core.model.ConnectorHealth
import com.togouni.core.model.ConnectorStatus
import com.togouni.core.model.ParcelPickupStatus
import com.togouni.core.model.UjingTrackMode
import com.togouni.core.model.formatElectricityKwh
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.MochiTheme

private data class ServiceDirectorySummary(
  val value: String,
  val subtitle: String,
)

/**
 * Pure Mochi-native Campus Services directory tab.
 * Uses restrained monochrome leading symbols (aligned with TodayTab), complementary quick actions,
 * and semantic status chips reserved strictly for active timers or connection alerts.
 */
@Composable
fun CampusHubTab(
  state: TguHubUiState,
  columns: Int,
  contentPadding: PaddingValues,
  onConnectorClick: (CampusConnectorDescriptor) -> Unit,
  onOpenPayCode: () -> Unit = {},
  onOpenAuthCode: () -> Unit = {},
  onQuickScanUjing: () -> Unit = {},
  onTriggerJwxsSync: () -> Unit = {},
  onOpenDiagnostics: () -> Unit = {},
) {
  val listState = rememberLazyListState()
  TguTabReselectHandler { listState.animateScrollToItem(0) }
  val colors = MochiTheme.colorScheme
  val healthById = remember(state.connectorHealth) { state.connectorHealth.associateBy { it.id } }
  val studyDescriptors = remember(state.descriptors) {
    state.descriptors.filter {
      it.id == CampusConnectorId.JWXS || it.id == CampusConnectorId.CHAOXING
    }
  }
  val lifeDescriptors = remember(state.descriptors) {
    state.descriptors.filter {
      it.id == CampusConnectorId.WXYKT ||
        it.id == CampusConnectorId.UJING ||
        it.id == CampusConnectorId.PARCEL
    }
  }

  val connectedCount = remember(state.connectorHealth) {
    state.connectorHealth.count { it.status == ConnectorStatus.HEALTHY }
  }
  val healthLabel = when (state.shieldState) {
    ShieldHealthState.OK -> "全部正常"
    ShieldHealthState.WARNING -> "待重登"
    ShieldHealthState.ERROR -> "存在异常"
  }
  val healthChipTone = when (state.shieldState) {
    ShieldHealthState.OK -> null
    ShieldHealthState.WARNING -> TguMochiTone.WARNING
    ShieldHealthState.ERROR -> TguMochiTone.ERROR
  }

  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = contentPadding,
    verticalArrangement = Arrangement.spacedBy(24.dp),
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    if (studyDescriptors.isNotEmpty()) {
      item(key = "study_services") {
        TguMochiListSection(header = "学习与教务") {
          studyDescriptors.forEach { desc ->
            CampusServiceRow(
              desc = desc,
              health = healthById[desc.id],
              state = state,
              onClick = { onConnectorClick(desc) },
            )
          }
        }
      }
    }

    if (lifeDescriptors.isNotEmpty()) {
      item(key = "life_services") {
        TguMochiListSection(header = "校园生活") {
          lifeDescriptors.forEach { desc ->
            CampusServiceRow(
              desc = desc,
              health = healthById[desc.id],
              state = state,
              onClick = { onConnectorClick(desc) },
            )
          }
        }
      }
    }

    item(key = "diagnostics_entry") {
      TguMochiListSection(header = "连接状态") {
        TguMochiListRow(
          title = "服务健康与诊断",
          subtitle = "已连接 $connectedCount / ${state.connectorHealth.size} 项服务",
          value = if (healthChipTone == null) healthLabel else null,
          status = healthChipTone?.let { tone ->
            { TguMochiStatusChip(text = healthLabel, tone = tone) }
          },
          leadingStyle = MochiListLeadingStyle.Symbol,
          leading = {
            TguIcon(
              name = TguIconNames.SHIELD,
              contentDescription = null,
              size = 20.dp,
              tint = colors.onSurfaceVariant,
            )
          },
          chevron = true,
          onClick = onOpenDiagnostics,
        )
      }
    }
  }
}

@Composable
private fun CampusServiceRow(
  desc: CampusConnectorDescriptor,
  health: ConnectorHealth?,
  state: TguHubUiState,
  onClick: () -> Unit,
) {
  val colors = MochiTheme.colorScheme
  val summary = resolveDirectorySummary(desc.id, state)
  val iconName = connectorIconName(desc.id)
  val status = health?.status ?: ConnectorStatus.NOT_CONFIGURED
  val isAlert = status == ConnectorStatus.SESSION_EXPIRED || status == ConnectorStatus.ERROR
  val valueText = if (isAlert) statusLabel(status) else summary.value
  val chipTone = when {
    status == ConnectorStatus.ERROR -> TguMochiTone.ERROR
    status == ConnectorStatus.SESSION_EXPIRED -> TguMochiTone.WARNING
    desc.id == CampusConnectorId.UJING && state.activeUjingSession != null -> TguMochiTone.PRIMARY
    else -> null
  }

  TguMochiListRow(
    title = desc.title,
    subtitle = summary.subtitle,
    value = if (chipTone == null) valueText else null,
    status = chipTone?.let { tone ->
      { TguMochiStatusChip(text = valueText, tone = tone) }
    },
    chevron = true,
    leadingStyle = MochiListLeadingStyle.Symbol,
    leading = {
      TguIcon(
        name = iconName,
        contentDescription = null,
        size = 20.dp,
        tint = colors.onSurfaceVariant,
      )
    },
    onClick = onClick,
  )
}

internal fun campusConnectorIconName(id: CampusConnectorId): String = when (id) {
  CampusConnectorId.JWXS -> TguIconNames.JWXS
  CampusConnectorId.WXYKT -> TguIconNames.CAMPUS_CARD
  CampusConnectorId.UJING -> TguIconNames.UJING_WASHER
  CampusConnectorId.CHAOXING -> TguIconNames.CHAOXING_COURSE
  CampusConnectorId.PARCEL -> TguIconNames.PARCEL
}

private fun connectorIconName(id: CampusConnectorId): String = campusConnectorIconName(id)

private fun resolveDirectorySummary(
  id: CampusConnectorId,
  state: TguHubUiState,
): ServiceDirectorySummary = when (id) {
  CampusConnectorId.JWXS -> {
    val value = state.gpaSummary?.let { "GPA ${"%.2f".format(it.gpa)}" } ?: "第 ${state.currentWeek} 周"
    val subtitle = when {
      state.jwxsAcademic.grades.isNotEmpty() ->
        "${state.jwxsAcademic.grades.size} 门成绩 · ${state.savedJwxsExams.size} 场考试"
      state.savedJwxsExams.isNotEmpty() -> "已缓存 ${state.savedJwxsExams.size} 场考试"
      state.courses.isNotEmpty() -> "已同步 ${state.courses.size} 节课程"
      else -> "成绩、培养方案、空教室与考试"
    }
    ServiceDirectorySummary(value, subtitle)
  }
  CampusConnectorId.CHAOXING -> {
    val pending = state.chaoxingTodos.count { it.isPending }
    val value = when {
      !state.isChaoxingAuthenticated -> "未登录"
      pending > 0 -> "$pending 项待交"
      else -> "已清零"
    }
    val subtitle = when {
      !state.isChaoxingAuthenticated -> "支持账号与统一认证网页登录"
      state.chaoxingNotices.any { it.isSignInRelated } -> "有近期签到相关通知"
      else -> "已同步 ${state.chaoxingCourses.size} 门课程"
    }
    ServiceDirectorySummary(value, subtitle)
  }
  CampusConnectorId.WXYKT -> {
    val value = state.wallet?.totalAssets?.formatYuan()
      ?: if (state.isWxyktAuthenticated) "待刷新" else "未登录"
    val elec = state.savedElectricity?.summaryValue?.let(::formatElectricityKwh).orEmpty()
    val subtitle = when {
      elec.isNotBlank() -> "宿舍剩余电量 $elec"
      state.transactions.isNotEmpty() -> "已记录 ${state.transactions.size} 条消费流水"
      else -> "付款码、宿舍电费与消费统计"
    }
    ServiceDirectorySummary(value, subtitle)
  }
  CampusConnectorId.UJING -> {
    val active = state.activeUjingSession
    val value = when {
      active != null -> {
        val remain = active.remainingMinutesAt(System.currentTimeMillis())
        if (remain > 0) "剩 $remain 分" else "已到时"
      }
      state.ujingBalance != null -> state.ujingBalance.totalBalance.formatYuan()
      state.ujingHub.isAuthenticated -> "已登录"
      else -> "未登录"
    }
    val watchCount = state.ujingTrackedMachines.count {
      it.active && it.trackMode == UjingTrackMode.IDLE_WATCH
    }
    val subtitle = when {
      active != null -> active.deviceLabel.ifBlank { "洗衣设备运行中" }
      watchCount > 0 -> "空闲盯梢中 · $watchCount 台"
      state.ujingPreferredStoreName.isNotBlank() -> state.ujingPreferredStoreName
      else -> "洗烘雷达、饮水、洗浴、吹风与统计"
    }
    ServiceDirectorySummary(value, subtitle)
  }
  CampusConnectorId.PARCEL -> {
    val pending = state.parcelPickupItems.count { it.status == ParcelPickupStatus.PENDING }
    val value = if (pending > 0) "$pending 件待取" else "暂无待取"
    ServiceDirectorySummary(value, "取件码看板、身份活码与物流追踪")
  }
}
