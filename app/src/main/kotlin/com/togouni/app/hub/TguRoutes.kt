package com.togouni.app.hub

import com.togouni.core.model.CampusConnectorId

/**
 * Unified string route schema for ToGoUni's root [ui.feice.mochi.navigation.MochiNavHost].
 */
object TguRoutes {
  const val ROOT = "root"
  private const val SERVICE_PREFIX = "service/"

  fun serviceRoute(connectorId: CampusConnectorId): String = "$SERVICE_PREFIX${connectorId.name}"

  fun parseService(route: String): CampusConnectorId? {
    if (!route.startsWith(SERVICE_PREFIX)) return null
    val raw = route.removePrefix(SERVICE_PREFIX)
    return CampusConnectorId.entries.firstOrNull { it.name == raw }
  }

  fun titleFor(route: String): String = when (route) {
    ROOT -> "首页"
    else -> when (parseService(route)) {
      CampusConnectorId.WXYKT -> "校园一卡通"
      CampusConnectorId.JWXS -> "教务工作台"
      CampusConnectorId.UJING -> "U 净生活"
      CampusConnectorId.CHAOXING -> "学习通"
      CampusConnectorId.PARCEL -> "校园快递"
      null -> route
    }
  }
}
