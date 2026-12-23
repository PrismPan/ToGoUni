package com.togouni.core.model

import com.togouni.core.model.protocol.ParcelPickupParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelPickupParserTest {

  @Test
  fun parseTiangongEastCampusCainiaoSmsExtractsCodeStationZoneAndWaybill() {
    val sms = "【菜鸟驿站】您的圆通包裹YT0000000000001已到达天工大东苑菜鸟驿站，请凭取件码 12－3－4567 及时领取。"
    val results = ParcelPickupParser.parseSmsOrClipboard(sms)

    assertEquals(1, results.size)
    val item = results.first()
    assertEquals("12-3-4567", item.pickupCode)
    assertTrue(item.stationName.contains("东苑菜鸟驿站"))
    assertEquals("东苑", item.campusZone)
    assertEquals(ParcelPlatform.CAINIAO, item.platform)
    assertEquals("YT0000000000001", item.waybillNumber)
    assertEquals(ParcelCarrier.YTO, item.carrier)
  }

  @Test
  fun parseBatchSmsSplitsAndDeduplicates() {
    val batch = """
      【拼多多】您的包裹已到达天工大西苑妈妈驿站，取件码：A2-1-809，请尽快取件。
      【顺丰速运】快件SF1234567890123已存入丰巢快递柜，凭取件码B-13016领取。
      【拼多多】重复粘贴测试，取件码：a2-1-809。
    """.trimIndent()

    val results = ParcelPickupParser.parseSmsOrClipboard(batch)
    assertEquals(2, results.size)
    assertEquals("A2-1-809", results[0].pickupCode)
    assertEquals("西苑", results[0].campusZone)
    assertEquals(ParcelPlatform.PINDUODUO, results[0].platform)

    assertEquals("B-13016", results[1].pickupCode)
    assertEquals("SF1234567890123", results[1].waybillNumber)
    assertEquals(ParcelCarrier.SF, results[1].carrier)
  }

  @Test
  fun rejectsProductModelDatesAndPhoneNumbers() {
    assertTrue(
      "Product model number must not be parsed as pickup code",
      ParcelPickupParser.parseSmsOrClipboard("卡夫特K-5211导热硅脂已售77件包邮领券立减").isEmpty(),
    )
    assertTrue(
      "Date string must not be parsed as pickup code",
      ParcelPickupParser.parseSmsOrClipboard("活动时间 2026-12-19 至 2026-12-25，联系电话 138-1234-5678").isEmpty(),
    )
    assertTrue(
      "Pure number without pickup context must not be auto-parsed",
      ParcelPickupParser.parseSmsOrClipboard("您的验证码是 723650，请勿泄露").isEmpty(),
    )
    assertNull(
      "Mobile phone number must not be extracted as waybill",
      ParcelPickupParser.extractWaybillNumber("13812345678"),
    )
  }

  @Test
  fun manualInputAcceptsPureDigitsAndCompactLetterCodes() {
    val numeric = ParcelPickupParser.parseManualInput("72365", stationName = "天工大东苑菜鸟驿站")
    assertNotNull(numeric)
    assertEquals("72365", numeric!!.pickupCode)
    assertEquals("东苑", numeric.campusZone)

    val compact = ParcelPickupParser.parseManualInput("b13016", waybillNumber = "JT5123456789012")
    assertNotNull(compact)
    assertEquals("B13016", compact!!.pickupCode)
    assertEquals(ParcelCarrier.JT, compact.carrier)

    assertNull(ParcelPickupParser.parseManualInput("2026-12-19"))
  }

  @Test
  fun inferCarrierRecognizesCommonPrefixesAndNumericPatterns() {
    assertEquals(ParcelCarrier.SF, ParcelPickupParser.inferCarrier("SF1002003004005"))
    assertEquals(ParcelCarrier.JD, ParcelPickupParser.inferCarrier("JDVA12345678901"))
    assertEquals(ParcelCarrier.ZTO, ParcelPickupParser.inferCarrier("75812345678901"))
    assertEquals(ParcelCarrier.YUNDA, ParcelPickupParser.inferCarrier("431234567890123"))
    assertEquals(ParcelCarrier.POST, ParcelPickupParser.inferCarrier("9891234567890"))
  }

  @Test
  fun parseRecognizesTiangongRealEastAndWestStationNames() {
    val westSms = "【菜鸟驿站】您的包裹已到达天津工业大学体育场西侧菜鸟驿站，取件码：5-2-1048"
    val west = ParcelPickupParser.parseSmsOrClipboard(westSms).single()
    assertEquals("西苑", west.campusZone)
    assertTrue(west.stationName.contains("体育场西侧菜鸟驿站"))

    val eastSms = "【邮政快递】您的快递已送达工业大学东苑邮政快递，凭取件码 8-1-2093 领取"
    val east = ParcelPickupParser.parseSmsOrClipboard(eastSms).single()
    assertEquals("东苑", east.campusZone)
    assertTrue(east.stationName.contains("东苑邮政快递"))
  }

  @Test
  fun parseTaobaoPendingPageWith3DigitSegmentTempStationWangxingAndMultiCards() {
    val taobaoPageText = """
      待取件 2
      追踪中
      已签收 2
      已退回
      临时场地1 | 天津工业大学望星体>
      申通
      101-2-3045
      今日到站 本人 邓* 137****3273
      申通 777000000000001
      圆通
      A-2-108
      今日到站 本人 邓* 137****3273
      圆通 YT0000000000001
    """.trimIndent()

    val results = ParcelPickupParser.parseSmsOrClipboard(taobaoPageText, defaultPlatform = ParcelPlatform.TAOBAO)
    assertEquals(2, results.size)

    val first = results[0]
    assertEquals("101-2-3045", first.pickupCode)
    assertEquals("临时场地1 | 天津工业大学望星体", first.stationName)
    assertEquals("西苑", first.campusZone)
    assertEquals("777000000000001", first.waybillNumber)
    assertEquals(ParcelCarrier.STO, first.carrier)
    assertEquals(ParcelPlatform.TAOBAO, first.platform)

    val second = results[1]
    assertEquals("A-2-108", second.pickupCode)
    assertEquals("临时场地1 | 天津工业大学望星体", second.stationName)
    assertEquals("西苑", second.campusZone)
    assertEquals("YT0000000000001", second.waybillNumber)
    assertEquals(ParcelCarrier.YTO, second.carrier)
  }
}
