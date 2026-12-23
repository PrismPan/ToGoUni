package com.togouni.connector.chaoxing

import com.togouni.core.model.ChaoxingRichSegment
import com.togouni.core.model.ChaoxingWorkOption
import com.togouni.core.model.ChaoxingWorkQuestionType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Pure Jsoup rich-content and multi-template option extractor for [ChaoxingWorkHtmlParser].
 *
 * Preserves exact DOM reading order for interleaved text + inline/block images ("文字夹图片")
 * across both question stems and choice options, while handling Chaoxing mobile `doHomeWork`,
 * `mooc2`, and graded `selectWorkQuestionYiPiYue` HTML layouts.
 */
internal object ChaoxingWorkRichContentParser {

  data class OptionExtractionResult(
    val options: List<ChaoxingWorkOption>,
    val matchedNodes: List<Element>,
  )

  private const val MAX_STEM_IMAGES = 32
  private const val MAX_OPTION_IMAGES = 12
  private const val MAX_RICH_SEGMENTS = 80
  private const val TEMP_OPTION_MARKER_ATTR = "data-tgu-opt-node"

  private val SAFE_UPGRADE_HTTPS_HOSTS = listOf(
    "chaoxing.com",
    "cldisk.com",
    "xuexi365.com",
    "superlib.com",
    "chaoxing.cc",
  )

  private val UI_CHROME_IMAGE_PATHS = listOf(
    "/images/work/",
    "/css/",
    "/mooc-ans/images/",
    "/mooc2/images/",
    "/work/images/",
    "/static/images/",
    "/images/common/",
  )

  private val STATUS_ICON_KEYWORDS = listOf(
    "icon",
    "loading",
    "emoji",
    ".svg",
    "dui",
    "cuo",
    "right_icon",
    "wrong_icon",
    "correct_icon",
    "error_icon",
    "right_check",
    "check",
    "tick",
    "cross",
    "half",
    "bandui",
    "btn",
    "arrow",
    "radio",
    "checkbox",
    "unselect",
    "selected",
    "voice",
    "audio_icon",
  )

  private val EXACT_STATUS_ICON_ALTS = setOf("right", "wrong", "correct", "error")

  private val DATA_IMAGE_BASE64_REGEX = Regex(
    """^data:image/(?:png|jpe?g|gif|webp);base64,[A-Za-z0-9+/=\s]{64,}$""",
    RegexOption.IGNORE_CASE,
  )
  private val SINGLE_LETTER_KEY_REGEX = Regex("""^([A-Ha-h])$""")
  private val BADGE_LETTER_TEXT_REGEX = Regex("""^([A-Ha-h])\s*[.、．:：)]?$""")
  private val OPTION_PREFIX_REGEX = Regex("""^([A-Ha-h])\s*[.、．:：)]\s*""")
  private val OPTION_STANDALONE_PREFIX_REGEX = Regex("""^([A-Ha-h])(?:\s+|$)""")
  private val INLINE_OPTION_MARKER_REGEX = Regex("""(?:^|[\s\n])([A-H])\s*[.、．]\s*""")
  private val CHOICE_ONCLICK_REGEX = Regex(
    """(?i)(?:addChoice|selectOption|choose|singleChoice|multiChoice|checkAnswer|clickOption|setAnswer|choiceClick)""",
  )
  private val ONCLICK_QUOTED_LETTER_REGEX = Regex("""['"]([A-Ha-h])['"]""")
  private val SPACES_NOT_NEWLINE_REGEX = Regex("""[ \t\r\u00A0\u200B]+""")
  private val MULTI_NEWLINES_REGEX = Regex("""\n{3,}""")
  private val BLOCK_TAGS = setOf("p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "dd", "dt")
  private val SKIP_TAGS = setOf("script", "style", "noscript", "textarea", "button", "input", "select", "iframe", "svg")
  private val BADGE_ALLOWED_TAGS = setOf("span", "i", "em", "b", "strong", "a", "div", "p", "label", "button")
  private val NAV_EXCLUDE_CLASSES = setOf(
    "header", "footer", "nav", "navbar", "toolbar", "nextbtn", "prevbtn",
    "submitbtn", "savebtn", "bottombtn", "pagebar", "pagination", "topbar", "bottombar",
  )
  private val POPUP_EXCLUDE_SUBSTRINGS = listOf(
    "answercard", "datika", "card_pop", "sheet_pop", "modal", "dialog", "popup", "mask", "toast", "overlay",
  )

  private const val NOISE_NON_IMG_SELECTOR =
    "[class*=ocr], [class*=recognize], [class*=formulaPreview], [class*=popup], [class*=modal], [class*=dialog]"
  private const val REVIEW_ZONE_SELECTOR =
    ".mark_answer, .Py_answer, .Py_tk, .mark_score, .teacherComment, .analysis_con, .answerAnalysis"
  private const val KNOWN_OPTION_CONTAINER_SELECTOR =
    ".stem_answer, .answerBg, .Zy_ulTop, .Zy_ulBottom, .mark_letter, .answerList, .choiceList, " +
      ".chooseList, .optionList, .selectList, .select_list, .answer_list, .option_list, .choose_list, " +
      ".choice_list, .selectBox, .answerBox, .answerDiv, .optionItem, .option_item, .answerItem, " +
      ".answer_item, .choiceItem, .choice_item, .selectItem, .select_item, .dx_item, .option_box"

  fun upgradeChaoxingHttps(url: String): String {
    val trimmed = url.trim()
    if (trimmed.startsWith("//")) {
      val hostPart = trimmed.removePrefix("//").substringBefore('/').substringBefore(':').lowercase()
      if (hostPart == "localhost" || hostPart == "127.0.0.1") return trimmed
      return "https:$trimmed"
    }
    val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed
    if (parsed.scheme.equals("http", ignoreCase = true)) {
      val host = parsed.host.lowercase()
      if (host == "localhost" || host == "127.0.0.1") return trimmed
      val shouldUpgrade = SAFE_UPGRADE_HTTPS_HOSTS.any { domain ->
        host == domain || host.endsWith(".$domain")
      }
      if (shouldUpgrade) {
        return parsed.newBuilder().scheme("https").build().toString()
      }
    }
    return trimmed
  }

  fun resolveSafeUrl(raw: String, baseUrl: HttpUrl?): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("data:", ignoreCase = true)) return trimmed
    val resolved = when {
      trimmed.startsWith("https://", ignoreCase = true) -> trimmed
      trimmed.startsWith("http://", ignoreCase = true) -> upgradeChaoxingHttps(trimmed)
      baseUrl != null -> baseUrl.resolve(trimmed)?.toString()
      trimmed.startsWith("//") -> upgradeChaoxingHttps(trimmed)
      else -> null
    } ?: return null
    return upgradeChaoxingHttps(resolved)
  }

  fun extractValidContentImageUrl(img: Element, baseUrl: HttpUrl?): String? {
    val raw = listOf("data-original", "ori-src", "data-src", "_src", "data-url", "src")
      .asSequence()
      .map { normalizeImageAttr(img.attr(it)) }
      .firstOrNull { it.isNotBlank() }
      ?: return null

    if (raw.startsWith("data:", ignoreCase = true)) {
      if (raw.startsWith("data:image/svg", ignoreCase = true)) return null
      if (!DATA_IMAGE_BASE64_REGEX.matches(raw)) return null
      if (raw.contains("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7") ||
        raw.contains("R0lGODlhAQABAAAAACw")
      ) {
        return null
      }
      return raw
    }

    val widthAttr = img.attr("width").trim().removeSuffix("px").toIntOrNull()
    val heightAttr = img.attr("height").trim().removeSuffix("px").toIntOrNull()
    if ((widthAttr != null && widthAttr in 1..4) || (heightAttr != null && heightAttr in 1..4)) return null

    val lowerUrl = raw.lowercase()
    if (UI_CHROME_IMAGE_PATHS.any { lowerUrl.contains(it) }) return null

    val fileName = lowerUrl.substringAfterLast('/').substringBefore('?')
    val altLower = img.attr("alt").trim().lowercase()
    if (altLower in EXACT_STATUS_ICON_ALTS) return null
    val meta = "$fileName ${img.className()} $altLower".lowercase()
    if (STATUS_ICON_KEYWORDS.any { meta.contains(it) }) return null

    return resolveSafeUrl(raw, baseUrl)
  }

  private fun normalizeImageAttr(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    val lower = trimmed.lowercase()
    if (lower == "undefined" || lower == "null" || lower == "about:blank" || lower.startsWith("javascript:")) {
      return ""
    }
    return trimmed
  }

  fun extractOptionItemsWithNodes(
    block: Element,
    doc: Document,
    type: ChaoxingWorkQuestionType,
    stemEl: Element?,
    baseUrl: HttpUrl?,
    isSingleQuestionPage: Boolean,
    isGradedBlock: Boolean = false,
  ): OptionExtractionResult {
    if (type == ChaoxingWorkQuestionType.TRUE_FALSE) {
      return OptionExtractionResult(
        options = listOf(
          ChaoxingWorkOption(key = "true", text = "对"),
          ChaoxingWorkOption(key = "false", text = "错"),
        ),
        matchedNodes = emptyList(),
      )
    }
    if (type == ChaoxingWorkQuestionType.SHORT_ANSWER || type == ChaoxingWorkQuestionType.FILL_BLANK) {
      return OptionExtractionResult(emptyList(), emptyList())
    }

    val fromBlock = findAndParseOptionsInScope(
      scope = block,
      stemEl = stemEl,
      baseUrl = baseUrl,
      excludeStem = false,
      isGradedBlock = isGradedBlock,
    )
    if (fromBlock.options.isNotEmpty()) return fromBlock

    if (isSingleQuestionPage) {
      // Try progressively broader scopes tightest-first: .workWrap / form / doc.body
      val broaderScopes = listOfNotNull(
        block.closest(".workWrap"),
        block.closest("form"),
        doc.body(),
      ).distinct()
        .filterNot { it == block }
        .sortedByDescending { it.parents().size }

      for (candidateScope in broaderScopes) {
        val found = findAndParseOptionsInScope(
          scope = candidateScope,
          stemEl = stemEl ?: block,
          baseUrl = baseUrl,
          excludeStem = true,
          isGradedBlock = isGradedBlock,
        )
        if (found.options.isNotEmpty()) return found
      }
    }

    return OptionExtractionResult(emptyList(), emptyList())
  }

  private fun findAndParseOptionsInScope(
    scope: Element,
    stemEl: Element?,
    baseUrl: HttpUrl?,
    excludeStem: Boolean,
    isGradedBlock: Boolean,
  ): OptionExtractionResult {
    val tier1 = filterOptionCandidates(
      scope.select(
        ".stem_answer .answerBg, .answerBg, .optionItem, .option_item, .answerItem, .answer_item, " +
          ".choiceItem, .choice_item, .selectItem, .select_item, .dx_item, .option_box > .option",
      ),
      stemEl = stemEl,
      excludeStem = excludeStem,
      isGradedBlock = isGradedBlock,
    )
    parseCandidateElements(tier1, baseUrl, allowEmptyKeyed = true, isGradedBlock = isGradedBlock)
      .takeIf { it.options.isNotEmpty() }
      ?.let { return it }

    val tier2 = filterOptionCandidates(
      scope.select(
        ".stem_answer > .answer_p, .Zy_ulTop li, .Zy_ulBottom li, .mark_letter li, ul.answerList li, " +
          ".answerList li, .choiceList li, .chooseList li, .optionList li, .selectList li, .select_list li, " +
          ".answer_list li, .option_list li, .choose_list li, .choice_list li, .selectBox li, .selectBox dd, " +
          ".answerBox li, .answerDiv li",
      ),
      stemEl = stemEl,
      excludeStem = excludeStem,
      isGradedBlock = isGradedBlock,
    )
    parseCandidateElements(tier2, baseUrl, allowEmptyKeyed = true, isGradedBlock = isGradedBlock)
      .takeIf { it.options.isNotEmpty() }
      ?.let { return it }

    val radioCheckInputs = scope.select("input[type=radio], input[type=checkbox]")
      .filterNot { isInsideExcludedZone(it, stemEl, excludeStem, isGradedBlock) }
    if (radioCheckInputs.isNotEmpty()) {
      val tier3 = LinkedHashSet<Element>()
      radioCheckInputs.forEach { input ->
        val container = findSingleInputOptionContainer(input, scope) ?: input.parent()
        if (container != null && container != scope && !isInsideExcludedZone(container, stemEl, excludeStem, isGradedBlock)) {
          tier3.add(container)
        }
      }
      val cleanedTier3 = filterTopLevel(tier3.toList())
      parseCandidateElements(cleanedTier3, baseUrl, allowEmptyKeyed = true, isGradedBlock = isGradedBlock)
        .takeIf { it.options.isNotEmpty() }
        ?.let { return it }
    }

    val tier4 = filterOptionCandidates(
      scope.select(
        "li, dd, tr, div[onclick], a[onclick], p[onclick], " +
          "[data], [id-param], [data-value], [data-option], [data-answer], [data-choice], [data-name], [aid]",
      ).filter { el ->
        val attrKey = extractExplicitKeyAttr(el)
        val hasChoiceOnclick = CHOICE_ONCLICK_REGEX.containsMatchIn(el.attr("onclick"))
        val hasLetterBadge = findChildLetterBadge(el) != null
        attrKey.isNotBlank() || hasChoiceOnclick || hasLetterBadge
      },
      stemEl = stemEl,
      excludeStem = excludeStem,
      isGradedBlock = isGradedBlock,
    )
    parseCandidateElements(tier4, baseUrl, allowEmptyKeyed = true, isGradedBlock = isGradedBlock)
      .takeIf { it.options.size >= 2 }
      ?.let { return it }

    // Tier 5: Deepest-first universal sibling group detector across ul/ol/dl/tbody/div/section/form.
    // Handles Chaoxing mobile workWrap templates with plain <div> option rows (no inline onclick or radio inputs).
    val containers = buildList<Element> {
      if (scope.tagName().lowercase() in setOf("ul", "ol", "dl", "tbody", "div", "section", "form")) {
        add(scope)
      }
      addAll(scope.select("ul, ol, dl, tbody, div, section, form"))
    }.distinct()
      .filterNot { isInsideExcludedZone(it, stemEl, excludeStem, isGradedBlock) }
      .sortedByDescending { it.parents().size }

    for (container in containers) {
      val visibleChildren = container.children().filter { child ->
        val tag = child.tagName().lowercase()
        tag !in SKIP_TAGS &&
          tag != "br" &&
          !isElementHidden(child) &&
          !isInsideExcludedZone(child, stemEl, excludeStem, isGradedBlock) &&
          (stemEl == null || (child != stemEl && child.select("*").none { it == stemEl }))
      }
      if (visibleChildren.size < 2) continue

      val keyedSiblings = ArrayList<Pair<String, Element>>()
      for (child in visibleChildren) {
        val detectedKey = detectQuickOptionKey(child)
        if (detectedKey.isNotBlank()) {
          keyedSiblings.add(detectedKey to child)
        }
      }
      if (keyedSiblings.size !in 2..12) continue
      val distinctKeys = keyedSiblings.map { it.first }.toSet()
      if ("A" in distinctKeys && "B" in distinctKeys) {
        val candidateEls = keyedSiblings.map { it.second }
        val parsed = parseCandidateElements(candidateEls, baseUrl, allowEmptyKeyed = true, isGradedBlock = isGradedBlock)
        if (parsed.options.size >= 2) return parsed
      }
    }

    return OptionExtractionResult(emptyList(), emptyList())
  }

  private fun detectQuickOptionKey(el: Element): String {
    extractExplicitKeyAttr(el).takeIf(String::isNotBlank)?.let { return it }
    findChildLetterBadge(el)?.let { badge ->
      extractLetterFromBadgeText(badge.text()).takeIf(String::isNotBlank)?.let { return it }
    }
    val txt = el.text().trim()
    OPTION_PREFIX_REGEX.find(txt)?.groupValues?.getOrNull(1)?.uppercase()?.let { return it }
    OPTION_STANDALONE_PREFIX_REGEX.find(txt)?.groupValues?.getOrNull(1)?.uppercase()?.let { key ->
      if (txt.length > 1 || el.select("img").isNotEmpty()) return key
    }
    return ""
  }

  private fun isElementHidden(el: Element): Boolean {
    if (el.hasAttr("hidden")) return true
    val style = el.attr("style").replace(SPACES_NOT_NEWLINE_REGEX, "").lowercase()
    if (style.contains("display:none") || style.contains("visibility:hidden")) return true
    val cls = el.classNames().map { it.lowercase() }
    return "hide" in cls || "hidden" in cls || "dn" in cls || "none" in cls
  }

  private fun findSingleInputOptionContainer(input: Element, boundary: Element): Element? {
    var cur: Element? = input.parent()
    var best: Element? = null
    var depth = 0
    while (cur != null && cur != boundary && depth < 6) {
      val inputCount = cur.select("input[type=radio], input[type=checkbox]").size
      if (inputCount > 1) break
      val tag = cur.tagName().lowercase()
      if (tag in setOf("li", "label", "dd", "tr") ||
        cur.hasClass("answerBg") ||
        cur.hasClass("option") ||
        cur.hasClass("clearfix") ||
        tag == "div" ||
        tag == "p"
      ) {
        best = cur
        if (tag in setOf("li", "dd")) break
      }
      cur = cur.parent()
      depth++
    }
    return best
  }

  private fun filterOptionCandidates(
    elements: List<Element>,
    stemEl: Element?,
    excludeStem: Boolean,
    isGradedBlock: Boolean,
  ): List<Element> {
    val valid = elements.filterNot { isInsideExcludedZone(it, stemEl, excludeStem, isGradedBlock) }
    return filterTopLevel(valid)
  }

  private fun isInsideExcludedZone(
    el: Element,
    stemEl: Element?,
    excludeStem: Boolean,
    isGradedBlock: Boolean,
  ): Boolean {
    if (excludeStem && stemEl != null && (el == stemEl || el.parents().any { it == stemEl })) {
      return true
    }
    var cur: Element? = el
    while (cur != null) {
      if (isElementHidden(cur)) return true
      if ((isGradedBlock && cur.hasClass("mark_answer")) ||
        cur.hasClass("Py_tk") || cur.hasClass("mark_score") ||
        cur.hasClass("teacherComment") || cur.hasClass("analysis_con") || cur.hasClass("answerAnalysis")
      ) {
        return true
      }
      val classesLower = cur.classNames().map { it.lowercase() }
      if (classesLower.any { cls -> cls in NAV_EXCLUDE_CLASSES || POPUP_EXCLUDE_SUBSTRINGS.any { cls.contains(it) } }) {
        return true
      }
      val tag = cur.tagName().lowercase()
      if (tag == "header" || tag == "footer" || tag == "nav") return true
      cur = cur.parent()
    }
    return false
  }

  private fun filterTopLevel(elements: List<Element>): List<Element> {
    if (elements.size <= 1) return elements
    val set = elements.toSet()
    return elements.filterNot { el -> el.parents().any { it in set } }
  }

  private fun parseCandidateElements(
    candidates: List<Element>,
    baseUrl: HttpUrl?,
    allowEmptyKeyed: Boolean,
    isGradedBlock: Boolean = false,
  ): OptionExtractionResult {
    if (candidates.isEmpty()) return OptionExtractionResult(emptyList(), emptyList())
    val out = LinkedHashMap<String, ChaoxingWorkOption>()
    val matched = ArrayList<Element>()
    var fallbackLetterIdx = 0

    candidates.forEach { el ->
      val workEl = el.clone()
      val explicitAttrKey = extractExplicitKeyAttr(el)
      val badgeEl = findChildLetterBadge(workEl)
      val badgeKey = badgeEl?.let { extractLetterFromBadgeText(it.text()) }.orEmpty()
      if (badgeEl != null && badgeEl != workEl && badgeEl.select("img").isEmpty() &&
        (explicitAttrKey.isBlank() || badgeKey == explicitAttrKey)
      ) {
        badgeEl.remove()
      }
      removeNoiseElements(workEl, includeReviewZones = isGradedBlock)

      var rawSegments = extractRichSegments(workEl, baseUrl, maxImages = MAX_OPTION_IMAGES)
      val rawJoined = segmentsToPlainText(rawSegments)
      val prefixMatch = OPTION_PREFIX_REGEX.find(rawJoined)
      val standaloneMatch = if (prefixMatch == null) OPTION_STANDALONE_PREFIX_REGEX.find(rawJoined) else null

      val hasExplicitKey = explicitAttrKey.isNotBlank() || badgeKey.isNotBlank() || prefixMatch != null
      val key = when {
        explicitAttrKey.isNotBlank() -> explicitAttrKey
        badgeKey.isNotBlank() -> badgeKey
        prefixMatch != null -> prefixMatch.groupValues[1].uppercase()
        standaloneMatch != null && (rawSegments.any { it.isImage } || rawJoined.length > 1) ->
          standaloneMatch.groupValues[1].uppercase()
        fallbackLetterIdx < 12 -> ('A' + fallbackLetterIdx).toString()
        else -> return@forEach
      }

      rawSegments = stripOptionKeyPrefixFromSegments(rawSegments, key)
      val images = rawSegments.filter { it.isImage }.map { it.imageUrl }.distinct()
      val bodyText = segmentsToPlainText(rawSegments)

      if (bodyText.isBlank() && images.isEmpty() && !(allowEmptyKeyed && hasExplicitKey)) {
        return@forEach
      }

      fallbackLetterIdx++
      if (!out.containsKey(key)) {
        out[key] = ChaoxingWorkOption(
          key = key,
          text = bodyText,
          images = images,
          richSegments = rawSegments,
        )
        matched.add(el)
      }
    }

    return OptionExtractionResult(options = out.values.toList(), matchedNodes = matched)
  }

  private fun extractExplicitKeyAttr(el: Element): String {
    val firstChild = el.children().firstOrNull()
    val sources = buildList<Element> {
      add(el)
      el.selectFirst("input[type=radio], input[type=checkbox]")?.let { add(it) }
      el.selectFirst(".num_option, .num_option_dx, .before-after, .choice_letter, .option_letter, .letter")?.let { add(it) }
      firstChild?.let { add(it) }
      firstChild?.children()?.firstOrNull()?.let { add(it) }
    }.distinct()
    val attrNames = listOf(
      "data-value", "data", "id-param", "data-option", "data-answer", "data-choice",
      "data-name", "data-key", "answer", "choice", "aid", "value", "val", "option", "name",
    )
    for (node in sources) {
      for (attr in attrNames) {
        val v = node.attr(attr).trim()
        SINGLE_LETTER_KEY_REGEX.matchEntire(v)?.groupValues?.getOrNull(1)?.let { return it.uppercase() }
      }
      val onclick = node.attr("onclick").trim()
      if (onclick.isNotBlank() && CHOICE_ONCLICK_REGEX.containsMatchIn(onclick)) {
        ONCLICK_QUOTED_LETTER_REGEX.find(onclick)?.groupValues?.getOrNull(1)?.let { return it.uppercase() }
      }
    }
    return ""
  }

  private fun findChildLetterBadge(el: Element): Element? {
    val explicit = el.selectFirst(".num_option, .num_option_dx, .before-after, .choice_letter, .option_letter, .letter")
    if (explicit != null && explicit != el && extractLetterFromBadgeText(explicit.text()).isNotBlank()) {
      return explicit
    }
    val firstChild = el.children().firstOrNull { !isElementHidden(it) && it.tagName().lowercase() !in SKIP_TAGS } ?: return null
    val firstTag = firstChild.tagName().lowercase()
    if (firstTag in BADGE_ALLOWED_TAGS &&
      firstChild.select("img").isEmpty() &&
      extractLetterFromBadgeText(firstChild.text()).isNotBlank()
    ) {
      return firstChild
    }
    // Depth-2 leading leaf badge (e.g. <div class="left"><span class="circle">A</span></div>)
    val grandChild = firstChild.children().firstOrNull { !isElementHidden(it) && it.tagName().lowercase() !in SKIP_TAGS } ?: return null
    val grandTag = grandChild.tagName().lowercase()
    if (grandTag in BADGE_ALLOWED_TAGS &&
      grandChild.select("img").isEmpty() &&
      extractLetterFromBadgeText(grandChild.text()).isNotBlank()
    ) {
      return grandChild
    }
    return null
  }

  private fun extractLetterFromBadgeText(text: String): String {
    return BADGE_LETTER_TEXT_REGEX.matchEntire(text.trim())?.groupValues?.getOrNull(1)?.uppercase().orEmpty()
  }

  private fun stripOptionKeyPrefixFromSegments(
    segments: List<ChaoxingRichSegment>,
    key: String,
  ): List<ChaoxingRichSegment> {
    if (segments.isEmpty()) return segments
    val first = segments.first()
    if (first.isImage) return segments
    val keyPattern = Regex("""^${Regex.escape(key)}\s*[.、．:：)]\s*""", RegexOption.IGNORE_CASE)
    var trimmed = first.text.trimStart()
    val afterPunct = trimmed.replaceFirst(keyPattern, "")
    trimmed = when {
      afterPunct != trimmed -> afterPunct.trimStart()
      trimmed.equals(key, ignoreCase = true) -> ""
      trimmed.startsWith("$key ", ignoreCase = true) -> trimmed.substring(key.length).trimStart()
      else -> trimmed
    }
    val updated = ArrayList<ChaoxingRichSegment>(segments.size)
    if (trimmed.isNotBlank()) {
      updated.add(ChaoxingRichSegment(text = trimmed))
    }
    for (i in 1 until segments.size) {
      updated.add(segments[i])
    }
    return updated
  }

  fun extractStemSegments(
    block: Element,
    blockHtml: String,
    stemEl: Element?,
    matchedOptionNodes: List<Element>,
    isGradedBlock: Boolean,
    gradedStemCutoffIdx: Int,
    findGradedCutoffIdx: (String) -> Int = { gradedStemCutoffIdx },
    excludedImageUrls: Set<String>,
    baseUrl: HttpUrl?,
    typeLabel: String,
    leadingIndexRegex: Regex,
    leadingTypeScoreRegex: Regex,
    gradedTailSplitRegex: Regex,
    ocrNoiseRegex: Regex,
  ): List<ChaoxingRichSegment> {
    val rawSegments = if (isGradedBlock && gradedStemCutoffIdx >= 0) {
      val cutFrag = if (matchedOptionNodes.isNotEmpty()) {
        matchedOptionNodes.forEach { it.attr(TEMP_OPTION_MARKER_ATTR, "1") }
        val blockClone = try {
          block.clone()
        } finally {
          matchedOptionNodes.forEach { it.removeAttr(TEMP_OPTION_MARKER_ATTR) }
        }
        blockClone.select("[$TEMP_OPTION_MARKER_ATTR=1]").forEach { if (it != blockClone) it.remove() }
        blockClone.select(KNOWN_OPTION_CONTAINER_SELECTOR).forEach { if (it != blockClone) it.remove() }
        val strippedHtml = blockClone.html()
        val cutoff = findGradedCutoffIdx(strippedHtml)
        val sliced = if (cutoff >= 0) strippedHtml.substring(0, cutoff) else strippedHtml
        Jsoup.parseBodyFragment(sliced).body()
      } else {
        Jsoup.parseBodyFragment(blockHtml.substring(0, gradedStemCutoffIdx)).body()
      }
      val cutStemEl = cutFrag.selectFirst(".timuStyle, .mark_name, .Zy_TItle .clearfix, .Zy_TItle, .stem_tit")
      val cutRoot = cutStemEl ?: cutFrag
      removeNoiseElements(cutRoot, includeReviewZones = true)
      extractRichSegments(cutRoot, baseUrl, excludedImageUrls = excludedImageUrls, maxImages = MAX_STEM_IMAGES)
    } else {
      val chosenRoot = resolveStemRootClone(block, stemEl, matchedOptionNodes, typeLabel, leadingIndexRegex, leadingTypeScoreRegex)
      removeNoiseElements(chosenRoot, includeReviewZones = true)
      extractRichSegments(chosenRoot, baseUrl, excludedImageUrls = excludedImageUrls, maxImages = MAX_STEM_IMAGES)
    }

    return cleanStemSegments(
      segments = rawSegments,
      typeLabel = typeLabel,
      leadingIndexRegex = leadingIndexRegex,
      leadingTypeScoreRegex = leadingTypeScoreRegex,
      gradedTailSplitRegex = gradedTailSplitRegex,
      ocrNoiseRegex = ocrNoiseRegex,
    )
  }

  private fun resolveStemRootClone(
    block: Element,
    stemEl: Element?,
    matchedOptionNodes: List<Element>,
    typeLabel: String,
    leadingIndexRegex: Regex,
    leadingTypeScoreRegex: Regex,
  ): Element {
    matchedOptionNodes.forEach { it.attr(TEMP_OPTION_MARKER_ATTR, "1") }
    return try {
      if (stemEl != null) {
        val stemClone = stemEl.clone()
        stemClone.select("[$TEMP_OPTION_MARKER_ATTR=1]").remove()
        if (matchedOptionNodes.isNotEmpty()) {
          stemClone.select(KNOWN_OPTION_CONTAINER_SELECTOR).remove()
        }
        val stemHasImages = stemClone.select("img").isNotEmpty()
        val stemPreviewText = stemClone.text()
          .replace(leadingIndexRegex, "")
          .replace(leadingTypeScoreRegex, "")
          .trim()
        val isHeaderOnlyStem = !stemHasImages && (stemPreviewText.isBlank() || stemPreviewText == typeLabel)
        if (!isHeaderOnlyStem) {
          return stemClone
        }
      }
      val blockClone = block.clone()
      blockClone.select("[$TEMP_OPTION_MARKER_ATTR=1]").remove()
      if (matchedOptionNodes.isNotEmpty()) {
        blockClone.select(KNOWN_OPTION_CONTAINER_SELECTOR).remove()
      }
      blockClone
    } finally {
      matchedOptionNodes.forEach { it.removeAttr(TEMP_OPTION_MARKER_ATTR) }
    }
  }

  fun removeNoiseElements(root: Element, includeReviewZones: Boolean) {
    root.select("script, style, noscript, textarea, button, input, select, svg").forEach { el ->
      if (el != root) el.remove()
    }
    if (includeReviewZones) {
      root.select(REVIEW_ZONE_SELECTOR).forEach { el ->
        if (el != root) el.remove()
      }
    }
    root.select(NOISE_NON_IMG_SELECTOR).forEach { el ->
      if (el != root && !el.tagName().equals("img", ignoreCase = true) && el.select("img").isEmpty()) {
        el.remove()
      }
    }
  }

  fun extractRichSegments(
    root: Element,
    baseUrl: HttpUrl?,
    excludedImageUrls: Set<String> = emptySet(),
    maxImages: Int = MAX_STEM_IMAGES,
  ): List<ChaoxingRichSegment> {
    val segments = ArrayList<ChaoxingRichSegment>()
    val textBuf = StringBuilder()
    var imageCount = 0

    fun flushText() {
      if (textBuf.isEmpty()) return
      val raw = textBuf.toString()
      textBuf.setLength(0)
      val normalized = normalizeSegmentText(raw)
      if (normalized.isNotEmpty()) {
        if (segments.isNotEmpty() && !segments.last().isImage) {
          val prev = segments.removeAt(segments.lastIndex).text
          segments.add(ChaoxingRichSegment(text = prev + normalized))
        } else {
          segments.add(ChaoxingRichSegment(text = normalized))
        }
      }
    }

    fun appendBreakIfNeeded() {
      if (textBuf.isNotEmpty()) {
        val lastChar = textBuf[textBuf.length - 1]
        if (lastChar != '\n') textBuf.append('\n')
      } else if (segments.isNotEmpty()) {
        val last = segments.last()
        if (!last.isImage && !last.text.endsWith("\n")) {
          segments[segments.lastIndex] = ChaoxingRichSegment(text = last.text + "\n")
        }
      }
    }

    fun walk(node: Node) {
      if (segments.size >= MAX_RICH_SEGMENTS) return
      when (node) {
        is TextNode -> {
          val raw = node.wholeText
          if (raw.isNotEmpty()) {
            textBuf.append(raw)
          }
        }
        is Element -> {
          val tag = node.tagName().lowercase()
          if (tag in SKIP_TAGS) return
          if (tag == "img") {
            if (imageCount < maxImages) {
              val url = extractValidContentImageUrl(node, baseUrl)
              if (url != null && url !in excludedImageUrls) {
                flushText()
                segments.add(ChaoxingRichSegment(imageUrl = url))
                imageCount++
              }
            }
            return
          }
          if (tag == "br") {
            appendBreakIfNeeded()
            return
          }
          val isBlock = tag in BLOCK_TAGS
          if (isBlock) appendBreakIfNeeded()
          for (child in node.childNodes()) {
            walk(child)
          }
          if (isBlock) appendBreakIfNeeded()
        }
      }
    }

    for (child in root.childNodes()) {
      walk(child)
    }
    flushText()

    return trimEdgeWhitespace(segments)
  }

  private fun normalizeSegmentText(raw: String): String {
    val withSpaces = raw.replace(SPACES_NOT_NEWLINE_REGEX, " ")
    val lines = withSpaces.split('\n').map { line ->
      line.replace(Regex("""^[ \t]+|[ \t]+$"""), { m -> if (line.isBlank()) "" else " " })
    }
    val joined = lines.joinToString("\n").replace(MULTI_NEWLINES_REGEX, "\n\n")
    return if (joined.isBlank()) "" else joined
  }

  private fun trimEdgeWhitespace(segments: List<ChaoxingRichSegment>): List<ChaoxingRichSegment> {
    if (segments.isEmpty()) return emptyList()
    val out = ArrayList(segments)
    while (out.isNotEmpty() && !out.first().isImage) {
      val trimmed = out.first().text.trimStart()
      if (trimmed.isEmpty()) {
        out.removeAt(0)
      } else {
        out[0] = ChaoxingRichSegment(text = trimmed)
        break
      }
    }
    while (out.isNotEmpty() && !out.last().isImage) {
      val trimmed = out.last().text.trimEnd()
      if (trimmed.isEmpty()) {
        out.removeAt(out.lastIndex)
      } else {
        out[out.lastIndex] = ChaoxingRichSegment(text = trimmed)
        break
      }
    }
    return out
  }

  fun cleanStemSegments(
    segments: List<ChaoxingRichSegment>,
    typeLabel: String,
    leadingIndexRegex: Regex,
    leadingTypeScoreRegex: Regex,
    gradedTailSplitRegex: Regex,
    ocrNoiseRegex: Regex,
  ): List<ChaoxingRichSegment> {
    if (segments.isEmpty()) return emptyList()
    val afterTailCut = ArrayList<ChaoxingRichSegment>()
    for (seg in segments) {
      if (seg.isImage) {
        afterTailCut.add(seg)
      } else {
        val m = gradedTailSplitRegex.find(seg.text)
        if (m != null) {
          val before = seg.text.substring(0, m.range.first).trimEnd()
          if (before.isNotBlank()) {
            afterTailCut.add(ChaoxingRichSegment(text = before))
          }
          break
        } else {
          val cleaned = seg.text.replace(ocrNoiseRegex, "").replace(SPACES_NOT_NEWLINE_REGEX, " ")
          if (cleaned.isNotBlank()) {
            afterTailCut.add(ChaoxingRichSegment(text = cleaned))
          }
        }
      }
    }

    val result = ArrayList(afterTailCut)
    val firstTextIdx = result.indexOfFirst { !it.isImage }
    if (firstTextIdx == 0) {
      var head = result[0].text.trimStart()
      head = head.replace(leadingIndexRegex, "").trimStart()
      head = head.replace(leadingTypeScoreRegex, "").trimStart()
      head = head.replace(leadingIndexRegex, "").trimStart()
      if (typeLabel.isNotBlank() && head.lines().all { it.trim().isEmpty() || it.trim() == typeLabel }) {
        head = ""
      }
      if (head.isBlank()) {
        result.removeAt(0)
      } else {
        result[0] = ChaoxingRichSegment(text = head)
      }
    }
    return trimEdgeWhitespace(coalesceTextSegments(result))
  }

  fun splitInlineOptionsFromSegments(
    segments: List<ChaoxingRichSegment>,
  ): Pair<List<ChaoxingRichSegment>, List<ChaoxingWorkOption>> {
    if (segments.isEmpty()) return segments to emptyList()

    data class MarkerPos(val segIndex: Int, val range: IntRange, val key: String)

    val markers = ArrayList<MarkerPos>()
    segments.forEachIndexed { segIdx, seg ->
      if (!seg.isImage) {
        INLINE_OPTION_MARKER_REGEX.findAll(seg.text).forEach { m ->
          markers.add(MarkerPos(segIdx, m.range, m.groupValues[1].uppercase()))
        }
      }
    }
    if (markers.size < 2) return segments to emptyList()
    val firstAIdx = markers.indexOfFirst { it.key == "A" }
    if (firstAIdx < 0) return segments to emptyList()
    val optMarkers = markers.drop(firstAIdx)
    if (optMarkers.size < 2) return segments to emptyList()

    fun sliceSegments(startSeg: Int, startChar: Int, endSeg: Int, endChar: Int): List<ChaoxingRichSegment> {
      val out = ArrayList<ChaoxingRichSegment>()
      for (i in startSeg..endSeg) {
        val seg = segments[i]
        if (seg.isImage) {
          out.add(seg)
        } else {
          val from = if (i == startSeg) startChar.coerceIn(0, seg.text.length) else 0
          val to = if (i == endSeg) endChar.coerceIn(from, seg.text.length) else seg.text.length
          if (to > from) {
            val sub = seg.text.substring(from, to)
            if (sub.isNotBlank()) out.add(ChaoxingRichSegment(text = sub))
          }
        }
      }
      return trimEdgeWhitespace(coalesceTextSegments(out))
    }

    val firstMarker = optMarkers.first()
    val stemSlice = sliceSegments(0, 0, firstMarker.segIndex, firstMarker.range.first)
    if (stemSlice.isEmpty()) return segments to emptyList()

    val optionsMap = LinkedHashMap<String, ChaoxingWorkOption>()
    optMarkers.forEachIndexed { idx, marker ->
      val next = optMarkers.getOrNull(idx + 1)
      val endSeg = next?.segIndex ?: segments.lastIndex
      val endChar = next?.range?.first ?: if (segments.last().isImage) 0 else segments.last().text.length
      val bodySegs = sliceSegments(marker.segIndex, marker.range.last + 1, endSeg, endChar)
      val bodyText = segmentsToPlainText(bodySegs)
      val bodyImages = bodySegs.filter { it.isImage }.map { it.imageUrl }.distinct()
      if (bodyText.isNotBlank() || bodyImages.isNotEmpty()) {
        optionsMap.putIfAbsent(
          marker.key,
          ChaoxingWorkOption(
            key = marker.key,
            text = bodyText,
            images = bodyImages,
            richSegments = bodySegs,
          ),
        )
      }
    }

    return if (optionsMap.size >= 2) {
      stemSlice to optionsMap.values.toList()
    } else {
      segments to emptyList()
    }
  }

  fun segmentsToPlainText(segments: List<ChaoxingRichSegment>): String {
    if (segments.isEmpty()) return ""
    return segments
      .filterNot { it.isImage }
      .joinToString(" ") { it.text.trim() }
      .replace(SPACES_NOT_NEWLINE_REGEX, " ")
      .replace(Regex(""" *\n *"""), "\n")
      .trim()
  }

  private fun coalesceTextSegments(segments: List<ChaoxingRichSegment>): List<ChaoxingRichSegment> {
    if (segments.size <= 1) return segments
    val out = ArrayList<ChaoxingRichSegment>(segments.size)
    segments.forEach { seg ->
      if (!seg.isImage && out.isNotEmpty() && !out.last().isImage) {
        val merged = (out.removeAt(out.lastIndex).text + seg.text).replace(SPACES_NOT_NEWLINE_REGEX, " ")
        if (merged.isNotBlank()) out.add(ChaoxingRichSegment(text = merged))
      } else {
        out.add(seg)
      }
    }
    return out
  }
}
