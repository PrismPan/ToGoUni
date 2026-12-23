package com.togouni.connector.wxykt

import com.togouni.core.model.MoneyFen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.time.LocalDate

class WxyktClientTest {

  @Test
  fun loginWalletPayCodeAndProbe_fullFlowOverMockServer() = runTest {
    val server = MockWebServer()
    // 1. keyboard
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"uuid":"u-1234","numberKeyboard":"9876543210","lowerLetterKeyboard":"mnbvcxzlkjhgfdsapoiuytrewq","upperLetterKeyboard":"MNBVCXZLKJHGFDSAPOIUYTREWQ","symbolKeyboard":"_\"^;${'$'}'%`|+:.#@&~?><,!/}{][-\\*"}}""",
      ),
    )
    // 2. oauth/token
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"access_token":"mock_jwt_70d","expires_in":6047999,"name":"测试同学"}""",
      ),
    )
    // 3. getCampusCards
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"retcode":"0","card":[{"account":"8888","cardname":"学生卡","db_balance":5200,"unsettle_amount":300,"elec_accamt":1000,"lostflag":0,"freezeflag":0,"voucherStatus":0}]}}""",
      ),
    )
    // 4. personal/turnover
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"records":[{"pid":"p1","orderId":"o1","tranamt":1250,"cardBalance":5200,"typeFrom":"2","turnoverType":"二维码支付","toMerchant":"西苑食堂","jndatetimeStr":"2026-12-08 12:00:00"}]}}""",
      ),
    )
    // 5. statistics/turnover/count
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"income":10000.0,"expenses":24500.0}}""",
      ),
    )
    // 6. codebarPayinfo
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":[{"account":"8888","payacc":"###","paytype":"1"}]}""",
      ),
    )
    // 7. batchGetBarCodeGet
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"retcode":"0","expires":17280,"barcode":["40000000000000000001","40000000000000000002"]}}""",
      ),
    )
    // 8. feeitemid=468 probe (rejected -> requires WeChat)
    server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":500,"msg":"未授权"}"""))

    server.start()
    try {
      val client = WxyktClient(
        httpClient = OkHttpClient(),
        baseUrl = server.url("").toString(),
        clockMs = { 1_700_000_000_000L },
      )

      val login = client.login("20260001", "012345").getOrThrow()
      assertEquals("mock_jwt_70d", login.accessToken)
      assertEquals(6047999L, login.expiresInSeconds)

      val bundle = client.fetchWalletAndTurnover(login.accessToken, LocalDate.of(2026, 12, 8)).getOrThrow()
      assertEquals("¥55.00", bundle.wallet.availableCardBalance.formatYuan())
      assertEquals(1, bundle.transactions.size)
      assertFalse(bundle.transactions.first().isIncome)
      assertEquals("¥245.00", bundle.monthlyStats!!.expenses.formatYuan())

      val batch = client.fetchPayCodeBatch(login.accessToken).getOrThrow()
      assertEquals(2, batch.barcodes.size)
      assertEquals("40000000000000000001", batch.activeCodeAt(1_700_000_005_000L, 0))
      // Advance immediately on manual/POS invalidation even when batch age >= 60s
      assertEquals("40000000000000000002", batch.activeCodeAt(1_700_000_005_000L, 1))
      assertEquals("40000000000000000002", batch.activeCodeAt(1_700_000_065_000L, 0))
      assertEquals(null, batch.activeCodeAt(1_700_000_065_000L, 1))

      val probe = client.probeElectricityFee468(login.accessToken).getOrThrow()
      assertFalse(probe.h5QuerySupported)

      // Inspect outgoing requests
      server.takeRequest() // keyboard
      val tokenReq = server.takeRequest()
      assertTrue(tokenReq.getHeader("Authorization")!!.startsWith("Basic "))
      val decodedForm = URLDecoder.decode(tokenReq.body.readUtf8(), "UTF-8")
      assertTrue(decodedForm.contains("password=987654\$1\$u-1234"))
      val cardsReq = server.takeRequest()
      assertEquals("bearer mock_jwt_70d", cardsReq.getHeader("synjones-auth"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun payCodeSocket_parsesSubscriptionAndSettlementReceipt() {
    val sub = PayCodeSocketClient.buildSubscriptionFrame("40000000000000000001")
    assertTrue(sub.contains(""""userId":"40000000000000000001""""))
    assertTrue(sub.contains(""""module":"qrcode_ykt""""))

    val push = """{"code":200,"data":{"content":"{\"tranamt\":1450,\"payName\":\"东苑二楼餐费\",\"orderId\":\"ORD99\",\"jndatetimeStr\":\"2026-12-08 18:10:00\"}"}}"""
    val receipt = PayCodeSocketClient.parseSettlementMessage(push)
    assertNotNull(receipt)
    assertEquals(MoneyFen(1450), receipt!!.amount)
    assertEquals("东苑二楼餐费", receipt.payName)
    assertEquals("ORD99", receipt.orderId)
  }

  @Test
  fun fetchWallet_throwsSessionExpiredOn401() = runTest {
    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401,"message":"token expired"}"""))
    server.start()
    try {
      val client = WxyktClient(OkHttpClient(), baseUrl = server.url("").toString())
      val res = client.fetchWalletAndTurnover("expired_token")
      assertTrue(res.isFailure)
      assertTrue(res.exceptionOrNull() is WxyktSessionExpiredException)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun queryElectricityStep_cascadesSelectToFinalIecAndHandlesServerErrors() = runTest {
    val server = MockWebServer()
    // Step 0: level=0 select -> returns total levels (unsorted) + campus options
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"map":{"moreImpl":false,"total":[{"level":2,"code":"room","name":"房间"},{"level":1,"code":"building","name":"楼栋"}],"data":[{"value":"B01","name":"西苑1号楼"},{"value":"B02","name":"东苑2号楼"}]}}""",
      ),
    )
    // Step 1: level=1 select -> returns room options
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"map":{"data":[{"value":"101","name":"101室"}]}}""",
      ),
    )
    // Step 2: level=2 IEC -> returns showData + iectranamt
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"map":{"showData":{"信息":"西苑1号楼 101室","剩余电量":"42.50度"},"iectranamt":"21.25","data":{"roomid":"101"}}}""",
      ),
    )
    // Error case: code != 200
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":500,"msg":"未授权，请先授权"}""",
      ),
    )
    // Edge case: array showData containing JsonNull value and non-primitive fields must not crash
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"map":{"showData":[{"name":"剩余电量","value":"18.0度"},{"name":"备注","value":null}],"money":{}}}""",
      ),
    )
    server.start()
    try {
      val client = WxyktClient(OkHttpClient(), baseUrl = server.url("").toString())

      val step0 = client.queryElectricityStep("jwt_tok", level = 0, isFinalIec = false).getOrThrow()
      assertEquals(listOf("building", "room"), step0.levels.map { it.code })
      assertEquals(2, step0.options.size)
      assertEquals("西苑1号楼", step0.options.first().name)

      val step1 = client.queryElectricityStep(
        token = "jwt_tok",
        level = 1,
        selectedParams = mapOf("building" to "B01"),
        isFinalIec = false,
      ).getOrThrow()
      assertEquals(1, step1.options.size)
      assertEquals("101", step1.options.first().value)

      val finalStep = client.queryElectricityStep(
        token = "jwt_tok",
        level = 2,
        selectedParams = mapOf("building" to "B01", "room" to "101"),
        isFinalIec = true,
      ).getOrThrow()
      assertEquals("42.50度", finalStep.summaryValue)
      assertEquals("42.50度", finalStep.details["剩余电量"])
      assertEquals("21.25", finalStep.details["参考金额"])

      val errRes = client.queryElectricityStep("jwt_tok", level = 0, isFinalIec = false)
      assertTrue(errRes.isFailure)
      assertTrue(errRes.exceptionOrNull() is WxyktElectricityException)
      assertEquals("未授权，请先授权", errRes.exceptionOrNull()?.message)

      val nullSafeStep = client.queryElectricityStep("jwt_tok", level = 2, isFinalIec = true).getOrThrow()
      assertEquals("18.0度", nullSafeStep.summaryValue)
      assertEquals(mapOf("剩余电量" to "18.0度"), nullSafeStep.details)

      // Verify outgoing form fields & auth header
      val req0 = server.takeRequest()
      assertEquals("bearer jwt_tok", req0.getHeader("synjones-auth"))
      val form0 = URLDecoder.decode(req0.body.readUtf8(), "UTF-8")
      assertTrue(form0.contains("feeitemid=468"))
      assertTrue(form0.contains("type=select"))
      assertTrue(form0.contains("level=0"))

      server.takeRequest()
      val req2 = server.takeRequest()
      val form2 = URLDecoder.decode(req2.body.readUtf8(), "UTF-8")
      assertTrue(form2.contains("type=IEC"))
      assertTrue(form2.contains("level=2"))
      assertTrue(form2.contains("building=B01"))
      assertTrue(form2.contains("room=101"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun fetchAuthCodeBatch_sendsAuthCodeTypeAndElectricityFormatsKwhUnit() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"retcode":"0","card":[{"account":"20260001","cardname":"学生卡","db_balance":5000,"unsettle_amount":0,"elec_accamt":0}]}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"success":true,"data":{"retcode":"0","expires":17280,"barcode":["99001122334455667788","99001122334455667789"]}}""",
      ),
    )
    server.enqueue(
      MockResponse().setResponseCode(200).setBody(
        """{"code":200,"map":{"showData":{"剩余电量":"102.29"},"data":{"roomid":"501"}}}""",
      ),
    )
    server.start()
    try {
      val client = WxyktClient(OkHttpClient(), baseUrl = server.url("").toString())
      val authBatch = client.fetchAuthCodeBatch("tok_id").getOrThrow()
      assertEquals(2, authBatch.barcodes.size)
      assertEquals("99001122334455667788", authBatch.barcodes.first())

      val step = client.queryElectricityStep("tok_id", level = 2, isFinalIec = true).getOrThrow()
      assertEquals("102.29 度", step.summaryValue)

      server.takeRequest() // getCampusCards
      val authReq = server.takeRequest()
      assertEquals("authCode", authReq.requestUrl!!.queryParameter("codeType"))
      assertEquals("20260001", authReq.requestUrl!!.queryParameter("account"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun signChargeOrderParams_andAutoSubmitHtml_matchOfficialSha256Contract() {
    val signed = WxyktClient.signChargeOrderParams(
      params = mapOf("feeitemid" to "468", "tranamt" to "50"),
      appId = "56321",
      secretKey = "TEST_SECRET",
      timestamp = "20261210130000",
      nonce = "abc123",
    )
    assertEquals("56321", signed["APP_ID"])
    assertEquals("SHA256", signed["SIGN_TYPE"])
    assertEquals(64, signed["SIGN"]?.length)
    assertTrue(signed["SIGN"]!!.all { it in '0'..'9' || it in 'A'..'F' })

    val html = WxyktClient.buildAutoSubmitOrderHtml(
      "http://wxykt.tiangong.edu.cn/charge/order/thirdOrder",
      signed + ("third_party" to """{"room":"501"}"""),
      rawToken = "bearer jwt_raw_123",
    )
    assertTrue(html.contains("method=\"post\""))
    assertTrue(html.contains("&quot;room&quot;:&quot;501&quot;"))
    assertTrue(html.contains("""sessionStorage.setItem("access_token", "jwt_raw_123")"""))
    assertFalse(html.contains("bearer jwt_raw_123\""))
  }

  @Test
  fun normalizePaymentCashierUrl_stripsDuplicateBearerAndEnforcesH5AccessSource() {
    val stripped = WxyktClient.normalizePaymentCashierUrl(
      locationUrl = "http://wxykt.tiangong.edu.cn/payment/?orderid=ORD99&synjones-auth=bearer%20abc.def.ghi&wxAgentType=pc&synAccessSource=pc",
      rawToken = "bearer abc.def.ghi",
    )
    assertTrue(stripped.contains("orderid=ORD99"))
    assertTrue(stripped.contains("synjones-auth=abc.def.ghi"))
    assertTrue(stripped.contains("wxAgentType=h5"))
    assertTrue(stripped.contains("synAccessSource=h5"))
    assertFalse(stripped.contains("bearer"))
    assertFalse(stripped.contains("=pc"))

    val enriched = WxyktClient.normalizePaymentCashierUrl(
      locationUrl = "/payment/?orderid=ORD100",
      rawToken = "tok_clean_42",
    )
    assertEquals(
      "http://wxykt.tiangong.edu.cn/payment/?orderid=ORD100&synjones-auth=tok_clean_42&wxAgentType=h5&synAccessSource=h5",
      enriched,
    )
  }

  @Test
  fun prepareElectricityRechargeCheckout_resolves302PaymentAndSupportsTwoDecimalCents() = runTest {
    val server = MockWebServer()
    server.enqueue(MockResponse().setBody("""{"show":"choose"}"""))
    server.enqueue(
      MockResponse().setBody(
        """{"code":200,"map":{"showData":{"剩余电量":"88.50"},"data":{"room":"501"}}}""",
      ),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/payment/?orderid=ORD777&synjones-auth=bearer%20jwt_ok&wxAgentType=pc"),
    )
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      // Reject sub-cent / zero amount
      val zeroRes = client.prepareElectricityRechargeCheckout(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "501"),
        roomLabel = "东苑5号楼 501",
        amountYuan = "0.00",
      )
      assertTrue(zeroRes.isFailure)

      val checkout = client.prepareElectricityRechargeCheckout(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "501"),
        roomLabel = "东苑5号楼 501",
        amountYuan = "0.01",
      ).getOrThrow()

      assertEquals("0.01", checkout.amountYuan)
      assertTrue(checkout.autoSubmitHtml.contains("""sessionStorage.setItem("access_token", "jwt_ok")"""))
      assertTrue(checkout.autoSubmitHtml.contains("orderid=ORD777"))
      assertTrue(checkout.autoSubmitHtml.contains("synjones-auth=jwt_ok"))
      assertTrue(checkout.autoSubmitHtml.contains("wxAgentType=h5"))
      assertTrue(checkout.autoSubmitHtml.contains("synAccessSource=h5"))
      assertFalse(checkout.autoSubmitHtml.contains("bearer%20jwt_ok"))
      assertFalse(checkout.autoSubmitHtml.contains("wxAgentType=pc"))
      server.takeRequest() // singleFeeitem
      server.takeRequest() // getThirdData
      val orderBody = server.takeRequest().body.readUtf8()
      assertTrue("thirdOrder must send source=app so server redirects to mobile /payment/", orderBody.contains("source=app"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun normalizePaymentCashierUrl_sanitizesHashFragmentParamsAndPreservesProbedAgentType() {
    val normalized = WxyktClient.normalizePaymentCashierUrl(
      locationUrl = "http://wxykt.tiangong.edu.cn/payment/#/confirmPay?orderid=ORD88&synjones-auth=bearer%20raw.jwt.val&wxAgentType=pc&synAccessSource=pc",
      rawToken = "bearer raw.jwt.val",
      agentType = "app",
    )
    assertTrue(normalized.contains("wxAgentType=app"))
    assertTrue(normalized.contains("synAccessSource=app"))
    assertTrue(normalized.contains("#/confirmPay?"))
    assertTrue(normalized.contains("synjones-auth=raw.jwt.val"))
    assertFalse(normalized.contains("bearer"))
    assertFalse(normalized.contains("=pc"))

    val rescuedFromPc = WxyktClient.normalizePaymentCashierUrl(
      locationUrl = "http://wxykt.tiangong.edu.cn/payment-pc?orderid=ORD_PC_1&token=raw_jwt_pc",
      rawToken = "raw_jwt_pc",
    )
    assertTrue(rescuedFromPc.startsWith("http://wxykt.tiangong.edu.cn/payment/?"))
    assertFalse(rescuedFromPc.contains("/payment-pc"))
    assertTrue(rescuedFromPc.contains("orderid=ORD_PC_1"))
    assertTrue(rescuedFromPc.contains("wxAgentType=h5"))
  }

  @Test
  fun prepareElectricityRechargeCheckout_autoProbesWorkingAgentType() = runTest {
    val server = MockWebServer()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") ->
            MockResponse().setBody("""{"show":"choose"}""")
          path.contains("/charge/feeitem/getThirdData") ->
            MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"55.00"},"data":{"room":"501"}}}""")
          path.contains("/charge/order/thirdOrder") ->
            MockResponse()
              .setResponseCode(302)
              .addHeader("Location", "/payment/#/confirmPay?orderid=ORD_AUTO_1&synjones-auth=bearer%20jwt_probe&wxAgentType=pc")
          path.contains("/charge/pay/getpayinfo") ->
            MockResponse().setBody("""{"code":200,"payList":[{"payid":"2","code":"WXPay","name":"微信"},{"payid":"1","code":"CARD","name":"卡账户","chooseAccount":false}]}""")
          path.contains("/blade-pay/pay") -> {
            val src = request.getHeader("synAccessSource").orEmpty()
            if (src == "app") {
              MockResponse().setBody("""{"code":200,"msg":"ok","data":{"accountno":"20260001","balance":"120.50"}}""")
            } else {
              MockResponse().setResponseCode(401).setBody("""{"code":4030,"message":"服务大厅未授权(1)"}""")
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      val checkout = client.prepareElectricityRechargeCheckout(
        token = "jwt_probe",
        totalLevels = 2,
        selectedParams = mapOf("room" to "501"),
        roomLabel = "东苑1号楼 501",
        amountYuan = "1.25",
        probeCashierAgentType = true,
      ).getOrThrow()

      assertEquals("1.25", checkout.amountYuan)
      assertTrue(checkout.autoSubmitHtml.contains("""sessionStorage.setItem("agentType", "app")"""))
      assertTrue(checkout.autoSubmitHtml.contains("wxAgentType=app"))
      assertTrue(checkout.autoSubmitHtml.contains("synAccessSource=app"))
      assertFalse(checkout.autoSubmitHtml.contains("wxAgentType=pc"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun diagnoseElectricityCardPay_probesBothSourcesCancelsAllOrdersAndRedactsSecrets() = runTest {
    val server = MockWebServer()
    val canceledOrderIds = mutableListOf<String>()
    val fakeJwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIyMDI2MDAwMSJ9.signatureSecretTokenVal"
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = request.body.readUtf8()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") ->
            MockResponse().setBody("""{"show":"choose"}""")
          path.contains("/charge/feeitem/getThirdData") ->
            MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"42.00"},"data":{"room":"501"}}}""")
          path.contains("/charge/order/thirdOrder") -> {
            val oid = if (body.contains("source=app")) "ORD_DIAG_APP_9001" else "ORD_DIAG_H5_9002"
            MockResponse()
              .setResponseCode(302)
              .addHeader("Location", "/payment/?orderid=$oid&synjones-auth=bearer%20$fakeJwt&wxAgentType=pc")
          }
          path.contains("/charge/pay/getpayinfo") ->
            MockResponse().setBody("""{"code":200,"payList":[{"payid":"1","code":"CARD","name":"卡账户","chooseAccount":false}]}""")
          path.contains("/blade-pay/pay") -> {
            val src = request.getHeader("synAccessSource").orEmpty()
            if (src == "wechat-mp") {
              MockResponse().setBody("""{"code":200,"msg":"ok","data":{"accountno":"202612345678","balance":"0.01"}}""")
            } else {
              MockResponse().setResponseCode(401).setBody("""{"code":4030,"message":"服务大厅未授权(1)"}""")
            }
          }
          path.contains("/charge/order/deleteOrder") -> {
            val m = Regex("""(?:"orderid"\s*:\s*"([^"]+)"|orderid=([^&]+))""").find(body)
            val oid = m?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
              ?: m?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
            if (oid != null) canceledOrderIds += oid
            MockResponse().setBody("""{"code":200,"msg":"已取消"}""")
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      val report = client.diagnoseElectricityCardPay(
        token = fakeJwt,
        totalLevels = 2,
        selectedParams = mapOf("room" to "501"),
        roomLabel = "天津工业大学 东苑1号楼 501",
      ).getOrThrow()

      assertEquals(listOf("ORD_DIAG_APP_9001", "ORD_DIAG_H5_9002"), canceledOrderIds)
      assertTrue(report.contains("thirdOrder source=app"))
      assertTrue(report.contains("thirdOrder source=h5"))
      assertTrue(report.contains("deleteOrder #1"))
      assertTrue(report.contains("deleteOrder #2"))
      assertTrue(report.contains("src='wechat-mp',auth=true): HTTP 200 code=200"))
      assertFalse("Must redact raw JWT", report.contains("signatureSecretTokenVal"))
      assertFalse("Must redact long account numbers", report.contains("202612345678"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun payElectricityByCardAccount_commitsEncodedPinWithSignedCardTsmPayload() = runTest {
    val server = MockWebServer()
    val recordedPayBodies = mutableListOf<String>()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = request.body.readUtf8()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") ->
            MockResponse().setBody("""{"show":"choose"}""")
          path.contains("/charge/feeitem/getThirdData") ->
            MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"97.01"},"data":{"room":"2515"}}}""")
          path.contains("/charge/order/thirdOrder") -> {
            assertTrue(body.contains("source=app"))
            assertTrue(body.contains("tranamt=0.01"))
            MockResponse()
              .setResponseCode(302)
              .addHeader("Location", "http://wxykt.tiangong.edu.cn/payment/?orderid=ORD_NATIVE_2741&token=jwt_ok")
          }
          path.contains("/charge/pay/getpayinfo") ->
            MockResponse().setBody(
              """{"code":200,"payList":[{"payid":"65","code":"CARDTSM","name":"卡账户","chooseAccount":false},{"payid":"121","code":"TSM","name":"微信","chooseAccount":false}]}""",
            )
          path.contains("/berserker-secure/keyboard") -> {
            assertTrue(path.contains("type=Number"))
            assertTrue(path.contains("order=0"))
            MockResponse().setBody(
              """{"code":200,"data":{"uuid":"kb-uuid-99","numberKeyboard":"9876543210"}}""",
            )
          }
          path.contains("/blade-pay/pay") -> {
            val decoded = URLDecoder.decode(body, "UTF-8")
            recordedPayBodies += decoded
            if (!decoded.contains("pwdType=1")) {
              MockResponse().setBody(
                """{"code":200,"msg":"操作成功","data":{"accountno":"100234","orderid":"ORD_NATIVE_2741"}}""",
              )
            } else {
              MockResponse().setBody("""{"code":200,"msg":"支付成功","data":"ORD_NATIVE_2741"}""")
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      // Reject non-6-digit PIN before any network call
      assertTrue(
        client.payElectricityByCardAccount(
          token = "jwt_ok",
          totalLevels = 2,
          selectedParams = mapOf("room" to "2515"),
          roomLabel = "东苑5号楼 2515",
          amountYuan = "0.01",
          cardPin = "1234",
        ).isFailure,
      )

      val res = client.payElectricityByCardAccount(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "2515"),
        roomLabel = "东苑5号楼 2515",
        amountYuan = "0.01",
        cardPin = "012345",
      ).getOrThrow()

      assertEquals("ORD_NATIVE_2741", res.orderId)
      assertEquals("0.01", res.amountYuan)
      assertFalse(res.isAsyncPending)
      assertEquals(2, recordedPayBodies.size)
      val commitBody = recordedPayBodies[1]
      // With numberKeyboard="9876543210", "012345" maps to "987654"
      assertTrue(commitBody.contains("password=1\$1\$987654\$1\$kb-uuid-99"))
      assertTrue(commitBody.contains("pwdType=1"))
      assertTrue(commitBody.contains("accountno=100234"))
      assertTrue(commitBody.contains("paytype=CARDTSM"))
      assertTrue(commitBody.contains("paytypeid=65"))
      assertTrue(commitBody.contains("SIGN="))
      assertEquals(
        "alipays://platformapi/startapp?appId=2021002134618431&page=pages%2Frecargar%2Frecargar",
        WxyktClient.ALIPAY_CARD_RECHARGE_SCHEME,
      )
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun prepareAndCommitNativeElectricityCardPay_reusesPrewarmedOrderAndRefreshesKeyboard() = runTest {
    val server = MockWebServer()
    var keyboardHits = 0
    val commitBodies = mutableListOf<String>()
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = request.body.readUtf8()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") -> MockResponse().setBody("""{"show":"choose"}""")
          path.contains("/charge/feeitem/getThirdData") -> MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"80.00"},"data":{"room":"2515"}}}""")
          path.contains("/charge/order/thirdOrder") -> MockResponse().setResponseCode(302).addHeader("Location", "/payment/?orderid=ORD_PREWARM_88")
          path.contains("/charge/pay/getpayinfo") -> MockResponse().setBody("""{"code":200,"payList":[{"payid":"65","code":"CARDTSM","name":"卡账户"}]}""")
          path.contains("/berserker-secure/keyboard") -> {
            keyboardHits++
            val uuid = "kb-pre-$keyboardHits"
            MockResponse().setBody("""{"code":200,"data":{"uuid":"$uuid","numberKeyboard":"0123456789"}}""")
          }
          path.contains("/blade-pay/pay") -> {
            val decoded = URLDecoder.decode(body, "UTF-8")
            if (!decoded.contains("pwdType=1")) {
              MockResponse().setBody("""{"code":200,"data":{"accountno":"100888"}}""")
            } else {
              commitBodies += decoded
              MockResponse().setBody("""{"code":200,"msg":"支付成功","data":"ORD_PREWARM_88"}""")
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      val prepared = client.prepareNativeElectricityCardPay(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "2515"),
        roomLabel = "东苑5号楼 2515",
        amountYuan = "20",
      ).getOrThrow()
      assertEquals("ORD_PREWARM_88", prepared.orderId)
      assertEquals("100888", prepared.accountNo)
      assertEquals("kb-pre-1", prepared.keyboard.uuid)

      val refreshed = client.refreshPreparedElectricityKeyboard("jwt_ok", prepared).getOrThrow()
      assertEquals("kb-pre-2", refreshed.keyboard.uuid)

      val committed = client.commitPreparedElectricityCardPay("jwt_ok", refreshed, "123456").getOrThrow()
      assertEquals("ORD_PREWARM_88", committed.orderId)
      assertEquals(1, commitBodies.size)
      assertTrue(commitBodies.first().contains("password=1\$1\$123456\$1\$kb-pre-2"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun payElectricityByCardAccount_surfacesWrongPinAndAsyncPendingWithoutSessionExpiry() = runTest {
    val server = MockWebServer()
    var commitAttempt = 0
    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
      override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = request.body.readUtf8()
        return when {
          path.contains("/charge/feeitem/singleFeeitem") ->
            MockResponse().setBody("""{"show":"choose"}""")
          path.contains("/charge/feeitem/getThirdData") ->
            MockResponse().setBody("""{"code":200,"map":{"showData":{"剩余电量":"50.00"},"data":{"room":"2515"}}}""")
          path.contains("/charge/order/thirdOrder") ->
            MockResponse().setResponseCode(302).addHeader("Location", "/payment/?orderid=ORD_ASYNC_1")
          path.contains("/charge/pay/getpayinfo") ->
            MockResponse().setBody("""{"code":200,"payList":[{"payid":"65","code":"CARDTSM","name":"卡账户"}]}""")
          path.contains("/berserker-secure/keyboard") ->
            MockResponse().setBody("""{"code":200,"data":{"uuid":"kb-2","numberKeyboard":"0123456789"}}""")
          path.contains("/blade-pay/pay") -> {
            val decoded = URLDecoder.decode(body, "UTF-8")
            if (!decoded.contains("pwdType=1")) {
              MockResponse().setBody("""{"code":200,"data":{"accountData":["888001"]}}""")
            } else {
              commitAttempt++
              if (commitAttempt == 1) {
                MockResponse().setBody("""{"code":400,"msg":"支付密码错误"}""")
              } else {
                MockResponse().setBody("""{"code":200,"msg":"处理中","data":{"asyn":true}}""")
              }
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
    try {
      val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = server.url("/").toString())
      val wrongPinRes = client.payElectricityByCardAccount(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "2515"),
        roomLabel = "东苑5号楼 2515",
        amountYuan = "10",
        cardPin = "654321",
      )
      assertTrue(wrongPinRes.isFailure)
      assertTrue(wrongPinRes.exceptionOrNull() is WxyktElectricityException)
      assertFalse(wrongPinRes.exceptionOrNull() is WxyktSessionExpiredException)
      assertEquals("支付密码错误", wrongPinRes.exceptionOrNull()?.message)

      val asyncRes = client.payElectricityByCardAccount(
        token = "jwt_ok",
        totalLevels = 2,
        selectedParams = mapOf("room" to "2515"),
        roomLabel = "东苑5号楼 2515",
        amountYuan = "10",
        cardPin = "123456",
      ).getOrThrow()
      assertTrue(asyncRes.isAsyncPending)
      assertEquals("10", asyncRes.amountYuan)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun p0_amountValidationRejectsNanScientificAndExtraDecimalsAndRedirectRejectsCrossHost() {
    assertNull(WxyktClient.parseValidatedAmountYuan("NaN"))
    assertNull(WxyktClient.parseValidatedAmountYuan("Infinity"))
    assertNull(WxyktClient.parseValidatedAmountYuan("1e2"))
    assertNull(WxyktClient.parseValidatedAmountYuan("10.005"))
    assertNull(WxyktClient.parseValidatedAmountYuan("0"))
    assertNull(WxyktClient.parseValidatedAmountYuan("2000.01"))
    assertEquals("50", WxyktClient.parseValidatedAmountYuan("50.00"))
    assertEquals("50.10", WxyktClient.parseValidatedAmountYuan("50.10"))
    assertEquals("0.01", WxyktClient.parseValidatedAmountYuan("0.01"))

    // Same-origin relative, same-host http->https upgrade allowed; cross-host & protocol-relative blocked.
    assertNotNull(
      WxyktClient.resolveSameOriginLocation(
        location = "/payment/?orderid=123",
        baseUrl = "http://wxykt.tiangong.edu.cn",
      ),
    )
    assertNotNull(
      WxyktClient.resolveSameOriginLocation(
        location = "https://wxykt.tiangong.edu.cn/payment/?orderid=123",
        baseUrl = "http://wxykt.tiangong.edu.cn",
      ),
    )
    assertNull(
      WxyktClient.resolveSameOriginLocation(
        location = "https://evil.example/payment/?orderid=123",
        baseUrl = "http://wxykt.tiangong.edu.cn",
      ),
    )
    assertNull(
      WxyktClient.resolveSameOriginLocation(
        location = "//evil.example/payment/?orderid=123",
        baseUrl = "http://wxykt.tiangong.edu.cn",
      ),
    )

    // buildPortalWebUrl preserves Vue hash-router fragment query while URL-encoding token.
    val client = WxyktClient(httpClient = OkHttpClient(), baseUrl = "http://wxykt.tiangong.edu.cn")
    val hashUrl = client.buildPortalWebUrl(WxyktClient.DEFAULT_ELECTRICITY_PORTAL_PATH, "bearer a+b/c=1")
    assertTrue(hashUrl.startsWith("http://wxykt.tiangong.edu.cn/charge-pc/#/pays/468?"))
    assertTrue(hashUrl.contains("synjones-auth=a%2Bb%2Fc%3D1"))
    assertFalse(hashUrl.contains("bearer"))
  }

  @Test
  fun p2_payCodeSocketClient_subscribesOnOpenAndClosePreventsReconnect() = runBlocking {
    val server = MockWebServer()
    val receivedFrame = AtomicReference<String?>(null)
    val frameLatch = CountDownLatch(1)
    server.enqueue(
      MockResponse().withWebSocketUpgrade(
        object : WebSocketListener() {
          override fun onMessage(webSocket: WebSocket, text: String) {
            receivedFrame.set(text)
            frameLatch.countDown()
          }

          override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
          }
        },
      ),
    )
    server.start()
    val wsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val httpClient = OkHttpClient()
    val socketClient = PayCodeSocketClient(
      httpClient = httpClient,
      wsUrl = server.url("/ws/payCode").toString().replaceFirst("http://", "ws://"),
    )
    try {
      socketClient.connect(wsScope, "40000000000000000001")
      assertTrue("Expected subscription frame on open", frameLatch.await(5, TimeUnit.SECONDS))
      assertEquals(
        PayCodeSocketClient.buildSubscriptionFrame("40000000000000000001"),
        receivedFrame.get(),
      )
      assertEquals(PaySocketState.CONNECTED, socketClient.state.value)

      socketClient.close()
      assertEquals(PaySocketState.DISCONNECTED, socketClient.state.value)
      delay(250)
      assertEquals("close() must prevent any reconnect attempt", 1, server.requestCount)
    } finally {
      socketClient.close()
      wsScope.cancel()
      server.shutdown()
      httpClient.dispatcher.executorService.shutdown()
      httpClient.connectionPool.evictAll()
    }
  }
}
