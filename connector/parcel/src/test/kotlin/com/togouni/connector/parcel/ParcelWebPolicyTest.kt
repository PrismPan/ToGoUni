package com.togouni.connector.parcel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelWebPolicyTest {

  @Test
  fun taobaoPendingObserverCapturesJsonpFetchXhrWithoutAutoClicking() {
    val js = ParcelWebPolicy.buildTaobaoPendingObserverJs()
    assertTrue(js.contains("__tguTaobaoMtopInstalled"))
    assertTrue(js.contains("__tguTaobaoMtopState"))
    assertTrue(js.contains("wrapJsonpFromUrl"))
    assertTrue(js.contains("Node.prototype.appendChild"))
    assertTrue(js.contains("HTMLScriptElement.prototype"))
    assertTrue(js.contains("jsonpIncPrefix"))
    assertTrue(js.contains("patchMtopObject"))
    assertTrue(js.contains("window.fetch"))
    assertTrue(js.contains("XMLHttpRequest.prototype.send"))
    assertTrue(js.contains("rt === 'json'"))
    assertTrue(js.contains("FAIL_SYS_SESSION_EXPIRED"))
    assertTrue(js.contains("RGV587"))
    assertFalse(js.contains("btn.click()"))
  }

  @Test
  fun taobaoPendingHelperMergesMtopAndDomWithSafeDiagnostics() {
    val js = ParcelWebPolicy.buildTaobaoPendingHelperJs()
    assertTrue(js.contains("__tguExtractTaobaoPendingJson"))
    assertTrue(js.contains("__tguTaobaoMtopState"))
    assertTrue(js.contains("detectLoginReason"))
    assertTrue(js.contains("detectCaptcha"))
    assertTrue(js.contains("extractSafeStructuralLabels"))
    assertTrue(js.contains("您需要登录才能继续访问"))
  }

  @Test
  fun pddPendingObserverAndResourceSkipPolicyWorkCleanly() {
    val observer = ParcelWebPolicy.buildPddPendingObserverJs()
    assertTrue(observer.contains("__tguPddApiInstalled"))
    assertTrue(observer.contains("listApiSettled"))
    assertTrue(ParcelWebPolicy.shouldSkipSilentSyncResource("https://img.alicdn.com/tfs/banner.png?x=1"))
    assertTrue(ParcelWebPolicy.shouldSkipSilentSyncResource("https://gm.mmstat.com/yt/1.gif"))
    assertTrue(ParcelWebPolicy.shouldSkipSilentSyncResource("https://g.alicdn.com/font/app.woff2"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://g.alicdn.com/retcode/bl.js"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://arms-retcode.aliyuncs.com/r.js"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://gm.mmstat.com/aplus_wap.js"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://h5api.m.taobao.com/h5/mtop.cainiao.pickup/1.0/"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://fourier.taobao.com/rp"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://img.alicdn.com/icon.svg"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://m.pinduoduo.net/proxy/api/api/mdkd/list"))
    assertFalse(ParcelWebPolicy.shouldSkipSilentSyncResource("https://img.alicdn.com/page.png", isForMainFrame = true))
  }
}
