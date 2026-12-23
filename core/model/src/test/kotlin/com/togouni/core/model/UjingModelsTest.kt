package com.togouni.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UjingModelsTest {

  @Test
  fun washModeTreatsZeroPromotionAsNoPromoSentinel() {
    val noPromo = UjingWashMode(
      workModelId = "1",
      name = "标准洗",
      durationMinutes = 35,
      basePriceFen = 300L,
      promotionPriceFen = 0L,
    )
    assertEquals(300L, noPromo.effectivePriceFen)
    assertFalse(noPromo.hasPromotion)
    assertEquals("¥3.00", noPromo.displayPrice.formatYuan())

    val withPromo = noPromo.copy(promotionPriceFen = 250L)
    assertEquals(250L, withPromo.effectivePriceFen)
    assertTrue(withPromo.hasPromotion)
    assertEquals("¥2.50", withPromo.displayPrice.formatYuan())
  }

  @Test
  fun moduleTypeRoutesNativeBleOnlyForNordicAndCypress() {
    assertTrue(UjingModuleType.fromCode(1).supportsNativeBle)
    assertTrue(UjingModuleType.fromCode(5).supportsNativeBle)
    assertFalse(UjingModuleType.fromCode(0).supportsNativeBle)
    assertFalse(UjingModuleType.fromCode(2).supportsNativeBle)
    assertFalse(UjingModuleType.fromCode(6).supportsNativeBle)
    assertFalse(UjingModuleType.fromCode(7).supportsNativeBle)
    assertEquals(UjingModuleType.UNKNOWN, UjingModuleType.fromCode(99))
  }

  @Test
  fun balanceAvoidsDoubleCountingChannelBalanceAndNormalizesCourses() {
    // Overlapping channelBalance (e.g. equal to recharge + gift) must NOT double the total.
    val bal = UjingBalance(rechargeBalanceFen = 1000L, giftBalanceFen = 250L, channelBalanceFen = 1250L)
    assertEquals("¥12.50", bal.totalBalance.formatYuan())

    // Falls back to channelBalance only when both recharge and gift are 0.
    val channelOnly = UjingBalance(rechargeBalanceFen = 0L, giftBalanceFen = 0L, channelBalanceFen = 680L)
    assertEquals("¥6.80", channelOnly.totalBalance.formatYuan())

    assertEquals(
      normalizeCourseMatchKey("高等数学A（一）"),
      normalizeCourseMatchKey("高等数学A (一)"),
    )
  }
}
