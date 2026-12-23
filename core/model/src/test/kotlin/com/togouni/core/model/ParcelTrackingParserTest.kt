package com.togouni.core.model

import com.togouni.core.model.protocol.ParcelTrackingOutcomeKind
import com.togouni.core.model.protocol.ParcelTrackingParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelTrackingParserTest {

  @Test
  fun parseBaiduJsonpAndPromoteStationArrivalToAtStation() {
    val jsonp = """
      /**/jQuery12345({
        "status": "0",
        "msg": "success",
        "data": {
          "info": {
            "com": "yuantong",
            "comName": "圆通速递",
            "state": "3",
            "context": [
              {
                "time": "1771401234",
                "desc": "您的快件已到达天津工业大学体育场西侧菜鸟驿站代收，取件码：12-3-4567"
              },
              {
                "ftime": "2026-12-20 08:30:00",
                "desc": "天津市西青区派件员正在派送中"
              }
            ]
          }
        }
      });
    """.trimIndent()

    val outcome = ParcelTrackingParser.parseBaiduExpressResponse(jsonp, ParcelCarrier.UNKNOWN)
    assertEquals(ParcelTrackingOutcomeKind.SUCCESS, outcome.kind)
    assertEquals(ParcelCarrier.YTO, outcome.resolvedCarrier)
    // Station arrival with pickup code must be promoted to AT_STATION rather than SIGNED
    assertEquals(ParcelWaybillStatus.AT_STATION, outcome.status)
    assertEquals(2, outcome.events.size)
    assertTrue(outcome.events[0].timeText.matches(Regex("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$")))
    assertEquals("2026-12-20 08:30:00", outcome.events[1].timeText)

    val waybill = ParcelWaybill(
      waybillNumber = "YT0000000000001",
      carrier = outcome.resolvedCarrier,
      platform = ParcelPlatform.TAOBAO,
    )
    val pickupCandidate = ParcelTrackingParser.extractArrivalPickupCandidate(waybill, outcome.events)
    assertNotNull(pickupCandidate)
    assertEquals("12-3-4567", pickupCandidate!!.pickupCode)
    assertEquals("西苑", pickupCandidate.campusZone)
    assertEquals("YT0000000000001", pickupCandidate.waybillNumber)
  }

  @Test
  fun parseKuaidi100JsonAndAutoCarrierMapping() {
    val autoJson = """[{"comCode":"jtexpress","id":0,"noCount":0,"name":"极兔速递"}]"""
    assertEquals(ParcelCarrier.JT, ParcelTrackingParser.parseKuaidi100AutoCarrier(autoJson))

    val queryJson = """
      {
        "message": "ok",
        "nu": "JT0000000000001",
        "com": "jtexpress",
        "status": "200",
        "state": "5",
        "data": [
          {
            "ftime": "2026-12-20 11:05:00",
            "context": "【天津市】西青区网点快递员正在为您派件",
            "location": "天津市"
          },
          {
            "ftime": "2026-12-19 20:10:00",
            "context": "快件已到达天津转运中心",
            "location": "天津市"
          }
        ]
      }
    """.trimIndent()

    val outcome = ParcelTrackingParser.parseKuaidi100Response(queryJson, ParcelCarrier.UNKNOWN)
    assertEquals(ParcelTrackingOutcomeKind.SUCCESS, outcome.kind)
    assertEquals(ParcelCarrier.JT, outcome.resolvedCarrier)
    assertEquals(ParcelWaybillStatus.OUT_FOR_DELIVERY, outcome.status)
    assertEquals(2, outcome.events.size)
    assertEquals("天津市", outcome.events.first().location)
  }

  @Test
  fun detectsPhoneLast4RequirementAndWebVerificationCleanly() {
    val sfPhoneJson = """{"status":"400","message":"顺丰速运需填写收/寄件人手机号后四位"}"""
    val phoneOutcome = ParcelTrackingParser.parseKuaidi100Response(sfPhoneJson, ParcelCarrier.SF)
    assertEquals(ParcelTrackingOutcomeKind.NEEDS_PHONE_LAST4, phoneOutcome.kind)

    val wafHtml = "<html><head><title>403 Forbidden</title></head><body>安全校验</body></html>"
    val wafOutcome = ParcelTrackingParser.parseKuaidi100Response(wafHtml, ParcelCarrier.ZTO)
    assertEquals(ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED, wafOutcome.kind)

    val baiduCaptcha = """{"status":"-3","msg":"触发人机验证，请完成滑块验证"}"""
    val captchaOutcome = ParcelTrackingParser.parseBaiduExpressResponse(baiduCaptcha, ParcelCarrier.ZTO)
    assertEquals(ParcelTrackingOutcomeKind.WEB_VERIFICATION_REQUIRED, captchaOutcome.kind)
  }

  @Test
  fun encodesAndDecodesEventsAndBuildsHttpsWebFallbacks() {
    val events = listOf(
      ParcelTrackingEvent("2026-12-20 15:00:00", "本人已签收", "天津市"),
      ParcelTrackingEvent("2026-12-20 09:00:00", "派送中"),
    )
    val raw = ParcelTrackingParser.encodeEvents(events)
    assertEquals(events, ParcelTrackingParser.decodeEvents(raw))
    assertEquals(ParcelWaybillStatus.SIGNED, ParcelTrackingParser.inferWaybillStatus("3", events))
    assertNull(
      ParcelTrackingParser.extractArrivalPickupCandidate(
        ParcelWaybill(waybillNumber = "SF1234567890123", carrier = ParcelCarrier.SF),
        events,
      ),
    )

    val fallbacks = ParcelTrackingParser.buildWebFallbackUrls("SF1234567890123", ParcelCarrier.SF)
    assertEquals(2, fallbacks.size)
    assertTrue(fallbacks.all { it.url.startsWith("https://") })
    assertTrue(fallbacks[0].url.contains("m.baidu.com/s?word=SF1234567890123"))
    assertTrue(fallbacks[1].url.contains("nu=SF1234567890123"))
    assertTrue(fallbacks[1].url.contains("com=shunfeng"))
    assertEquals("7890", ParcelTrackingParser.normalizePhoneLast4("138-0013-7890"))
    assertEquals("", ParcelTrackingParser.normalizePhoneLast4("123"))
  }

  @Test
  fun extractBaiduTokenV2FromHtmlVariants() {
    val html = """<script>window.__DATA__ = {"tokenV2":"AbC_1234567890xyz"};</script>"""
    assertEquals("AbC_1234567890xyz", ParcelTrackingParser.extractBaiduTokenV2(html))
  }

  @Test
  fun noResultPlaceholderNeverMarkedAsSigned() {
    // Reproduces real-world newly-shipped STO waybill returning "查无结果" with state="3"
    val kd100NoResult = """
      {
        "status": "200",
        "message": "ok",
        "com": "shentong",
        "state": "3",
        "data": [{"time": "", "ftime": "", "context": "查无结果"}]
      }
    """.trimIndent()
    val outcome1 = ParcelTrackingParser.parseKuaidi100Response(kd100NoResult, ParcelCarrier.STO)
    assertEquals(ParcelTrackingOutcomeKind.NO_DATA, outcome1.kind)
    assertEquals(ParcelWaybillStatus.UNKNOWN, outcome1.status)
    assertTrue(outcome1.events.isEmpty())

    val baiduNoResult = """
      {"status":"0","data":{"info":{"com":"shentong","state":"3","context":[{"desc":"查无结果"}]}}}
    """.trimIndent()
    val outcome2 = ParcelTrackingParser.parseBaiduExpressResponse(baiduNoResult, ParcelCarrier.STO)
    assertEquals(ParcelTrackingOutcomeKind.NO_DATA, outcome2.kind)
    assertEquals(ParcelWaybillStatus.UNKNOWN, outcome2.status)
    assertTrue(outcome2.events.isEmpty())

    assertEquals(ParcelWaybillStatus.UNKNOWN, ParcelTrackingParser.inferWaybillStatus("3", emptyList()))
    assertTrue(ParcelTrackingParser.isNoResultPlaceholder("查无结果"))
    assertTrue(ParcelTrackingParser.isNoResultPlaceholder("暂无物流信息"))
  }

  @Test
  fun rejectsKuaidi100HoneypotAndParsesLiveBaiduOfficalServiceSchema() {
    val honeypotJson = """
      {
        "status": "200",
        "message": "ok",
        "com": "shentong",
        "state": "3",
        "data": [
          {"ftime": "2026-12-20 09:49:56", "location": "江苏省南京市鼓楼区", "context": "快件已由【鼓楼营业点】揽收，揽收员：小周 000-0000-0001"}
        ]
      }
    """.trimIndent()
    val honeypotOutcome = ParcelTrackingParser.parseKuaidi100Response(honeypotJson, ParcelCarrier.STO)
    assertEquals(ParcelTrackingOutcomeKind.NO_DATA, honeypotOutcome.kind)
    assertTrue(honeypotOutcome.events.isEmpty())
    assertTrue(ParcelTrackingParser.isFakeHoneypotEvent("快件已由【鼓楼营业点】揽收，揽收员：小周 000-0000-0001"))

    val realBaiduJson = """
      {
        "status": 0,
        "error_code": 0,
        "msg": "",
        "data": {
          "context": [
            {"time": 1797758498, "desc": "河北省廊坊市网点已揽收", "zone": "廊坊市"}
          ],
          "status": "1",
          "state": "1",
          "officalService": {"comCode": "shentong", "com": "申通", "comName": "申通快递"}
        }
      }
    """.trimIndent()
    val realOutcome = ParcelTrackingParser.parseBaiduExpressResponse(realBaiduJson, ParcelCarrier.UNKNOWN)
    assertEquals(ParcelTrackingOutcomeKind.SUCCESS, realOutcome.kind)
    assertEquals(ParcelCarrier.STO, realOutcome.resolvedCarrier)
    assertEquals(ParcelWaybillStatus.IN_TRANSIT, realOutcome.status)
    assertEquals(1, realOutcome.events.size)
    assertEquals("廊坊市", realOutcome.events.first().location)
    assertEquals("2026-12-20 17:21:38", realOutcome.events.first().timeText)

    val html = """"url":"https://alayn.baidu.com/express/appdetail/pc_express?query_from_srcid=51150&tokenV2=AbC%2B123%2F456&com=shentong""""
    assertEquals("AbC%2B123%2F456", ParcelTrackingParser.extractBaiduTokenV2(html))
    assertEquals(ParcelCarrier.STO, ParcelTrackingParser.extractBaiduSearchCarrier(html))

    val domJson = """
      {
        "carrierName": "申通快递",
        "carrierCode": "shentong",
        "statusText": "已揽件",
        "events": [
          {"ftime": "2026-12-20 17:21:38", "desc": "河北省重货市场部七部已揽收"}
        ]
      }
    """.trimIndent()
    val domOutcome = ParcelTrackingParser.parseBaiduWiseDomSnapshot(domJson, ParcelCarrier.UNKNOWN)
    assertEquals(ParcelTrackingOutcomeKind.SUCCESS, domOutcome.kind)
    assertEquals(ParcelCarrier.STO, domOutcome.resolvedCarrier)
    assertEquals(ParcelWaybillStatus.IN_TRANSIT, domOutcome.status)
    assertEquals(1, domOutcome.events.size)
    assertEquals("2026-12-20 17:21:38", domOutcome.events.first().timeText)
  }
}
