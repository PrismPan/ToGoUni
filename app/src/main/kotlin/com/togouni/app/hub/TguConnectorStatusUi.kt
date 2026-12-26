package com.togouni.app.hub

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.togouni.core.designsystem.theme.tguSemanticColors
import com.togouni.core.model.ConnectorStatus
import ui.feice.mochi.theme.MochiTheme

@Composable
fun statusColor(status: ConnectorStatus): Color = when (status) {
  ConnectorStatus.HEALTHY -> MochiTheme.tguSemanticColors.success
  ConnectorStatus.NOT_CONFIGURED -> MochiTheme.colorScheme.primary
  ConnectorStatus.SESSION_EXPIRED -> MochiTheme.tguSemanticColors.warning
  ConnectorStatus.DEGRADED -> MochiTheme.tguSemanticColors.warning
  ConnectorStatus.ERROR -> MochiTheme.colorScheme.error
}

fun statusLabel(status: ConnectorStatus): String = when (status) {
  ConnectorStatus.HEALTHY -> "正常"
  ConnectorStatus.NOT_CONFIGURED -> "待接入"
  ConnectorStatus.SESSION_EXPIRED -> "需重登"
  ConnectorStatus.DEGRADED -> "受限"
  ConnectorStatus.ERROR -> "异常"
}
