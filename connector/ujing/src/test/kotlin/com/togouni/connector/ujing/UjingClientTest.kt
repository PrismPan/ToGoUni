package com.togouni.connector.ujing

import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.UjingModuleType
import com.togouni.core.model.UjingServiceCategory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UjingClientTest {

  private class InMemoryVault(initial: Map<String, String> = emptyMap()) : SecureVault {
    private val map = initial.toMutableMap()
    override suspend fun putString(key: String, value: String) {
      map[key] = value
    }

    override suspend fun getString(key: String): String? = map[key]
    override suspend fun remove(key: String) {
      map.remove(key)
    }

    override suspend fun clearAll() {
      map.clear()
    }
  }

  private val json = Json { ignoreUnknownKeys = true }

  @Test
  fun sendCaptchaDoubleV1AndLoginTokenPersistence() = runTest {
    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"message":"ok","data":null}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"message":"ok","data":null}"""))
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"message":"ok","data":{"token":"ujing_bearer_tok","serviceSubjectId":38057,"college":"天津工业大学","mobile":"13812345678"}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"message":"ok","data":{"serviceSubjectId":45269,"mobile":"13812345678","college":"天津工业大学"}}""",
      ),
    )
    server.start()

    try {
      val vault = InMemoryVault()
      val client = UjingClient(
        httpClient = OkHttpClient(),
        vault = vault,
        baseUrl = server.url("/api/v1/").toString(),
        clockMs = { 1_700_000_000_000L },
      )

      client.sendCaptcha("13812345678", voice = false).getOrThrow()
      client.sendCaptcha("13812345678", voice = true).getOrThrow()
      val login = client.login("13812345678", "654321").getOrThrow()
      assertEquals("ujing_bearer_tok", login.token)
      assertEquals(38057, login.subjectId)
      assertEquals("138****5678", login.maskedPhone)
      assertEquals("天津工业大学", login.college)

      // Verify vault persistence and masking
      assertEquals("ujing_bearer_tok", vault.getString(VaultKeys.UJING_ACCESS_TOKEN))
      assertEquals("38057", vault.getString(VaultKeys.UJING_SUBJECT_ID))
      assertEquals("138****5678", vault.getString(VaultKeys.UJING_PHONE_MASKED))

      assertTrue(client.checkSession().getOrThrow())

      // Inspect outgoing requests
      val smsReq = server.takeRequest()
      assertEquals("GET", smsReq.method)
      assertTrue(smsReq.path!!.startsWith("/api/v1/v1/captcha?"))
      assertEquals("1", smsReq.requestUrl!!.queryParameter("type"))
      assertEquals("AFS_SWITCH_OFF", smsReq.requestUrl!!.queryParameter("sessionId"))
      assertEquals("AFS_SWITCH_OFF", smsReq.requestUrl!!.queryParameter("token"))
      assertEquals("AFS_SWITCH_OFF", smsReq.requestUrl!!.queryParameter("sig"))
      assertEquals("ZA", smsReq.getHeader("x-app-code"))
      assertEquals("2.4.21", smsReq.getHeader("x-app-version"))
      assertEquals("1.1.90", smsReq.getHeader("weex-version"))
      assertEquals("HUAWEI", smsReq.getHeader("x-mobile-brand"))
      assertEquals("HBN-AL00", smsReq.getHeader("x-mobile-model"))
      assertEquals("", smsReq.getHeader("x-mobile-id"))
      assertEquals("identity", smsReq.getHeader("accept-encoding"))
      assertEquals("okhttp/4.3.1", smsReq.getHeader("User-Agent"))
      assertNull(smsReq.getHeader("Authorization"))

      val voiceReq = server.takeRequest()
      assertEquals("3", voiceReq.requestUrl!!.queryParameter("type"))

      val loginReq = server.takeRequest()
      assertEquals("POST", loginReq.method)
      assertEquals("/api/v1/login", loginReq.path)
      assertEquals("ZA", loginReq.getHeader("x-app-code"))

      val checkReq = server.takeRequest()
      assertEquals("/api/v1/users/", checkReq.path)
      assertFalse("checkSession must never call captchaHasLogin", checkReq.path!!.contains("captcha"))
      assertEquals("Bearer ujing_bearer_tok", checkReq.getHeader("Authorization"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun balanceIncludesServiceSubjectIdAndRechargeItemsParse() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"rechargeBalance":1500,"giftBalance":200,"channelBalance":1700}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":[{"id":"r1","title":"充50送5","amount":5000,"giftAmount":500,"tag":"热销"}]}""",
      ),
    )
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_bal"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString(), clockMs = { 42L })

      val balance = client.fetchBalance(38057).getOrThrow()
      assertEquals(1500L, balance.rechargeBalanceFen)
      assertEquals(200L, balance.giftBalanceFen)
      assertEquals(1700L, balance.channelBalanceFen)
      assertEquals("¥17.00", balance.totalBalance.formatYuan())
      assertEquals(42L, balance.updatedAtEpochMs)

      val items = client.fetchRechargeItems().getOrThrow()
      assertEquals(1, items.size)
      assertEquals("r1", items[0].itemId)
      assertEquals(5000L, items[0].amountFen)
      assertEquals(500L, items[0].giftAmountFen)

      val balReq = server.takeRequest()
      assertEquals("/api/v1/bill/user/balance", balReq.requestUrl!!.encodedPath)
      assertEquals("38057", balReq.requestUrl!!.queryParameter("serviceSubjectId"))
      assertEquals("BA", balReq.getHeader("x-app-code"))

      val itemReq = server.takeRequest()
      assertEquals("/api/v1/app/bill/recharge/itemV2", itemReq.requestUrl!!.encodedPath)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun washerStoresModesPromoZeroSentinelOrderPayAndEmptyCancel() = runTest {
    val server = MockWebServer()
    // 1. stores/near
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"list":[{"storeId":"st-1","storeName":"西苑7号楼洗衣房","distance":128.4,"serviceSubjectName":"天津工业大学","idleWasherCount":5,"totalWasherCount":12,"idleDryerCount":2,"totalDryerCount":4}]}}""",
      ),
    )
    // 2. app/washer/store/info
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"deviceList":[{"deviceId":"d-1","deviceNo":"01","deviceName":"1号波轮","deviceTypeId":1,"deviceTypeName":"洗衣机","isIdle":true,"isOnline":true,"remainMinutes":0,"macAddress":"E2:11:22:33:44:55","moduleType":5},{"deviceId":"d-2","deviceNo":"02","deviceName":"2号滚筒","deviceTypeId":1,"deviceTypeName":"洗衣机","isIdle":false,"isOnline":true,"remainMinutes":23,"macAddress":"E2:66:77:88:99:AA","moduleType":1}]}}""",
      ),
    )
    // 3. scanWasherCode
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"deviceId":"d-1","storeId":"st-1","storeName":"西苑7号楼","deviceName":"1号波轮","macAddress":"E2:11:22:33:44:55","moduleType":5,"deviceTypeId":1,"createOrderEnabled":true,"reason":""}}""",
      ),
    )
    // 4. program/info with promotionPrice == 0 sentinel and real promo
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":[{"workModelId":"wm-std","workModelName":"标准洗","time":35,"basePrice":400,"promotionPrice":0,"isDefault":true},{"workModelId":"wm-quick","workModelName":"快速洗","time":20,"basePrice":300,"promotionPrice":250,"isDefault":false}]}""",
      ),
    )
    // 5. orders/create
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"orderId":"ord-999"}}"""))
    // 6. payment/arguments
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"orderInfo":"alipay_sdk=1&out_trade_no=ord-999","skipPay":false,"jumpToQuery":true}}""",
      ),
    )
    // 7. payStatus & 8. lastPayStatus
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"status":"1"}}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"status":"3"}}"""))
    // 9. orders/{id}/cancel -> HTTP 200 with empty body!
    server.enqueue(MockResponse().setResponseCode(200).setBody(""))
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_w"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchNearStores(keyword = "西苑").getOrThrow()
      assertEquals(1, stores.size)
      assertEquals("st-1", stores[0].storeId)
      assertEquals(128, stores[0].distanceMeters)
      assertEquals(5, stores[0].idleWasherCount)
      assertEquals(4, stores[0].totalDryerCount)

      val slots = client.fetchStoreDevices("st-1").getOrThrow()
      assertEquals(2, slots.size)
      assertTrue(slots[0].isIdle)
      assertEquals(UjingModuleType.CYPRESS_BLE, slots[0].moduleType)
      assertFalse(slots[1].isIdle)
      assertEquals(23, slots[1].remainMinutes)
      assertEquals(UjingModuleType.NORDIC_BLE, slots[1].moduleType)

      val scanned = client.scanWasher("https://q.ujing.com.cn/washer/01").getOrThrow()
      assertEquals("d-1", scanned.deviceId)
      assertEquals(UjingServiceCategory.WASHER, scanned.serviceCategory)
      assertEquals("E2:11:22:33:44:55", scanned.macAddress)
      assertEquals(UjingModuleType.CYPRESS_BLE, scanned.moduleType)

      val modes = client.fetchWashModes("d-1").getOrThrow()
      assertEquals(2, modes.size)
      // promotionPrice == 0 must stay 0L sentinel and resolve effectivePriceFen to basePriceFen (400)
      assertEquals(0L, modes[0].promotionPriceFen)
      assertEquals(400L, modes[0].effectivePriceFen)
      assertFalse(modes[0].hasPromotion)
      assertEquals("¥4.00", modes[0].displayPrice.formatYuan())
      // real promo
      assertEquals(250L, modes[1].promotionPriceFen)
      assertEquals(250L, modes[1].effectivePriceFen)
      assertTrue(modes[1].hasPromotion)

      val orderId = client.createWasherOrder("d-1", "wm-std", 1, "st-1").getOrThrow()
      assertEquals("ord-999", orderId)

      val payArgs = client.fetchPaymentArguments(orderId).getOrThrow()
      assertEquals("alipay_sdk=1&out_trade_no=ord-999", payArgs.orderInfo)
      assertFalse(payArgs.skipPay)
      assertTrue(payArgs.jumpToQuery)

      assertFalse(client.checkPayStatus(orderId).getOrThrow().paid)
      assertTrue(client.checkLastPayStatus(orderId).getOrThrow().paid)

      // Empty 200 cancel succeeds
      client.cancelWasherOrder(orderId).getOrThrow()

      val nearReq = server.takeRequest()
      assertEquals("/api/v1/stores/near", nearReq.requestUrl!!.encodedPath)
      assertEquals("BA", nearReq.requestUrl!!.queryParameter("mode"))
      assertEquals("20000", nearReq.requestUrl!!.queryParameter("scope"))
      assertEquals("西苑", nearReq.requestUrl!!.queryParameter("keyword"))

      val infoReq = server.takeRequest()
      assertEquals("/api/v1/app/washer/store/info", infoReq.requestUrl!!.encodedPath)
      assertEquals("st-1", infoReq.requestUrl!!.queryParameter("storeId"))

      server.takeRequest() // scanWasherCode
      server.takeRequest() // program/info
      server.takeRequest() // orders/create

      val payArgReq = server.takeRequest()
      assertEquals("/api/v1/payment/arguments", payArgReq.requestUrl!!.encodedPath)
      assertEquals("alipay", payArgReq.requestUrl!!.queryParameter("channel"))
      assertEquals("ord-999", payArgReq.requestUrl!!.queryParameter("orderId"))
      assertEquals("1", payArgReq.requestUrl!!.queryParameter("payVersion"))

      val payStatusReq = server.takeRequest()
      assertEquals("/api/v1/payment/ord-999/payStatus", payStatusReq.requestUrl!!.encodedPath)

      val lastPayReq = server.takeRequest()
      assertEquals("/api/v1/app/payment/ord-999/lastPayStatus", lastPayReq.requestUrl!!.encodedPath)

      val cancelReq = server.takeRequest()
      assertEquals("/api/v1/orders/ord-999/cancel", cancelReq.requestUrl!!.encodedPath)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun waterH5EndpointsPrependCaAndParseTopLevelOrderArray() = runTest {
    val server = MockWebServer()
    // 1. getWaterFixCode
    server.enqueue(
      MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"keyword":"8899","disable":0}}"""),
    )
    // 2. setWaterFixCode
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":null}"""))
    // 3. setWaterFixCodeEnabled(false)
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":null}"""))
    // 4. waterOrderList -> top-level JSONArray in `data`!
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":[{"orderId":"w-1","status":2,"statusText":"已完成","amount":35,"volume":500,"createTime":"2026-12-09 10:00:00"},{"orderId":"w-2","status":1,"amount":10,"volumeLabel":"200ml","createdAt":"2026-12-09 11:00:00"}]}""",
      ),
    )
    // 5. waterChangeSubject
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"serviceSubjectId":38057,"balance":1230,"deviceId":"wd-1","deviceName":"东苑1楼饮水机"}}""",
      ),
    )
    // 6. createWaterOrder
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"orderId":"wo-77"}}"""))
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_ca"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val fixCode = client.getWaterFixCode(38057).getOrThrow()
      assertEquals("8899", fixCode.code)
      assertTrue(fixCode.enabled)

      client.setWaterFixCode(38057, "1122").getOrThrow()
      client.setWaterFixCodeEnabled(38057, enabled = false).getOrThrow()

      val orders = client.fetchWaterOrders(page = 1, limit = 10).getOrThrow()
      assertEquals(2, orders.size)
      assertEquals("w-1", orders[0].orderId)
      assertEquals(35L, orders[0].amountFen)
      assertEquals("500ml", orders[0].volumeLabel)
      assertEquals("出水中", orders[1].statusText)

      val subject = client.waterChangeSubject("CD01", "MOD09").getOrThrow()
      assertEquals(38057, subject.subjectId)
      assertEquals(1230L, subject.balanceFen)

      val waterOrderId = client.createWaterOrder("wd-1", "MOD09", 38057, productNum = 1).getOrThrow()
      assertEquals("wo-77", waterOrderId)

      // Verify H5 CA/ prefix, Content-Type header, and absence of weex-version
      val getFixReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/fixCode", getFixReq.requestUrl!!.encodedPath)
      assertEquals("38057", getFixReq.requestUrl!!.queryParameter("serviceSubjectId"))
      assertEquals("CA", getFixReq.getHeader("x-app-code"))
      assertEquals("application/json; charset=utf-8", getFixReq.getHeader("Content-Type"))
      assertNull(getFixReq.getHeader("weex-version"))

      val setFixReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/fixCode", setFixReq.requestUrl!!.encodedPath)

      val toggleReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/fixCodeStatus", toggleReq.requestUrl!!.encodedPath)
      val toggleBody = json.parseToJsonElement(toggleReq.body.readUtf8()).jsonObject
      assertEquals(1, toggleBody["disable"]!!.jsonPrimitive.int)

      val listReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/waterOrderList", listReq.requestUrl!!.encodedPath)
      assertEquals("CA", listReq.getHeader("x-app-code"))

      val changeReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/serviceSubject/changeWithScan", changeReq.requestUrl!!.encodedPath)

      val createReq = server.takeRequest()
      assertEquals("/api/v1/CA/water/createWaterOrder", createReq.requestUrl!!.encodedPath)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun showerActivateSendsActivateTimeWithoutHoursAndCancelIncludesStoreId() = runTest {
    val server = MockWebServer()
    // 1. stores
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"latestStoreId":"sh-2","stores":[{"storeId":"sh-1","storeName":"东浴池"},{"storeId":"sh-2","storeName":"西浴池"}]}}""",
      ),
    )
    // 2. realtime
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"storeId":"sh-2","storeName":"西浴池","free":18,"busy":6,"fault":1}}""",
      ),
    )
    // 3. user status
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"status":1,"code":"12345678","ttl":5400,"minHours":1,"defaultHours":2,"maxHours":4,"latestStoreId":"sh-2"}}""",
      ),
    )
    // 4. getShowerCode + create + update
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"code":"123456"}}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":null}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":null}"""))
    // 5. activate
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"code":"12345678","ttl":10800,"storeId":"sh-2"}}""",
      ),
    )
    // 6. cancel
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":null}"""))
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_da"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val (latestId, stores) = client.fetchShowerStores(38057).getOrThrow()
      assertEquals("sh-2", latestId)
      assertEquals(2, stores.size)

      val realtime = client.fetchShowerRealtime("sh-2").getOrThrow()
      assertEquals(18, realtime.freeCount)
      assertEquals(6, realtime.busyCount)
      assertEquals(1, realtime.faultCount)

      val status = client.fetchShowerUserStatus(38057).getOrThrow()
      assertTrue(status.isActivated)
      assertEquals("12345678", status.activeCode8)
      assertEquals(5400, status.ttlSeconds)

      assertEquals("123456", client.getShowerCode(38057).getOrThrow())
      client.createOrUpdateShowerCode(38057, "654321", isUpdate = false).getOrThrow()
      client.createOrUpdateShowerCode(38057, "654321", isUpdate = true).getOrThrow()

      val activation = client.activateShowerCode(38057, "sh-2", "12345678", hours = 3).getOrThrow()
      assertEquals(10800, activation.ttlSeconds)

      client.cancelShowerCode(38057, "sh-2", "12345678").getOrThrow()

      server.takeRequest() // stores
      server.takeRequest() // realtime
      server.takeRequest() // user/status
      assertEquals("/api/v1/shower/showerCode", server.takeRequest().requestUrl!!.encodedPath)
      assertEquals("/api/v1/shower/showerCode/create", server.takeRequest().requestUrl!!.encodedPath)
      assertEquals("/api/v1/shower/showerCode/update", server.takeRequest().requestUrl!!.encodedPath)

      val activateReq = server.takeRequest()
      assertEquals("/api/v1/shower/showerCode/activate", activateReq.requestUrl!!.encodedPath)
      assertEquals("DA", activateReq.getHeader("x-app-code"))
      val activateJson = json.parseToJsonElement(activateReq.body.readUtf8()).jsonObject
      assertEquals(38057, activateJson["serviceSubjectId"]!!.jsonPrimitive.int)
      assertEquals("sh-2", activateJson["storeId"]!!.jsonPrimitive.content)
      assertEquals("12345678", activateJson["code"]!!.jsonPrimitive.content)
      assertEquals(10800, activateJson["activateTime"]!!.jsonPrimitive.int)
      assertEquals(1, activateJson["force"]!!.jsonPrimitive.int)
      assertFalse("activate payload must never contain 'hours'", activateJson.containsKey("hours"))

      val cancelReq = server.takeRequest()
      assertEquals("/api/v1/shower/showerCode/cancel", cancelReq.requestUrl!!.encodedPath)
      val cancelJson = json.parseToJsonElement(cancelReq.body.readUtf8()).jsonObject
      assertEquals("sh-2", cancelJson["storeId"]!!.jsonPrimitive.content)
      assertEquals("12345678", cancelJson["code"]!!.jsonPrimitive.content)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun dryerFlowAndNordicSilentRejectAndCode1703Compat() = runTest {
    val server = MockWebServer()
    // 1. scanDryer -> scan
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"subDeviceId":"sub-9","hubDeviceId":"hub-1","deviceName":"3楼吹风机","macAddress":"E2:AA:BB:CC:DD:EE","deviceIndex":2,"createOrderEnabled":true}}""",
      ),
    )
    // 1b. scanDryer -> explicit subDevice live status
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"status":1,"reason":"","orderId":0}}""",
      ),
    )
    // 2. scanDryer -> models
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":[{"priceTagId":101,"name":"热风5分钟","durationMinutes":5,"price":100,"hubDeviceModelId":1}]}""",
      ),
    )
    // 3. createDryerOrder
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":{"orderId":"dr-55"}}"""))
    // 4. dryerDataReport returning code=1703 && data.errorCode=0
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":1703,"message":"ok","data":{"errorCode":0,"ack":"AA5501"}}""",
      ),
    )
    // 5. dryerCommandFrames & dryerStartWash
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"commands":["AABBCC"]}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"packageList":[{"packagePayload":"00020304AABB"}]}}""",
      ),
    )
    // 6. reportNordicBle silent reject HTTP 200 {}
    server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
    // 7. reportNordicBle accepted with code 1703 + errorCode 0
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":1703,"data":{"errorCode":0,"command":"DEADBEEF"}}""",
      ),
    )
    // 8. reportCypressBle & 9. acquireCypressCommand
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"command":"CAFE01","ack":"00FF","finished":false}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":1703,"data":{"errorCode":0,"command":"CAFE02","finished":true}}""",
      ),
    )
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_fa"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val scan = client.scanDryer("https://q.ujing.com.cn/6d/XYZ").getOrThrow()
      assertEquals("sub-9", scan.subDeviceId)
      assertEquals("hub-1", scan.hubDeviceId)
      assertEquals(2, scan.deviceIndex)
      assertEquals(1, scan.models.size)
      assertEquals(101, scan.models[0].priceTagId)
      assertEquals(100L, scan.models[0].priceFen)

      val orderId = client.createDryerOrder("hub-1", "sub-9", 101).getOrThrow()
      assertEquals("dr-55", orderId)

      val report = client.dryerDataReport(
        macAddress = "E2:AA:BB:CC:DD:EE",
        frames = listOf(UjingDryerReportFrame(packagePayload = "01020304", packagePayloadLen = 4, packageSerialNum = 1)),
      ).getOrThrow()
      assertEquals(listOf("AA5501"), report.ackFrames)

      val cmdFrames = client.dryerCommandFrames("startWash", "E2:AA:BB:CC:DD:EE", 2).getOrThrow()
      assertEquals(listOf("AABBCC"), cmdFrames.frames)

      val start = client.dryerStartWash("E2:AA:BB:CC:DD:EE", 2, orderId).getOrThrow()
      assertEquals(listOf("00020304AABB"), start.frames)

      val silent = client.reportNordicBle("d-2", "ord-1", 1, mapOf("status" to "00")).getOrThrow()
      assertFalse(silent.accepted)
      assertNull(silent.commandHex)
      assertTrue(silent.rawEmpty)

      val accepted = client.reportNordicBle("d-2", "ord-1", 1, mapOf("status" to "01")).getOrThrow()
      assertTrue(accepted.accepted)
      assertEquals("DEADBEEF", accepted.commandHex)
      assertFalse(accepted.rawEmpty)

      val cypReport = client.reportCypressBle("E2:11:22:33:44:55", "0102").getOrThrow()
      assertEquals("CAFE01", cypReport.commandHex)
      assertEquals("00FF", cypReport.ackHex)
      assertFalse(cypReport.finished)

      val cypAcq = client.acquireCypressCommand("E2:11:22:33:44:55", "0102").getOrThrow()
      assertEquals("CAFE02", cypAcq.commandHex)
      assertTrue(cypAcq.finished)

      val scanReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/scan", scanReq.requestUrl!!.encodedPath)
      assertEquals("FA", scanReq.getHeader("x-app-code"))

      val subStatusReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/sub-9/status", subStatusReq.requestUrl!!.encodedPath)

      val modelReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/sub-9/model", modelReq.requestUrl!!.encodedPath)

      val orderReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/orders/create", orderReq.requestUrl!!.encodedPath)

      val dataReportReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/dataReport", dataReportReq.requestUrl!!.encodedPath)
      val reportJson = json.parseToJsonElement(dataReportReq.body.readUtf8()).jsonObject
      val frameObj = reportJson["reportData"]!!.jsonArray[0].jsonObject
      assertEquals("01020304", frameObj["packagePayload"]!!.jsonPrimitive.content)
      assertEquals(4, frameObj["packagePayloadLen"]!!.jsonPrimitive.int)
      assertEquals(1, frameObj["packageSerialNum"]!!.jsonPrimitive.int)

      val cmdReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/commandInfoByType", cmdReq.requestUrl!!.encodedPath)

      val startReq = server.takeRequest()
      assertEquals("/api/v1/controlBox/devices/startWash", startReq.requestUrl!!.encodedPath)

      assertEquals("/api/v1/ble/data/report/nordic", server.takeRequest().requestUrl!!.encodedPath)
      assertEquals("/api/v1/ble/data/report/nordic", server.takeRequest().requestUrl!!.encodedPath)
      val cypReportReq = server.takeRequest()
      assertEquals("/api/v1/ble/data/report", cypReportReq.requestUrl!!.encodedPath)
      val cypBody = json.parseToJsonElement(cypReportReq.body.readUtf8()).jsonObject
      assertEquals("0102", cypBody["reportData"]!!.jsonArray[0].jsonPrimitive.content)
      assertEquals("/api/v1/ble/command/acquire", server.takeRequest().requestUrl!!.encodedPath)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun zeroSubjectIdFallsBackToDefaultAndNearStoresParsesStoreList() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"token":"tok_zero","serviceSubjectId":0,"mobile":"13800138000"}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"rechargeBalance":1500,"giftBalance":200,"channelBalance":0}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"latestStoreId":"s-1","stores":[{"id":"s-1","name":"西苑澡堂"}]}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"storeList":[{"id":"w-1","name":"东苑5号楼洗衣房","distance":80,"serviceSubject":{"id":38057,"name":"天津工业大学"}}]}}""",
      ),
    )
    server.start()
    try {
      val vault = InMemoryVault()
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val login = client.login("13800138000", "123456").getOrThrow()
      assertEquals(UjingClient.DEFAULT_SUBJECT_ID, login.subjectId)

      val bal = client.fetchBalance(0).getOrThrow()
      assertEquals(1700L, bal.totalBalance.fen)

      val (_, showerStores) = client.fetchShowerStores(0).getOrThrow()
      assertEquals(1, showerStores.size)
      assertEquals("西苑澡堂", showerStores[0].storeName)

      val near = client.fetchNearStores().getOrThrow()
      assertEquals(1, near.size)
      assertEquals("东苑5号楼洗衣房", near[0].storeName)
      assertEquals(38057, near[0].subjectId)
      assertEquals("天津工业大学", near[0].subjectName)

      server.takeRequest() // login
      assertEquals("38057", server.takeRequest().requestUrl!!.queryParameter("serviceSubjectId"))
      assertEquals("38057", server.takeRequest().requestUrl!!.queryParameter("serviceSubjectId"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun sessionExpiredAndRiskControlExceptionsMappedCorrectly() = runTest {
    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401,"message":"unauthorized"}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":-99,"message":"token expired"}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":1006,"message":"需要安全滑块验证"}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":500,"message":"验证码错误"}"""))
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_err"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val http401 = client.checkSession().exceptionOrNull()
      assertNotNull(http401)
      assertTrue(http401 is UjingSessionExpiredException)

      val codeMinus99 = client.checkSession().exceptionOrNull()
      assertTrue(codeMinus99 is UjingSessionExpiredException)

      val risk = client.sendCaptcha("13800138000").exceptionOrNull()
      assertTrue(risk is UjingRiskControlException)

      // Wrong SMS captcha should NOT be misclassified as slider risk control
      val wrongCode = client.login("13800138000", "000000").exceptionOrNull()
      assertTrue(wrongCode is UjingApiException)
      assertFalse(wrongCode is UjingRiskControlException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun balanceFallsBackToTicketBalanceWhenBucketsZeroAndProfileParsesSubjectId() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"serviceSubject":{"id":45269,"name":"天津工业大学"},"mobile":"13912345678"}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"rechargeBalance":0,"giftBalance":0,"channelBalance":0,"ticketBalance":2580}}""",
      ),
    )
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_profile"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val profile = client.fetchUserProfile().getOrThrow()
      assertEquals(45269, profile.subjectId)
      assertEquals("139****5678", profile.maskedPhone)

      val bal = client.fetchBalance(45269).getOrThrow()
      assertEquals(2580L, bal.totalBalance.fen)
      assertEquals("¥25.80", bal.totalBalance.formatYuan())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun nearStoresParsesRealStoreInfoArrayAndDeviceTagsWithReserveWaitTime() = runTest {
    val server = MockWebServer()
    // 1. Real U净 stores/near format: storeInfo[] with {name, access, num} and km distance
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"storeList":[{"id":"st-real-1","name":"东苑5号楼洗衣房","distance":0.35,"serviceSubject":{"id":38057,"name":"天津工业大学"},"storeInfo":[{"name":"滚筒洗衣机","access":3,"num":8},{"name":"烘干机","access":0,"num":2}]}]}}""",
      ),
    )
    // 2. Real U净 app/washer/store/info format: deviceTags[]
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"deviceTags":[{"deviceTypeId":1,"deviceTypeName":"滚筒洗衣机","idleNum":3,"totalNum":8},{"deviceTypeId":2,"deviceTypeName":"烘干机","idleNum":0,"totalNum":2}]}}""",
      ),
    )
    // 3. devices/reserve queried only for the busy (idleNum == 0) dryer category
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"data":{"devices":[{"device":{"free":0,"total":2,"waitTime":18}}]}}""",
      ),
    )
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_real"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchNearStores().getOrThrow()
      assertEquals(1, stores.size)
      assertEquals("st-real-1", stores[0].storeId)
      assertEquals(350, stores[0].distanceMeters)
      assertEquals(3, stores[0].idleWasherCount)
      assertEquals(8, stores[0].totalWasherCount)
      assertEquals(0, stores[0].idleDryerCount)
      assertEquals(2, stores[0].totalDryerCount)
      assertEquals(2, stores[0].deviceTags.size)
      assertEquals(3, stores[0].totalIdleDevices)
      assertEquals(10, stores[0].totalDeviceCount)

      val slots = client.fetchStoreDevices("st-real-1").getOrThrow()
      assertEquals(2, slots.size)
      val washerTag = slots.first { it.deviceTypeId == 1 }
      val dryerTag = slots.first { it.deviceTypeId == 2 }
      assertTrue(washerTag.isCategorySummary)
      assertEquals(3, washerTag.idleCount)
      assertEquals(8, washerTag.totalCount)
      assertTrue(washerTag.isIdle)
      assertEquals("滚筒洗衣机", washerTag.deviceTypeName)
      assertTrue(dryerTag.isCategorySummary)
      assertEquals(0, dryerTag.idleCount)
      assertEquals(2, dryerTag.totalCount)
      assertFalse(dryerTag.isIdle)
      assertEquals(18, dryerTag.remainMinutes)
      assertEquals("烘干机", dryerTag.deviceTypeName)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun qrClassifierAlipayParserAndBleHexUtilitiesWork() {
    assertEquals(UjingServiceCategory.DRYER, UjingClient.classifyQrCode("https://q.ujing.com.cn/6d/abc123"))
    assertEquals(UjingServiceCategory.WATER, UjingClient.classifyQrCode("https://q.ujing.com.cn/water?cd=12&moduleId=34"))
    assertEquals(UjingServiceCategory.WATER, UjingClient.classifyQrCode("https://q.ujing.com.cn/xyz?cd=1234567890abcdef1234567890abcdef"))
    assertEquals(UjingServiceCategory.WATER, UjingClient.classifyQrCode("?cd=1234567890abcdef1234567890abcdef&moduleId=7"))
    assertEquals(UjingServiceCategory.SHOWER, UjingClient.classifyQrCode("https://phoenix.ujing.online/shower/99"))
    assertEquals(UjingServiceCategory.WASHER, UjingClient.classifyQrCode("https://q.littleswan.com/washer/01"))
    // Generic opaque U净 short links must return UNKNOWN (handled by redirect + multi-device probe, not forced to WASHER)
    assertEquals(UjingServiceCategory.UNKNOWN, UjingClient.classifyQrCode("https://q.ujing.com.cn/0001"))
    assertEquals(UjingServiceCategory.UNKNOWN, UjingClient.classifyQrCode("https://example.com/foo"))

    assertEquals("12" to "34", UjingClient.parseWaterQrParams("https://q.ujing.com.cn/water?cd=12&moduleId=34"))
    assertEquals("1234567890abcdef1234567890abcdef" to "7", UjingClient.parseWaterQrParams("?cd=1234567890abcdef1234567890abcdef&moduleId=7"))
    assertFalse(UjingClient.parseWaterQr("ka=12345").isValid)
    assertFalse(UjingClient.parseWaterQr("?cd=00000000000000000000&moduleId=7").isValid)

    assertTrue(UjingAlipayBridge.parseResultMap(mapOf("resultStatus" to "9000")).isPaid)
    assertEquals(UjingAlipayStatus.PROCESSING, UjingAlipayBridge.parseResultMap(mapOf("resultStatus" to "8000")).status)
    assertEquals(UjingAlipayStatus.CANCELLED, UjingAlipayBridge.parseResultMap(mapOf("resultStatus" to "6001")).status)
    assertTrue(UjingAlipayBridge.parseResultMap(mapOf("resultStatus" to "6004")).shouldQueryServer)
    assertEquals(UjingAlipayStatus.FAILED, UjingAlipayBridge.parseResultMap(null).status)

    assertEquals("E21122334455", UjingBleController.normalizeMac("e2:11-22:33:44:55"))
    val bytes = UjingBleController.hexToBytes("00010100FFFFFFFF")
    assertEquals(8, bytes.size)
    assertEquals("00010100FFFFFFFF", UjingBleController.bytesToHex(bytes))
  }

  @Test
  fun dryerHubDiscoveryWasherProgramDetailNestedPayInfoAndRechargeWork() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = when {
          path.contains("/controlBox/devices/scan") ->
            """{"code":0,"data":{"deviceId":"hub-real-99","createOrderEnabled":true,"status":0,"reason":""}}"""
          path.contains("/controlBox/devices/hub-real-99/info") ->
            """{"code":0,"data":{"macAddress":"E2:AA:00:11:22:33","subDevice":[{"subDeviceId":"sub-left","index":1,"status":0},{"subDeviceId":"sub-right","index":2,"status":0}]}}"""
          path.contains("/controlBox/devices/sub-left/status") ->
            """{"code":0,"data":{"status":3,"reason":"使用中"}}"""
          path.contains("/controlBox/devices/sub-right/status") ->
            """{"code":0,"data":{"status":1,"reason":""}}"""
          path.contains("/controlBox/devices/sub-right/model") ->
            """{"code":0,"data":{"workModels":[{"id":201,"name":"热风6分钟","time":6,"price":150}]}}"""
          path.contains("/app/washer/devices/program/info") ->
            """{"code":0,"data":{"deviceId":"w-real-1","deviceNo":"3","deviceTypeId":2,"deviceTypeName":"滚筒机","storeId":"st-east-5","storeName":"东苑5号楼","macAddress":"E2:00:11:22:33:44","moduleType":7,"type":1,"deviceWashModel":[{"workModelId":5,"workModelName":"标准洗","time":35,"basePrice":350,"promotionPrice":0}]}}"""
          path.contains("/payment/methods") ->
            """{"code":0,"data":{"channels":[{"channel":"alipay","name":"支付宝","branchType":2,"isPaymentSignAgreen":0,"needUpgrade":0}]}}"""
          path.contains("/payment/arguments") ->
            """{"code":0,"data":{"payInfo":{"orderInfo":"app_id=2021&sign=abc"},"skipPay":false,"jumpToQuery":false}}"""
          path.contains("/bill/recharge/create") ->
            """{"code":0,"data":{"payInfo":{"orderInfo":"app_id=2021&recharge=1"},"orderNo":"rc-01"}}"""
          path.contains("/bill/rechargeOrder/lastStatus") ->
            """{"code":0,"data":{"status":2}}"""
          else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()

    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_v12"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val dryer = client.scanDryer("http://q.ujing.com.cn/6d/index.html?cd=abc").getOrThrow()
      assertEquals("hub-real-99", dryer.hubDeviceId)
      assertEquals("sub-right", dryer.subDeviceId)
      assertEquals(2, dryer.deviceIndex)
      assertEquals("E2:AA:00:11:22:33", dryer.macAddress)
      assertEquals(2, dryer.subDevices.size)
      assertEquals(1, dryer.models.size)
      assertEquals(150L, dryer.models[0].priceFen)

      val detail = client.fetchWasherProgramDetail("w-real-1").getOrThrow()
      assertEquals("st-east-5", detail.storeId)
      assertEquals("东苑5号楼", detail.storeName)
      assertEquals("3", detail.deviceNo)
      assertEquals("滚筒机", detail.deviceTypeName)
      assertEquals(1, detail.washerType)
      assertEquals("5", detail.modes[0].workModelId)

      val methods = client.fetchPayMethods("ord-1", 38057, "w-real-1").getOrThrow()
      assertEquals("alipay", methods[0].channel)
      assertEquals(2, methods[0].branchType)

      val payArgs = client.fetchPaymentArguments("ord-1", branchType = 2).getOrThrow()
      assertEquals("app_id=2021&sign=abc", payArgs.orderInfo)

      val recharge = client.createRechargeOrder(totalFeeFen = 1000L, subjectId = 38057).getOrThrow()
      assertEquals("app_id=2021&recharge=1", recharge.orderInfo)
      assertEquals("rc-01", recharge.orderNo)

      val rcStatus = client.checkRechargeLastStatus().getOrThrow()
      assertTrue(rcStatus.paid)
      assertEquals(2, rcStatus.status)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun v13_waterPayFlagBillsAndWasherQrClassificationPriority() = runTest {
    // Washer QR containing `cd=` must NEVER be hijacked into WATER!
    assertEquals(
      UjingServiceCategory.WASHER,
      UjingClient.classifyQrCode("https://q.ujing.com.cn/ba/index.html?cd=abcdef123456"),
    )
    assertEquals(
      UjingServiceCategory.WASHER,
      UjingClient.classifyQrCode("https://littleswan.com/washer?cd=abcdef123456"),
    )
    assertEquals(
      UjingServiceCategory.WATER,
      UjingClient.classifyQrCode("?cd=1234567890abcdef1234567890abcdef&moduleId=7"),
    )

    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = when {
          path.contains("water/waterOrderList") ->
            """{"code":0,"data":[{"id":"w-real-1","storeName":"东苑5号楼3层","no":"2","createAt":"2026-12-09T04:15:00.000Z","payment":0.65,"payFlag":1}]}"""
          path.contains("orders/history") && !path.contains("controlBox") ->
            """{"code":0,"data":[{"orderId":"wash-1","storeName":"东苑5号楼洗衣房","deviceNo":"3","createAt":"2026-12-09T05:00:00.000Z","payPrice":3.5,"statusRemark":"已完成"}]}"""
          path.contains("shower/order/list") ->
            """{"code":0,"data":{"orders":[{"orderNo":"sh-ord-1","storeName":"东苑浴室","deviceNo":"12","createdAt":"2026-12-09T11:30:00.000Z","payment":280,"waterAmount":4200,"busySeconds":480,"statusRemark":"已结算"}]}}"""
          path.contains("controlBox/orders/history") ->
            """{"code":0,"data":[{"orderId":"dr-ord-1","storeName":"东苑吹风柜","createAt":"2026-12-09T12:00:00.000Z","statusRemark":"已完成"}]}"""
          else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_v13"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val water = client.fetchWaterOrders().getOrThrow()
      assertEquals(1, water.size)
      assertEquals("已支付", water[0].statusText)
      assertEquals(65L, water[0].amountFen)
      assertEquals("东苑5号楼3层", water[0].storeName)
      assertEquals("12-09 12:15", water[0].createdAt)

      val washer = client.fetchWasherOrders().getOrThrow()
      assertEquals(1, washer.size)
      assertEquals("¥3.50", washer[0].amountText)
      assertEquals("已完成", washer[0].statusText)

      val shower = client.fetchShowerOrders().getOrThrow()
      assertEquals(1, shower.size)
      assertEquals("¥2.80", shower[0].amountText)
      assertTrue(shower[0].extraMeta.contains("4200ml"))

      val dryer = client.fetchDryerOrders().getOrThrow()
      assertEquals(1, dryer.size)
      assertEquals("东苑吹风柜", dryer[0].storeName)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchCampusRadarStores_mergesAndDeduplicatesAllThreeTiangongSubjects() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val kw = request.requestUrl?.queryParameter("keyword").orEmpty()
        val body = when (kw) {
          "" ->
            """{"code":0,"data":{"storeList":[{"id":"s1","name":"西苑1号楼","distance":120,"serviceSubject":{"id":38057,"name":"天津工业大学.天津工业大学"}}]}}"""
          "天津工业大学" ->
            """{"code":0,"data":{"storeList":[{"id":"s1","name":"西苑1号楼","distance":120,"serviceSubject":{"id":38057,"name":"天津工业大学.天津工业大学"}},{"id":"s2","name":"东苑5号楼","distance":260,"serviceSubject":{"id":45269,"name":"天津工业大学"}}]}}"""
          "工大" ->
            """{"code":0,"data":{"storeList":[{"id":"s3","name":"软件园宿舍","distance":410,"serviceSubject":{"id":51001,"name":"工大-工大"}}]}}"""
          else ->
            """{"code":0,"data":{"storeList":[{"id":"s1","name":"西苑1号楼","distance":120,"serviceSubject":{"id":38057,"name":"天津工业大学.天津工业大学"}}]}}"""
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_radar"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchCampusRadarStores().getOrThrow()
      assertEquals(3, stores.size)
      assertEquals(
        setOf("天津工业大学.天津工业大学", "天津工业大学", "工大-工大"),
        stores.map { it.subjectName }.toSet(),
      )
      assertEquals(listOf("s1", "s2", "s3"), stores.map { it.storeId })
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchCampusRadarStores_paginatesAndFindsEastDormGongdaStoresAndFiltersOtherSchools() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val kw = request.requestUrl?.queryParameter("keyword").orEmpty()
        val page = request.requestUrl?.queryParameter("page")?.toIntOrNull() ?: 1
        val body = when {
          kw == "" && page == 1 -> {
            val items = (1..10).joinToString(",") { idx ->
              """{"id":"w$idx","name":"西苑${idx}号楼","distance":${100 + idx * 10},"serviceSubject":{"id":38057,"name":"天津工业大学.天津工业大学"}}"""
            }
            """{"code":0,"data":{"storeList":[$items]}}"""
          }
          kw == "" && page == 2 -> {
            """{"code":0,"data":{"storeList":[{"id":"other-school","name":"师大西门洗衣房","distance":50,"serviceSubject":{"id":99999,"name":"天津师范大学"}},{"id":"tgu-2","name":"西苑11号楼","distance":260,"serviceSubject":{"id":45269,"name":"天津工业大学"}}]}}"""
          }
          kw == "东苑" && page == 1 -> {
            """{"code":0,"data":{"storeList":[{"id":"gd-113","name":"东苑1-1-3","distance":620,"serviceSubject":{"id":51001,"name":"工大-工大"}},{"id":"gd-114","name":"东苑1-1-4","distance":640,"serviceSubject":{"id":51001,"name":"工大-工大"}}]}}"""
          }
          else -> """{"code":0,"data":{"storeList":[]}}"""
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_radar_east"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchCampusRadarStores().getOrThrow()
      val names = stores.map { it.storeName }.toSet()
      assertTrue("Must find 东苑1-1-3 under 工大-工大", names.contains("东苑1-1-3"))
      assertTrue("Must find 东苑1-1-4 under 工大-工大", names.contains("东苑1-1-4"))
      assertTrue("Must paginate page 2 to find 西苑11号楼", names.contains("西苑11号楼"))
      assertFalse("Must filter out neighboring universities", names.contains("师大西门洗衣房"))
      assertEquals(
        setOf("天津工业大学.天津工业大学", "天津工业大学", "工大-工大"),
        stores.map { it.subjectName }.toSet(),
      )
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun p0_qrRedirectRejectsSpoofedHostsAndPathSegmentsAreEncodedAndNanGuarded() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path == "/hop1" -> MockResponse()
            .setResponseCode(302)
            .addHeader("Location", "/hop2?cd=ok")
          path.startsWith("/hop2") -> MockResponse()
            .setResponseCode(302)
            .addHeader("Location", "https://ujing.attacker.example/steal")
          path.contains("/orders/") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"code":0,"data":null}""")
          path.contains("stores/near") -> MockResponse()
            .setResponseCode(200)
            .setBody("""{"code":0,"data":{"storeList":[{"id":"nan-1","name":"测试店","distance":"NaN"}]}}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_sec"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      // Spoofed domain containing "ujing" substring must never be followed.
      val spoofed = "https://ujing.attacker.example/abc"
      assertEquals(spoofed, client.resolveQrRedirectUrl(spoofed))
      assertEquals(0, server.requestCount)

      // Allowed host follows valid hop1 -> hop2, then blocks hop2 -> spoofed external domain.
      val resolved = client.resolveQrRedirectUrl(
        qrCode = server.url("/hop1").toString(),
        allowedRedirectHosts = setOf(server.hostName),
      )
      assertTrue(resolved.endsWith("/hop2?cd=ok"))

      // Path segment injection must be percent-encoded inside single segment.
      client.cancelWasherOrder("../evil/123").getOrThrow()
      val cancelReq = (0 until server.requestCount).map { server.takeRequest() }
        .last { it.requestUrl!!.encodedPath.contains("/orders/") }
      assertTrue(cancelReq.requestUrl!!.encodedPath.contains("..%2Fevil%2F123"))

      // NaN distance string must not crash with IllegalArgumentException.
      val stores = client.fetchNearStores().getOrThrow()
      assertEquals(1, stores.size)
      assertEquals(0, stores[0].distanceMeters)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun p1_distanceMetersVsKmAndCrossYearShowerOrderSorting() = runTest {
    val server = MockWebServer()
    // 1. stores/near with 35m integer, 0.35 fractional km, "1.2km" string, and 128.4m
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """
          {
            "code": 0,
            "data": {
              "storeList": [
                {"storeId":"s1","storeName":"近距离洗衣房","distance":35},
                {"storeId":"s2","storeName":"小数千米洗衣房","distance":0.35},
                {"storeId":"s3","storeName":"带单位千米洗衣房","distance":"1.2km"},
                {"storeId":"s4","storeName":"百米洗衣房","distance":128.4}
              ]
            }
          }
        """.trimIndent(),
      ),
    )
    // 2-4. shower/order/list (3 orderType calls) with 16-char date & cross-year Dec 2026 vs Jan 2027
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """
          {
            "code": 0,
            "data": [
              {"orderNo":"sh_old_dec","storeName":"西苑浴室","createdAt":"2026-12-28 21:30","payment":300,"statusRemark":"已完成"},
              {"orderNo":"sh_new_jan","storeName":"西苑浴室","createdAt":"2027-01-02 20:15","payment":350,"statusRemark":"已完成"}
            ]
          }
        """.trimIndent(),
      ),
    )
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":[]}"""))
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":0,"data":[]}"""))
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_p1"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchNearStores().getOrThrow()
      assertEquals(listOf(35, 350, 1200, 128), stores.map { it.distanceMeters })

      val showerOrders = client.fetchShowerOrders().getOrThrow()
      assertEquals(listOf("sh_new_jan", "sh_old_dec"), showerOrders.map { it.orderId })
      assertEquals("01-02 20:15", showerOrders[0].timeText)
      assertEquals("12-28 21:30", showerOrders[1].timeText)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun p2_fetchCampusRadarStores_convergesToAtMostFiveRequestsOnSinglePageMock() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val kw = request.requestUrl?.queryParameter("keyword").orEmpty()
        val body = when (kw) {
          "" ->
            """{"code":0,"data":{"storeList":[{"id":"s1","name":"西苑1号楼","distance":120,"serviceSubject":{"id":38057,"name":"天津工业大学.天津工业大学"}}]}}"""
          "东苑" ->
            """{"code":0,"data":{"storeList":[{"id":"s2","name":"东苑1-1-3","distance":520,"serviceSubject":{"id":51001,"name":"工大-工大"}}]}}"""
          "天津工业大学" ->
            """{"code":0,"data":{"storeList":[{"id":"s3","name":"西苑5号楼","distance":240,"serviceSubject":{"id":45269,"name":"天津工业大学"}}]}}"""
          else ->
            """{"code":0,"data":{"storeList":[]}}"""
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_p2_radar"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val stores = client.fetchCampusRadarStores().getOrThrow()
      assertEquals(3, stores.size)
      assertTrue("Expected <= 5 requests after 4-sweep convergence, got ${server.requestCount}", server.requestCount <= 5)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun realTiangongDryerCabinetParsesYuanPricesWorkModelAndTrustsLiveStatus() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = when {
          path.contains("/controlBox/devices/scan") ->
            """{"code":0,"message":"success","data":{"deviceId":"e39c00b0aacf0fde2b8a597a1342b4bc","createOrderEnabled":true,"status":0,"reason":""}}"""
          path.contains("/controlBox/devices/e39c00b0aacf0fde2b8a597a1342b4bc/info") ->
            """{"code":0,"message":"success","data":{"hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","macAddress":"ECC57F0F0F6D","no":"02","subDevice":[{"subDeviceId":"e39c00b0aacf0fde2b8a597a1342b4bc.1","status":"1","index":1,"subNo":"1","orderId":"0"},{"subDeviceId":"e39c00b0aacf0fde2b8a597a1342b4bc.2","status":"1","index":2,"subNo":"2","orderId":"0"}],"moduleType":1}}"""
          path.contains("/controlBox/devices/e39c00b0aacf0fde2b8a597a1342b4bc.1/status") ->
            """{"code":0,"message":"success","data":{"status":3,"reason":"设备正在运行中，请使用其他设备","orderId":0}}"""
          path.contains("/controlBox/devices/e39c00b0aacf0fde2b8a597a1342b4bc.2/status") ->
            """{"code":0,"message":"success","data":{"status":1,"reason":"","orderId":0}}"""
          path.contains("/controlBox/devices/e39c00b0aacf0fde2b8a597a1342b4bc.2/model") ->
            """{"code":0,"message":"success","data":{"device":{"no":"02","hubDeviceId":"e39c00b0aacf0fde2b8a597a1342b4bc","hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","index":2},"store":{"storeId":"60bed45d3cb52e5427000022","storeName":"东1吹风机-1","serviceSubjectName":"天津工业大学","serviceSubjectId":38057},"workModelId":175947,"workModels":[{"id":175945,"workModel":"快速","washPrice":0.2,"time":3,"promotionPrice":0,"isPromotion":0,"deadline":""},{"id":175946,"workModel":"普通","washPrice":0.4,"time":5,"promotionPrice":0,"isPromotion":0,"deadline":""},{"id":175947,"workModel":"超长","washPrice":0.7,"time":10,"promotionPrice":0.55,"isPromotion":1,"deadline":""}]}}"""
          else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_dryer_real"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val scan = client.scanDryer("https://q.ujing.com.cn/6d/index.html?cd=abc").getOrThrow()
      assertEquals("东1吹风机-1 · 02号电吹风", scan.deviceName)
      assertEquals("ECC57F0F0F6D", scan.macAddress)
      assertTrue(scan.createOrderEnabled)
      assertEquals("", scan.reason)
      // Auto-selects idle right port (.2) because left port (.1) is actively in use (status=3, orderId=0)
      assertEquals("e39c00b0aacf0fde2b8a597a1342b4bc.2", scan.subDeviceId)
      assertEquals(2, scan.subDevices.size)
      assertFalse(scan.subDevices[0].isIdle)
      assertEquals("设备正在运行中，请使用其他设备", scan.subDevices[0].reason)
      assertTrue(scan.subDevices[1].isIdle)
      assertEquals("", scan.subDevices[1].reason)
      // Models: workModel names + Yuan washPrice & promotionPrice -> Fen
      assertEquals(3, scan.models.size)
      assertEquals("快速", scan.models[0].name)
      assertEquals(3, scan.models[0].durationMinutes)
      assertEquals(20L, scan.models[0].priceFen)
      assertEquals("普通", scan.models[1].name)
      assertEquals(5, scan.models[1].durationMinutes)
      assertEquals(40L, scan.models[1].priceFen)
      assertEquals("超长", scan.models[2].name)
      assertEquals(10, scan.models[2].durationMinutes)
      assertEquals(55L, scan.models[2].priceFen)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun realTiangongDryerCabinetReportsBusyWhenAllSubStatusesReturnStatus3EvenWithZeroOrderId() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = when {
          path.contains("/controlBox/devices/scan") ->
            """{"code":0,"message":"success","data":{"deviceId":"b2101d329eb43a1337f8d4d6e9679e27","createOrderEnabled":true,"status":0,"reason":""}}"""
          path.contains("/controlBox/devices/b2101d329eb43a1337f8d4d6e9679e27/info") ->
            """{"code":0,"message":"success","data":{"hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","macAddress":"ECC57F0F0F0F","no":"01","subDevice":[{"subDeviceId":"b2101d329eb43a1337f8d4d6e9679e27.1","status":"1","index":1,"subNo":"1","orderId":"0"},{"subDeviceId":"b2101d329eb43a1337f8d4d6e9679e27.2","status":"1","index":2,"subNo":"2","orderId":"0"}],"moduleType":1}}"""
          path.contains("/controlBox/devices/b2101d329eb43a1337f8d4d6e9679e27.1/status") ->
            """{"code":0,"message":"success","data":{"status":3,"reason":"设备正在运行中，请使用其他设备","orderId":0}}"""
          path.contains("/controlBox/devices/b2101d329eb43a1337f8d4d6e9679e27.2/status") ->
            """{"code":0,"message":"success","data":{"status":3,"reason":"设备正在运行中，请使用其他设备","orderId":0}}"""
          path.contains("/controlBox/devices/b2101d329eb43a1337f8d4d6e9679e27.1/model") ->
            """{"code":0,"message":"success","data":{"device":{"no":"01","hubDeviceId":"b2101d329eb43a1337f8d4d6e9679e27","hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","index":1},"store":{"storeId":"60bed45d3cb52e5427000022","storeName":"东1吹风机-1","serviceSubjectName":"天津工业大学","serviceSubjectId":38057},"workModelId":175947,"workModels":[{"id":175945,"workModel":"快速","washPrice":0.2,"time":3,"promotionPrice":0,"isPromotion":0,"deadline":""},{"id":175946,"workModel":"普通","washPrice":0.4,"time":5,"promotionPrice":0,"isPromotion":0,"deadline":""},{"id":175947,"workModel":"超长","washPrice":0.7,"time":10,"promotionPrice":0,"isPromotion":0,"deadline":""}]}}"""
          else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_dryer_busy_real"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val scan = client.scanDryer("https://q.ujing.com.cn/6d/index.html?cd=real01").getOrThrow()
      assertEquals("东1吹风机-1 · 01号电吹风", scan.deviceName)
      assertEquals("ECC57F0F0F0F", scan.macAddress)
      assertFalse(scan.createOrderEnabled)
      assertEquals("设备正在运行中，请使用其他设备", scan.reason)
      assertEquals(2, scan.subDevices.size)
      assertFalse(scan.subDevices[0].isIdle)
      assertFalse(scan.subDevices[1].isIdle)
      assertEquals(3, scan.models.size)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun paymentArgumentsRetriesWithPayVersion2OnLowVersionError() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":1001,"message":"版本过低，请更新版本后重试","data":null}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":0,"message":"success","data":{"skipPay":true,"jumpToQuery":true}}""",
      ),
    )
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_pay_ver"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val args = client.fetchPaymentArguments(orderId = "ord-ver-1", channel = "ticketPay").getOrThrow()
      assertTrue(args.skipPay)
      assertTrue(args.jumpToQuery)

      val req1 = server.takeRequest()
      assertEquals("1", req1.requestUrl!!.queryParameter("payVersion"))
      assertEquals("2.4.21", req1.getHeader("x-app-version"))

      val req2 = server.takeRequest()
      assertEquals("2", req2.requestUrl!!.queryParameter("payVersion"))
      assertEquals("ord-ver-1", req2.requestUrl!!.queryParameter("orderId"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun cloudConnectedDryerCabinetAndExplicitFaultStatusStillTrustLiveStatus() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = when {
          path.contains("/controlBox/devices/scan") ->
            """{"code":0,"message":"success","data":{"deviceId":"hub-4g-01","createOrderEnabled":true,"status":0,"reason":""}}"""
          path.contains("/controlBox/devices/hub-4g-01/info") ->
            """{"code":0,"message":"success","data":{"hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","macAddress":"AA:BB:CC:DD:EE:01","no":"03","subDevice":[{"subDeviceId":"hub-4g-01.1","status":"1","index":1,"subNo":"1","orderId":"0"},{"subDeviceId":"hub-4g-01.2","status":"1","index":2,"subNo":"2","orderId":"0"}],"moduleType":7}}"""
          path.contains("/controlBox/devices/hub-4g-01.1/status") ->
            """{"code":0,"message":"success","data":{"status":3,"reason":"设备正在运行中，请使用其他设备","orderId":0}}"""
          path.contains("/controlBox/devices/hub-4g-01.2/status") ->
            """{"code":0,"message":"success","data":{"status":2,"reason":"设备维护中","orderId":0}}"""
          path.contains("/controlBox/devices/hub-4g-01.1/model") ->
            """{"code":0,"message":"success","data":{"device":{"no":"03","hubDeviceId":"hub-4g-01","hubDeviceTypeId":1,"hubDeviceTypeName":"电吹风","index":1},"store":{"storeId":"st-4g","storeName":"东5吹风机-4G","serviceSubjectName":"天津工业大学","serviceSubjectId":38057},"workModels":[{"id":175945,"workModel":"快速","washPrice":0.2,"time":3,"promotionPrice":0,"isPromotion":0,"deadline":""}]}}"""
          else -> return MockResponse().setResponseCode(404)
        }
        return MockResponse().setResponseCode(200).setBody(body)
      }
    }
    server.start()
    try {
      val vault = InMemoryVault(mapOf(VaultKeys.UJING_ACCESS_TOKEN to "tok_dryer_4g"))
      val client = UjingClient(OkHttpClient(), vault, server.url("/api/v1/").toString())

      val scan = client.scanDryer("DRYER_QR_4G").getOrThrow()
      assertFalse(scan.createOrderEnabled)
      assertEquals("设备正在运行中，请使用其他设备", scan.reason)
      assertFalse(scan.subDevices[0].isIdle)
      assertEquals(3, scan.subDevices[0].status)
      assertFalse(scan.subDevices[1].isIdle)
      assertEquals(2, scan.subDevices[1].status)
      assertEquals("设备维护中", scan.subDevices[1].reason)
    } finally {
      server.shutdown()
    }
  }
}
