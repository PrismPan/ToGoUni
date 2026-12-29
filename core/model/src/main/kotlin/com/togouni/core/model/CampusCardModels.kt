package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
data class WalletSnapshot(
  val accountId: String,
  val cardName: String,
  val cardBalance: MoneyFen,
  val unsettleAmount: MoneyFen,
  val eAccountBalance: MoneyFen,
  val isLost: Boolean,
  val isFrozen: Boolean,
  val voucherOfflineSupported: Boolean,
  val updatedAtEpochMs: Long,
) {
  /** Verified Tiangong Synjones display formulas (getEcardConfig.type == "0"). */
  val availableCardBalance: MoneyFen get() = cardBalance + unsettleAmount
  val totalAssets: MoneyFen get() = availableCardBalance + eAccountBalance
}

@Serializable
data class CardTransaction(
  val id: String,
  val orderId: String,
  val amount: MoneyFen,
  val isIncome: Boolean,
  val typeName: String,
  val merchantName: String,
  val locationName: String,
  val balanceAfter: MoneyFen,
  val occurredAt: String,
)

@Serializable
data class TurnoverStats(
  val fromDate: String,
  val toDate: String,
  val income: MoneyFen,
  val expenses: MoneyFen,
)

@Serializable
data class PayCodeBatch(
  val barcodes: List<String>,
  val fetchedAtEpochMs: Long,
  val slotExpiresSeconds: Long,
  val refreshIntervalSeconds: Int = 60,
) {
  fun autoRotationSteps(nowEpochMs: Long, rotationAnchorEpochMs: Long = fetchedAtEpochMs): Int {
    val intervalMs = refreshIntervalSeconds.coerceAtLeast(1) * 1000L
    return ((nowEpochMs - rotationAnchorEpochMs).coerceAtLeast(0L) / intervalMs).toInt()
  }

  /**
   * Selects the next non-expired 20-digit barcode using Synjones's batch slot horizon rule:
   * each slot i expires when (i + 1) * slotExpiresSeconds has elapsed since fetch,
   * while periodic auto-rotation steps count from [rotationAnchorEpochMs].
   */
  fun activeCodeAt(
    nowEpochMs: Long,
    consumedCount: Int,
    rotationAnchorEpochMs: Long = fetchedAtEpochMs,
  ): String? {
    if (barcodes.isEmpty()) return null
    val elapsedMs = (nowEpochMs - fetchedAtEpochMs).coerceAtLeast(0L)
    val rotationStep = autoRotationSteps(nowEpochMs, rotationAnchorEpochMs)
    val startIndex = rotationStep + consumedCount.coerceAtLeast(0)
    if (startIndex >= barcodes.size) return null
    for (idx in startIndex until barcodes.size) {
      val slotDeadlineMs = slotExpiresSeconds * (idx + 1L) * 1000L
      if (elapsedMs < slotDeadlineMs) {
        return barcodes[idx]
      }
    }
    return null
  }
}

@Serializable
data class SavedElectricityState(
  val roomLabel: String = "",
  val totalLevels: Int = 0,
  val selectedParams: Map<String, String> = emptyMap(),
  val summaryValue: String = "",
  val details: Map<String, String> = emptyMap(),
  val tipInfo: String? = null,
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class PendingAlipayElectricityBridge(
  val roomLabel: String = "",
  val baselineSpendableFen: Long = 0L,
  val baselineIncomeFen: Long? = null,
  val createdAtEpochMs: Long = 0L,
)

private val CAMPUS_NAME_REGEX = Regex("""(?:【|\[|\(|（)?\s*天津工业大学\s*(?:】|\]|\)|）)?""")
private val NUMERIC_KWH_REGEX = Regex("""^(-?\d+(?:\.\d+)?)$""")
private val EXTRACT_NUMBER_REGEX = Regex("""(-?\d+(?:\.\d+)?)""")

/** Strips redundant Tiangong University campus name from room labels & IEC display values; returns "" if campus-only. */
fun stripCampusName(raw: String): String =
  CAMPUS_NAME_REGEX.replace(raw, " ")
    .replace(Regex("""\s+"""), " ")
    .trim(' ', '-', '·', '/', '：', ':', '，', ',')

/**
 * Formats Tiangong University electricity readings with explicit "度" (kWh) unit when the raw
 * value is a bare number (e.g. "102.29" -> "102.29 度"). Avoids double units.
 */
fun formatElectricityKwh(raw: String): String {
  val cleaned = stripCampusName(raw)
  if (cleaned.isBlank()) return ""
  if (cleaned.contains("度") || cleaned.contains("kWh", ignoreCase = true) || cleaned.contains("元") || cleaned.contains("¥")) {
    return cleaned
  }
  val trimmed = cleaned.trim()
  return if (NUMERIC_KWH_REGEX.matches(trimmed)) "$trimmed 度" else trimmed
}

/**
 * Estimates RMB value at Tiangong's standard dorm electricity rate (0.5 元/度).
 * Returns null if the raw value already expresses yuan or has no numeric reading.
 */
fun estimateElectricityYuanLabel(raw: String, yuanPerKwh: Double = 0.5): String? {
  val cleaned = stripCampusName(raw)
  if (cleaned.isBlank() || cleaned.contains("元") || cleaned.contains("¥")) return null
  val num = EXTRACT_NUMBER_REGEX.find(cleaned)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
  if (num < 0.0) return null
  return String.format(java.util.Locale.US, "约合 ¥%.2f（按 %.1f 元/度）", num * yuanPerKwh, yuanPerKwh)
}

@Serializable
enum class CampusCodeMode(val label: String) {
  PAY_CODE("付款码"),
  AUTH_CODE("身份码"),
}

@Serializable
enum class TodayWidgetType(val title: String, val supportsCompact: Boolean = true) {
  NEXT_CLASS("下一节课", supportsCompact = true),
  QUICK_ACTIONS("快捷操作栏", supportsCompact = false),
  CAMPUS_CARD("校园一卡通", supportsCompact = true),
  GPA("学业绩点", supportsCompact = true),
  LAUNDRY("U 净生活", supportsCompact = true),
  CHAOXING_TODO("学习通待办", supportsCompact = true),
  PARCEL_PICKUP("快递待取", supportsCompact = true),
}

@Serializable
enum class TodayWidgetSize(val label: String) {
  COMPACT("小卡"),
  WIDE("宽卡"),
}

@Serializable
data class TodayWidgetConfig(
  val type: TodayWidgetType,
  val enabled: Boolean = true,
  val size: TodayWidgetSize = TodayWidgetSize.COMPACT,
  val styleKey: String = "DEFAULT",
  val hiddenPeekSections: Set<String> = emptySet(),
)

data class TodayWidgetStyleOption(
  val key: String,
  val label: String,
  val description: String,
)

data class TodayPeekSectionOption(
  val key: String,
  val label: String,
)

object TodayWidgetCatalog {
  fun stylesFor(type: TodayWidgetType): List<TodayWidgetStyleOption> = when (type) {
    TodayWidgetType.NEXT_CLASS -> listOf(
      TodayWidgetStyleOption("DEFAULT", "登机牌时间轴", "含实时倒计时与今日课表进度点阵"),
      TodayWidgetStyleOption("BIG_CLOCK", "大字时钟", "突出超大等宽开课时间与教室地点"),
      TodayWidgetStyleOption("DAY_LIST", "今日连排清单", "卡片内直接列出今天剩余多节课程"),
    )
    TodayWidgetType.CAMPUS_CARD -> listOf(
      TodayWidgetStyleOption("DEFAULT", "三态微仪表", "支持余额比例条 / 5 格电费 / 收支双柱切换"),
      TodayWidgetStyleOption("DUAL_SPLIT", "余额电费双联", "同屏直出校园卡余额与宿舍剩余电量"),
      TodayWidgetStyleOption("QUICK_PAY", "极速亮码卡", "余额旁内嵌一键付款码按钮，一触即亮"),
    )
    TodayWidgetType.GPA -> listOf(
      TodayWidgetStyleOption("DEFAULT", "环形罗盘", "270° 圆弧进度罗盘与课程通过率"),
      TodayWidgetStyleOption("CREDIT_BAR", "培养方案学分", "突出已修学分与应修总学分进度条"),
      TodayWidgetStyleOption("MINIMAL", "极简数字", "纯大号等宽绩点，画面更清爽"),
    )
    TodayWidgetType.LAUNDRY -> listOf(
      TodayWidgetStyleOption("DEFAULT", "机位点阵雷达", "运行进度条或收藏洗衣房空闲机位矩阵"),
      TodayWidgetStyleOption("WALLET_SCAN", "小票 + 扫码直达", "突出小票余额并内嵌一键扫设备码按钮"),
    )
    TodayWidgetType.CHAOXING_TODO -> listOf(
      TodayWidgetStyleOption("DEFAULT", "近 2 条清单", "直接展示最近两条待交任务与紧迫度"),
      TodayWidgetStyleOption("FOCUS_ONE", "最紧急倒计时", "放大聚焦最临近截止的那一项任务"),
    )
    TodayWidgetType.PARCEL_PICKUP -> listOf(
      TodayWidgetStyleOption("DEFAULT", "撕票凭条", "虚线撕票式取件码凭条与驿站位置"),
      TodayWidgetStyleOption("CODE_WALL", "多码胶囊墙", "多件待取快递取件码同屏并排展示"),
    )
    TodayWidgetType.QUICK_ACTIONS -> listOf(
      TodayWidgetStyleOption("DEFAULT", "三键快捷坞", "校园码 / 扫 U 净 / 看 DDL 固定通栏"),
    )
  }

  fun styleLabel(type: TodayWidgetType, styleKey: String): String =
    stylesFor(type).firstOrNull { it.key == styleKey }?.label ?: stylesFor(type).first().label

  fun peekSectionsFor(type: TodayWidgetType): List<TodayPeekSectionOption> = when (type) {
    TodayWidgetType.NEXT_CLASS -> listOf(
      TodayPeekSectionOption("TIMELINE", "今日课表时间轴"),
      TodayPeekSectionOption("EXAMS", "近期考试提醒"),
    )
    TodayWidgetType.CAMPUS_CARD -> listOf(
      TodayPeekSectionOption("WALLET", "三账户资产卡"),
      TodayPeekSectionOption("CODES", "付款码与身份码双键"),
      TodayPeekSectionOption("ELECTRICITY", "宿舍电费条"),
      TodayPeekSectionOption("TRANSACTIONS", "最近 3 笔消费"),
    )
    TodayWidgetType.GPA -> listOf(
      TodayPeekSectionOption("COMPASS", "环形罗盘与培养方案"),
      TodayPeekSectionOption("GRADES", "近期成绩速览"),
    )
    TodayWidgetType.LAUNDRY -> listOf(
      TodayPeekSectionOption("ACTIVE_WASH", "运行中洗涤进度"),
      TodayPeekSectionOption("RADAR", "洗衣房机位雷达"),
    )
    TodayWidgetType.CHAOXING_TODO -> listOf(
      TodayPeekSectionOption("DDL_LIST", "Top 5 紧急 DDL 清单"),
      TodayPeekSectionOption("NOTICES", "签到与考试快讯"),
    )
    TodayWidgetType.PARCEL_PICKUP -> listOf(
      TodayPeekSectionOption("TICKETS", "大字报取件凭条"),
      TodayPeekSectionOption("IN_TRANSIT", "在途运单汇总"),
    )
    TodayWidgetType.QUICK_ACTIONS -> emptyList()
  }
}

@Serializable
enum class CampusCardWidgetMode(val shortLabel: String) {
  BALANCE("余额"),
  ELECTRICITY("电费"),
  TURNOVER("收支");

  fun next(): CampusCardWidgetMode = entries[(ordinal + 1) % entries.size]
}

object TodayWidgetDefaults {
  fun defaultWidgets(): List<TodayWidgetConfig> = listOf(
    TodayWidgetConfig(TodayWidgetType.NEXT_CLASS, enabled = true, size = TodayWidgetSize.WIDE),
    TodayWidgetConfig(TodayWidgetType.QUICK_ACTIONS, enabled = true, size = TodayWidgetSize.WIDE),
    TodayWidgetConfig(TodayWidgetType.CAMPUS_CARD, enabled = true, size = TodayWidgetSize.COMPACT),
    TodayWidgetConfig(TodayWidgetType.GPA, enabled = true, size = TodayWidgetSize.COMPACT),
    TodayWidgetConfig(TodayWidgetType.LAUNDRY, enabled = true, size = TodayWidgetSize.COMPACT),
    TodayWidgetConfig(TodayWidgetType.CHAOXING_TODO, enabled = true, size = TodayWidgetSize.COMPACT),
    TodayWidgetConfig(TodayWidgetType.PARCEL_PICKUP, enabled = true, size = TodayWidgetSize.COMPACT),
  )

  fun minimalPreset(): List<TodayWidgetConfig> = listOf(
    TodayWidgetConfig(TodayWidgetType.NEXT_CLASS, enabled = true, size = TodayWidgetSize.WIDE, styleKey = "BIG_CLOCK"),
    TodayWidgetConfig(TodayWidgetType.QUICK_ACTIONS, enabled = true, size = TodayWidgetSize.WIDE),
    TodayWidgetConfig(TodayWidgetType.CAMPUS_CARD, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "QUICK_PAY"),
    TodayWidgetConfig(TodayWidgetType.GPA, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "MINIMAL"),
    TodayWidgetConfig(TodayWidgetType.LAUNDRY, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "WALLET_SCAN"),
    TodayWidgetConfig(TodayWidgetType.CHAOXING_TODO, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "FOCUS_ONE"),
    TodayWidgetConfig(TodayWidgetType.PARCEL_PICKUP, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "DEFAULT"),
  )

  fun commandCenterPreset(): List<TodayWidgetConfig> = listOf(
    TodayWidgetConfig(TodayWidgetType.NEXT_CLASS, enabled = true, size = TodayWidgetSize.WIDE, styleKey = "DAY_LIST"),
    TodayWidgetConfig(TodayWidgetType.QUICK_ACTIONS, enabled = true, size = TodayWidgetSize.WIDE),
    TodayWidgetConfig(TodayWidgetType.CAMPUS_CARD, enabled = true, size = TodayWidgetSize.WIDE, styleKey = "DUAL_SPLIT"),
    TodayWidgetConfig(TodayWidgetType.CHAOXING_TODO, enabled = true, size = TodayWidgetSize.WIDE, styleKey = "DEFAULT"),
    TodayWidgetConfig(TodayWidgetType.PARCEL_PICKUP, enabled = true, size = TodayWidgetSize.WIDE, styleKey = "CODE_WALL"),
    TodayWidgetConfig(TodayWidgetType.LAUNDRY, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "DEFAULT"),
    TodayWidgetConfig(TodayWidgetType.GPA, enabled = true, size = TodayWidgetSize.COMPACT, styleKey = "CREDIT_BAR"),
  )

  /** Fixed top-stage widget types that are always enabled and excluded from overview list sorting. */
  val FIXED_WIDGET_TYPES: Set<TodayWidgetType> = setOf(
    TodayWidgetType.NEXT_CLASS,
    TodayWidgetType.QUICK_ACTIONS,
  )

  /** Ensures newly added widget types always appear while preserving user ordering & settings. */
  fun normalize(saved: List<TodayWidgetConfig>?): List<TodayWidgetConfig> {
    if (saved.isNullOrEmpty()) return defaultWidgets()
    val seen = HashSet<TodayWidgetType>()
    val fixed = mutableListOf<TodayWidgetConfig>()
    val overview = mutableListOf<TodayWidgetConfig>()
    saved.forEach { cfg ->
      if (seen.add(cfg.type)) {
        val safeSize = if (!cfg.type.supportsCompact) TodayWidgetSize.WIDE else cfg.size
        val validStyles = TodayWidgetCatalog.stylesFor(cfg.type).map { it.key }
        val safeStyle = if (cfg.styleKey in validStyles) cfg.styleKey else "DEFAULT"
        val normalized = if (cfg.type in FIXED_WIDGET_TYPES) {
          cfg.copy(enabled = true, size = safeSize, styleKey = safeStyle)
        } else {
          cfg.copy(size = safeSize, styleKey = safeStyle)
        }
        if (cfg.type in FIXED_WIDGET_TYPES) fixed += normalized else overview += normalized
      }
    }
    defaultWidgets().forEach { def ->
      if (seen.add(def.type)) {
        if (def.type in FIXED_WIDGET_TYPES) fixed += def else overview += def
      }
    }
    val orderedFixed = listOf(TodayWidgetType.NEXT_CLASS, TodayWidgetType.QUICK_ACTIONS)
      .mapNotNull { type -> fixed.firstOrNull { it.type == type } }
    return orderedFixed + overview
  }
}

enum class TodayQuickActionGroup(val label: String) {
  CARD("一卡通"),
  JWXS("教务"),
  UJING("U 净"),
  CHAOXING("学习通"),
  PARCEL("快递"),
}

@Serializable
enum class TodayQuickAction(
  val label: String,
  val description: String,
  val group: TodayQuickActionGroup,
) {
  // Campus Card (5)
  PAY_CODE("校园码", "极速付款码与门禁", TodayQuickActionGroup.CARD),
  AUTH_CODE("身份码", "官方校园身份核验码", TodayQuickActionGroup.CARD),
  CARD_ELECTRICITY("宿舍电费", "校园一卡通 · 宿舍电费", TodayQuickActionGroup.CARD),
  CARD_TURNOVER("消费流水", "校园一卡通 · 消费流水", TodayQuickActionGroup.CARD),
  CARD_MORE("更多业务", "校园一卡通 · 更多业务", TodayQuickActionGroup.CARD),

  // JWXS & Timetable (5)
  TIMETABLE("看课表", "切换至本周课程表", TodayQuickActionGroup.JWXS),
  JWXS_OVERVIEW("教务概览", "教务系统 · 概览与考务", TodayQuickActionGroup.JWXS),
  JWXS_GRADES("查成绩", "教务系统 · 成绩与绩点", TodayQuickActionGroup.JWXS),
  JWXS_PLAN("培养方案", "教务系统 · 培养方案", TodayQuickActionGroup.JWXS),
  JWXS_CLASSROOM("空教室", "教务系统 · 空教室查询", TodayQuickActionGroup.JWXS),

  // Ujing (6)
  UJING_SCAN("扫 U 净", "直接扫码启动设备", TodayQuickActionGroup.UJING),
  UJING_WASHER("洗烘", "U 净 · 洗烘机位", TodayQuickActionGroup.UJING),
  UJING_WATER("饮水", "U 净 · 饮水服务", TodayQuickActionGroup.UJING),
  UJING_SHOWER("洗浴", "U 净 · 洗浴与预约", TodayQuickActionGroup.UJING),
  UJING_DRYER("吹风", "U 净 · 吹风服务", TodayQuickActionGroup.UJING),
  UJING_STATS("U 净统计", "U 净 · 用机与账单统计", TodayQuickActionGroup.UJING),

  // Chaoxing (4)
  CHAOXING_TODO("看 DDL", "学习通 · 待办与通知", TodayQuickActionGroup.CHAOXING),
  CHAOXING_LIBRARY("去选座", "学习通 · 图书馆选座", TodayQuickActionGroup.CHAOXING),
  CHAOXING_COURSE("看课程", "学习通 · 课程与章节", TodayQuickActionGroup.CHAOXING),
  CHAOXING_SIGNIN("去签到", "学习通 · 课堂签到", TodayQuickActionGroup.CHAOXING),

  // Parcel (3)
  PARCEL_PICKUP("取快递", "校园快递 · 待取件码", TodayQuickActionGroup.PARCEL),
  PARCEL_IDENTITY("驿站活码", "校园快递 · 身份活码", TodayQuickActionGroup.PARCEL),
  PARCEL_WAYBILL("查物流", "校园快递 · 物流追踪", TodayQuickActionGroup.PARCEL),
}

object TodayQuickActionDefaults {
  const val MIN_COUNT: Int = 2
  const val MAX_COUNT: Int = 4

  fun defaultActions(): List<TodayQuickAction> = listOf(
    TodayQuickAction.UJING_SCAN,
    TodayQuickAction.PAY_CODE,
    TodayQuickAction.CHAOXING_TODO,
  )

  /** 3-button mode highlights the centered slot (index 1); 2/4-button modes highlight the first slot. */
  fun focalIndexFor(count: Int): Int = if (count == 3) 1 else 0

  fun normalize(saved: List<TodayQuickAction>?): List<TodayQuickAction> {
    if (saved.isNullOrEmpty()) return defaultActions()
    val result = LinkedHashSet<TodayQuickAction>()
    saved.forEach { action ->
      if (result.size < MAX_COUNT) result += action
    }
    if (result.size < MIN_COUNT) {
      defaultActions().forEach { fallback ->
        if (result.size < MIN_COUNT) result += fallback
      }
    }
    return result.toList()
  }
}

/**
 * Curated offline-only daily quotes for the Home transition band.
 * Deterministic per calendar day with zero network calls or PII exposure.
 */
object TodayDailyQuoteCatalog {
  val quotes: List<String> = listOf(
    "慢慢走，也会到很远的地方",
    "把今天过好，明天自然会来",
    "风有约，花不误，岁岁如此",
    "保持热爱，奔赴下一场山海",
    "每一次微小的出发，都算数",
    "在自己的节奏里，从容向前",
    "日拱一卒，功不唐捐",
    "追风赶月莫停留，平芜尽处是春山",
    "心有所期，忙而不茫",
    "万物皆有裂痕，那是光照进来的地方",
    "行而不辍，未来可期",
    "认真生活的人，时光不会亏待",
    "把温柔留给日常，把专注留给此刻",
    "山海自有归期，风雨自有相逢",
    "允许一切发生，然后继续向前",
    "星光不问赶路人，时光不负有心人",
    "云程发轫，万里可期",
    "凡是过往，皆为序章",
    "静水流深，沧笙踏歌",
    "微光成炬，照亮前路",
    "一念既出，万山无阻",
    "知不足而奋进，望远山而力行",
    "把每件小事做好，就是不平凡",
    "与其焦虑远方，不如走好脚下",
    "清风拂面，万物可爱",
    "念念不忘，必有回响",
    "向下扎根，向上生长",
    "眼里有光，心中有海",
    "不慌不忙，静待花开",
    "今日事今日毕，余生尽欢",
  )

  fun quoteForDay(epochDay: Long, offset: Int = 0): String {
    val size = quotes.size
    val idx = Math.floorMod(epochDay + offset.toLong(), size.toLong()).toInt()
    return quotes[idx]
  }
}
