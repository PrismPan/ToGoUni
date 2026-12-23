package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CampusConnectorId {
  JWXS,
  WXYKT,
  UJING,
  CHAOXING,
  PARCEL,
}

@Serializable
enum class ConnectorStatus {
  NOT_CONFIGURED,
  HEALTHY,
  SESSION_EXPIRED,
  DEGRADED,
  ERROR,
}

@Serializable
data class ConnectorHealth(
  val id: CampusConnectorId,
  val displayName: String,
  val status: ConnectorStatus,
  val summary: String,
  val lastSyncedEpochMs: Long? = null,
)

@Serializable
data class CampusConnectorDescriptor(
  val id: CampusConnectorId,
  val title: String,
  val subtitle: String,
  val supportsOfflineCache: Boolean,
  val requiresCleartextHttp: Boolean,
  val phaseTag: String,
)

@Serializable
data class QuickActionDescriptor(
  val id: String,
  val connectorId: CampusConnectorId,
  val label: String,
  val enabled: Boolean = true,
)

@Serializable
data class RemoteRuleConfig(
  val ruleVersion: Int = 1,
  val termStartOverrideIso: String? = null,
  val disabledConnectors: Set<CampusConnectorId> = emptySet(),
  val noticeBanner: String? = null,
)

/**
 * Unified plugin contract implemented by every upstream campus adapter (:connector-*).
 * Prevents raw HTML/JSON DTO leakage into the app core or UI layer.
 */
interface CampusConnectorContract {
  val descriptor: CampusConnectorDescriptor
  suspend fun probeHealth(): ConnectorHealth
}
