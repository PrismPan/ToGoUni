package com.togouni.app.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingSignInWebBridgeTest {

  @Test
  fun bridgeCommandClassification_coversLocationAndExitCommandsSafely() {
    assertTrue(ChaoxingLibraryWebActivity.isLocationBridgeCommand("CLIENT_USER_LOCATION"))
    assertTrue(ChaoxingLibraryWebActivity.isLocationBridgeCommand("CLIENT_GET_LOCATION"))
    assertTrue(ChaoxingLibraryWebActivity.isLocationBridgeCommand("CLIENT_CHOOSE_LOCATION"))
    assertTrue(ChaoxingLibraryWebActivity.isLocationBridgeCommand("client_location_info"))
    assertFalse(ChaoxingLibraryWebActivity.isLocationBridgeCommand("CLIENT_CUSTOM_MENU"))
    assertFalse(ChaoxingLibraryWebActivity.isLocationBridgeCommand("USER_LOCATION"))

    assertTrue(ChaoxingLibraryWebActivity.isExitBridgeCommand("CLIENT_EXIT_LEVEL"))
    assertTrue(ChaoxingLibraryWebActivity.isExitBridgeCommand("CLIENT_EXIT_WEBAPP"))
    assertTrue(ChaoxingLibraryWebActivity.isExitBridgeCommand("CLIENT_BACK_HOME"))
    assertFalse(ChaoxingLibraryWebActivity.isExitBridgeCommand("CLIENT_USER_LOCATION"))
  }

  @Test
  fun resolveUpgradedSubresourceUrl_upgradesTrustedHttpOnlyAndRejectsUntrustedOrHttps() {
    assertEquals(
      "https://api.map.baidu.com/api?v=3.0&ak=demo",
      ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("http://api.map.baidu.com/api?v=3.0&ak=demo"),
    )
    assertEquals(
      "https://mobilelearn.chaoxing.com/js/CXJSBridge.js",
      ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("http://mobilelearn.chaoxing.com/js/CXJSBridge.js"),
    )
    assertEquals(
      "https://webapi.amap.com/maps?v=2.0",
      ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("http://webapi.amap.com/maps?v=2.0"),
    )
    assertNull(ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("https://api.map.baidu.com/api?v=3.0"))
    assertNull(ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("http://evil.example.com/map.js"))
    assertNull(ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("http://fakechaoxing.com/a.js"))
    assertNull(ChaoxingLibraryWebActivity.resolveUpgradedSubresourceUrl("jsbridge://NotificationReady"))
  }

  @Test
  fun bridgeShimJs_containsAndroidDeviceActivationTriggerDispatchAndBaiduGeocoderEnrichment() {
    val js = ChaoxingLibraryWebActivity.SIGN_IN_LOCATION_BRIDGE_SHIM_JS
    assertTrue(js.contains("setDevice('android')"))
    assertTrue(js.contains("__tguEnsureJsBridgeReady"))
    assertTrue(js.contains("window.jsBridge.trigger"))
    assertTrue(js.contains("requestRealLocation"))
    assertTrue(js.contains("requestCloseView"))
    assertTrue(js.contains("enrichWithBaiduGeocoder"))
    assertTrue(js.contains("window.BMap.Geocoder"))
    assertTrue(js.contains("window.BMapGL.Geocoder"))
    assertTrue(js.contains("formatBaiduGeocoderAddress"))
  }

  @Test
  fun bridgeLocationPayloadAndUaSuffix_matchOfficialChaoxingContract() {
    val payload = ChaoxingLibraryWebActivity.buildBridgeLocationPayload(
      wgsLatitude = 39.064,
      wgsLongitude = 117.110,
      accuracyMeters = 12.5,
      geocoded = ChaoxingLibraryWebActivity.GeocodedAddress(
        fullAddress = "天津市西青区精武镇东苑四纬路天津工业大学",
        province = "天津市",
        city = "天津市",
        district = "西青区",
        street = "东苑四纬路",
      ),
    )
    assertTrue(payload.contains("\"success\":true"))
    assertTrue(payload.contains("\"coordType\":\"bd09ll\""))
    assertTrue(payload.contains("\"vpProbability\":-1"))
    assertTrue(payload.contains("\"vpStrategy\":\"\""))
    assertTrue(payload.contains("\"mockData\":{\"strategy\":0,\"probability\":-1}"))
    assertTrue(payload.contains("\"country\":\"中国\""))

    val overseasPayload = ChaoxingLibraryWebActivity.buildBridgeLocationPayload(
      wgsLatitude = 37.7749,
      wgsLongitude = -122.4194,
      accuracyMeters = 10.0,
    )
    assertFalse(overseasPayload.contains("\"country\":\"中国\""))

    val uaSuffix = ChaoxingLibraryWebActivity.CHAOXING_UA_SUFFIX
    assertTrue(uaSuffix.contains("(schild:"))
    assertTrue(uaSuffix.contains("ChaoXingStudy_3_6.5.2"))
    assertTrue(uaSuffix.contains("Language/zh_CN"))
  }
}
