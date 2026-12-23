package com.togouni.connector.chaoxing

import com.togouni.core.model.ChaoxingRichSegment
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.ChaoxingWorkOption
import com.togouni.core.model.ChaoxingWorkQuestion
import com.togouni.core.model.ChaoxingWorkQuestionType
import com.togouni.core.model.ChaoxingWorkSubmitOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Pure HTML / JSON parser and answer-formatting helpers for [ChaoxingWorkEngine].
 *
 * Isolates Jsoup DOM traversal, three-zone image partitioning, grading/score extraction,
 * attachment discovery, and submission payload formatting from network orchestration.
 */
internal class ChaoxingWorkHtmlParser(
  private val moocApiBase: String,
  private val json: Json,
) {

  fun parseUploadAttachmentResponse(
    httpCode: Int,
    body: String,
    fileName: String,
    baseUrl: HttpUrl? = moocApiBase.toHttpUrlOrNull(),
  ): ChaoxingWorkAttachment {
    val trimmed = body.trim()
    if (httpCode !in 200..299) {
      error("附件上传失败（HTTP $httpCode），可切到官方页上传")
    }
    val root = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
    if (root != null) {
      val statusBool = (root["status"] as? JsonPrimitive)?.booleanOrNull
      val resultBool = (root["result"] as? JsonPrimitive)?.booleanOrNull
      val dataObj = root["data"] as? JsonObject
      val msg = (root["msg"] as? JsonPrimitive)?.content
        ?.ifBlank { (root["message"] as? JsonPrimitive)?.content.orEmpty() }
        .orEmpty()
        .trim()
      if (statusBool == false || resultBool == false) {
        error(msg.ifBlank { "附件上传被服务端拒绝，可切到官方页上传" })
      }
      val rawUrl = listOfNotNull(
        (root["url"] as? JsonPrimitive)?.content,
        (root["picUrl"] as? JsonPrimitive)?.content,
        (root["previewUrl"] as? JsonPrimitive)?.content,
        (root["http"] as? JsonPrimitive)?.content,
        (root["download"] as? JsonPrimitive)?.content,
        (dataObj?.get("url") as? JsonPrimitive)?.content,
        (dataObj?.get("picUrl") as? JsonPrimitive)?.content,
        (dataObj?.get("previewUrl") as? JsonPrimitive)?.content,
        (dataObj?.get("http") as? JsonPrimitive)?.content,
        (dataObj?.get("download") as? JsonPrimitive)?.content,
      ).firstOrNull { it.isNotBlank() }.orEmpty().trim()
      val objectId = listOfNotNull(
        (root["objectId"] as? JsonPrimitive)?.content,
        (root["objectid"] as? JsonPrimitive)?.content,
        (dataObj?.get("objectId") as? JsonPrimitive)?.content,
        (dataObj?.get("objectid") as? JsonPrimitive)?.content,
        (root["data"] as? JsonPrimitive)?.content?.takeIf { it.length in 16..64 && !it.contains(' ') },
      ).firstOrNull { it.isNotBlank() }.orEmpty().trim()
      val resolved = when {
        rawUrl.isNotBlank() -> resolveSafeUrl(rawUrl, baseUrl) ?: upgradeChaoxingHttps(rawUrl)
        objectId.isNotBlank() -> "$moocApiBase/ananas/status/$objectId"
        else -> ""
      }
      if (resolved.isBlank()) {
        error(msg.ifBlank { "上传成功但未返回附件地址，请切到官方页确认" })
      }
      val ext = fileName.substringAfterLast('.', "").uppercase().take(8)
      return ChaoxingWorkAttachment(name = fileName, url = resolved, fileType = ext)
    }
    error("附件上传返回异常（HTTP $httpCode），请切到官方页上传")
  }

  fun parseWorkDetailHtml(
    html: String,
    finalUrl: String,
    todo: ChaoxingTodoItem,
    fallbackScore: String = "",
    fallbackComment: String = "",
    canRedoFromHops: Boolean = false,
    redoUrlFromHops: String = "",
    liveDeadlineFromHops: String = "",
    isRedoMode: Boolean = false,
  ): ChaoxingWorkDetail {
    val doc = Jsoup.parse(html, finalUrl)
    val baseUrl = finalUrl.toHttpUrlOrNull()
    val effectiveReadOnly = todo.isCompleted && !isRedoMode

    val pageTitle = todo.title.trim().ifBlank {
      doc.selectFirst(".mark_title, .workTitle, .zy_title, h1")
        ?.text()
        ?.trim()
        ?.takeIf { it.length in 2..120 && !it.contains("学习通") }
        .orEmpty()
    }

    val hiddenFormFields = extractHiddenFormFields(doc, html).toMutableMap()
    if (redoUrlFromHops.isNotBlank()) {
      hiddenFormFields["_redoUrl"] = redoUrlFromHops
    }
    val questions = extractQuestions(doc, baseUrl, hiddenFormFields, isCompletedWork = effectiveReadOnly)
    val summedScore = computeSummedScore(questions)
    val scoreText = extractScore(doc, html)
      .ifBlank { fallbackScore }
      .ifBlank { summedScore }
    val teacherComment = extractTeacherComment(doc).ifBlank { fallbackComment }
    val reportSummary = extractReportSummary(doc, todo, scoreText)
    val pageAttachments = extractPageAttachments(doc, baseUrl, questions)
    val submitUrl = extractSubmitUrl(doc, html, baseUrl)

    val hasUeditor = html.contains("ueditor", ignoreCase = true) ||
      html.contains("UE.getEditor", ignoreCase = true)
    val hasMediaIframe = doc.select("iframe[src*=audioplay], iframe[src*=video], audio, video").isNotEmpty()
    val hasFormulaOrRich = html.contains("mathjax", ignoreCase = true) ||
      html.contains("katex", ignoreCase = true) ||
      html.contains("latex", ignoreCase = true) ||
      doc.select("img[src*=formula], img[src*=equation]").isNotEmpty()
    val hasCaptcha = html.contains("NECaptcha", ignoreCase = true) ||
      html.contains("yidun", ignoreCase = true) ||
      html.contains("captcha", ignoreCase = true)
    val isExamLike = looksLikeExam(pageTitle, todo.title, html)

    val canRedo = canRedoFromHops || detectCanRedo(html, doc)
    val effectiveDeadlineText = liveDeadlineFromHops.ifBlank { extractLiveDeadline(doc) }.ifBlank { todo.deadlineText }

    val hasCoreSubmitKeys = hiddenFormFields.containsKey("courseId") &&
      (hiddenFormFields.containsKey("workRelationId") || hiddenFormFields.containsKey("workId")) &&
      (hiddenFormFields.containsKey("workRelationAnswerId") || hiddenFormFields.containsKey("workAnswerId"))

    val anyQuestionEditable = questions.any { it.questionId.isNotBlank() && it.questionType.isNativeEditable }
    val hasUnsupportedQuestions = questions.any { it.questionId.isBlank() || !it.questionType.isNativeEditable }

    val (canNativeSubmit, advisoryOrFallbackReason) = when {
      effectiveReadOnly -> false to ""
      questions.isEmpty() -> false to "该作业未解析到标准题块，可先写离线草稿再到应用内官方页提交"
      !hasCoreSubmitKeys -> false to "当前页面缺少提交表单凭证，请在应用内官方页核对提交"
      !anyQuestionEditable -> false to "当前题型暂不支持原生交互，请在应用内官方页完成作答与提交"
      else -> {
        val hints = buildList {
          if (isExamLike) add("含测验/试卷字样，如为正式计时考试建议改用官方页")
          if (hasMediaIframe) add("含音视频附件")
          if (hasFormulaOrRich) add("含公式或富文本排版")
          if (hasUnsupportedQuestions) add("部分题目为特殊题型")
        }
        val note = if (hints.isEmpty()) "" else "提示：${hints.joinToString("、")}，请自行核对后提交或点右下角切换官方页。"
        true to note
      }
    }

    val hasComplex = !canNativeSubmit && (hasUeditor || hasFormulaOrRich || hasMediaIframe || questions.isEmpty())
    val fallbackReason = advisoryOrFallbackReason

    return ChaoxingWorkDetail(
      workId = todo.id,
      title = pageTitle,
      courseName = todo.courseName,
      statusText = todo.displayStatusLabel,
      deadlineText = effectiveDeadlineText,
      scoreText = scoreText,
      teacherComment = teacherComment,
      reportSummary = reportSummary,
      questions = questions,
      attachments = pageAttachments,
      hasComplexContent = hasComplex,
      canRedo = canRedo,
      canNativeSubmit = canNativeSubmit,
      nativeFallbackReason = fallbackReason,
      isExamLike = isExamLike,
      submitUrl = submitUrl,
      hiddenFormFields = hiddenFormFields,
      detailUrl = finalUrl.ifBlank { todo.detailUrl },
      fetchedAtEpochMs = System.currentTimeMillis(),
    )
  }

  fun parseSubmitResponse(
    httpCode: Int,
    body: String,
    tempSave: Boolean,
  ): ChaoxingWorkSubmitOutcome {
    val trimmed = body.trim()
    val actionName = if (tempSave) "云端暂存" else "提交作业"
    if (trimmed.contains("verify/code", ignoreCase = true) ||
      trimmed.contains("验证码") ||
      trimmed.contains("安全验证") ||
      trimmed.contains("NECaptcha", ignoreCase = true)
    ) {
      return ChaoxingWorkSubmitOutcome(
        success = false,
        isTempSave = tempSave,
        message = "学习通要求完成安全验证，请转到应用内官方页核对提交",
        requiresWebFallback = true,
      )
    }

    if (trimmed.startsWith("{")) {
      val root = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
      if (root != null) {
        val statusBool = (root["status"] as? JsonPrimitive)?.booleanOrNull
        val successBool = (root["success"] as? JsonPrimitive)?.booleanOrNull
        val resultInt = (root["result"] as? JsonPrimitive)?.intOrNull
        val msg = (root["msg"] as? JsonPrimitive)?.content
          ?.ifBlank { (root["message"] as? JsonPrimitive)?.content.orEmpty() }
          .orEmpty()
          .trim()
        val ok = statusBool == true || successBool == true || resultInt == 1
        if (ok) {
          return ChaoxingWorkSubmitOutcome(
            success = true,
            isTempSave = tempSave,
            message = msg.ifBlank { if (tempSave) "已暂存到学习通云端" else "作业提交成功" },
          )
        }
        val needsFallback = msg.contains("验证") || msg.contains("签名") || msg.contains("重做") || httpCode !in 200..299
        return ChaoxingWorkSubmitOutcome(
          success = false,
          isTempSave = tempSave,
          message = msg.ifBlank { "${actionName}未通过（HTTP $httpCode），可转到应用内官方页提交" },
          requiresWebFallback = needsFallback,
        )
      }
    }

    if (httpCode in 200..299 && (
        trimmed.contains("提交成功") ||
          trimmed.contains("保存成功") ||
          trimmed.contains("暂存成功") ||
          trimmed.contains("作业报告") ||
          trimmed.contains("selectWorkQuestionYiPiYue")
        )
    ) {
      return ChaoxingWorkSubmitOutcome(
        success = true,
        isTempSave = tempSave,
        message = if (tempSave) "已暂存到学习通云端" else "作业提交成功",
      )
    }

    return ChaoxingWorkSubmitOutcome(
      success = false,
      isTempSave = tempSave,
      message = "${actionName}返回异常（HTTP $httpCode），请转到应用内官方页核对提交",
      requiresWebFallback = true,
    )
  }

  fun extractNumericDataFromSubmitBody(body: String): String {
    val trimmed = body.trim()
    if (!trimmed.startsWith("{")) return ""
    val root = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return ""
    val dataStr = (root["data"] as? JsonPrimitive)?.content?.trim().orEmpty()
    return if (dataStr.matches(NUMERIC_ID_REGEX)) dataStr else ""
  }

  private fun extractHiddenFormFields(doc: Document, html: String): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    val form = doc.selectFirst("form#form1, form[name=form1], form") ?: doc.body()
    form.select("input[type=hidden]").forEach { input ->
      val name = input.attr("name").trim()
      val id = input.attr("id").trim()
      val value = input.attr("value")
      if (name.isNotBlank()) {
        map[name] = value
      } else if (id.isNotBlank() && id in UPLOAD_META_KEYS && value.isNotBlank()) {
        map[id] = value
      }
    }
    // Chaoxing mobile doHomeWork frequently places upload inputs outside <form> or with id-only attributes.
    doc.select(
      "input[type=hidden], input#workExamUploadUrl, input#workExamUploadCrcUrl, input#uploadEnc, input#currentUploadEnc, input#puid",
    ).forEach { input ->
      val value = input.attr("value").trim()
      if (value.isBlank()) return@forEach
      val name = input.attr("name").trim()
      val id = input.attr("id").trim()
      if (name in UPLOAD_META_KEYS && map[name].isNullOrBlank()) {
        map[name] = value
      }
      if (id in UPLOAD_META_KEYS && map[id].isNullOrBlank()) {
        map[id] = value
      }
    }
    // Fallback: extract upload URL / token / puid from inline <script> definitions in the live page.
    UPLOAD_META_KEYS.forEach { key ->
      if (map[key].isNullOrBlank()) {
        val jsVal = Regex("""(?:\b$key\b)\s*[:=]\s*["']([^"'\r\n]+)["']""").find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (jsVal.isNotBlank()) { map[key] = jsVal }
      }
    }
    if (map["workExamUploadUrl"].isNullOrBlank()) {
      val domain = UPLOAD_DOMAIN_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      if (domain.isNotBlank()) {
        val uploadPath = UPLOAD_PATH_AFTER_DOMAIN_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
          .ifBlank { "/upload/uploadfile" }
        map["workExamUploadUrl"] = "${domain.trimEnd('/')}$uploadPath"
      }
    }
    return map
  }

  private fun isElementVisible(el: Element): Boolean {
    var cur: Element? = el
    while (cur != null) {
      if (cur.hasAttr("hidden")) return false
      val style = cur.attr("style").replace(WHITESPACE_REGEX, "").lowercase()
      if (style.contains("display:none") || style.contains("visibility:hidden")) return false
      val cls = cur.classNames()
      if ("hide" in cls || "hidden" in cls || "none" in cls || "dn" in cls) return false
      cur = cur.parent()
    }
    return true
  }

  fun detectCanRedo(html: String, doc: Document): Boolean {
    // Only trust genuinely visible interactive redo controls; never trigger on dead <script> definitions.
    val hasVisibleRedoTrigger = doc.select(
      "a[href*=/work/phone/redo], a[href*=redo(], a[href*=doHomeWork], [onclick*=redo], [onclick*=gotodo], [onclick*=jump(]",
    ).any { isElementVisible(it) }
    if (hasVisibleRedoTrigger) return true
    return doc.select("a, button, span, div").any { el ->
      if (!isElementVisible(el)) return@any false
      if (el.select("a, button").size > 1) return@any false
      val t = el.text().trim()
      t.length in 2..16 && (
        t.contains("重做") || t.contains("重新作答") || t.contains("重新提交") ||
          t.contains("修改作业") || t.contains("修改答案") || t.contains("再做一次") ||
          t.contains("再次作答") || t == "修改" || t == "去修改"
        )
    }
  }

  fun extractRedoUrl(html: String, baseUrl: String): String {
    val base = baseUrl.toHttpUrlOrNull() ?: return ""
    val cpPrefix = extractCpPrefix(html, base)
    REDO_URL_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { found ->
      resolveWorkPath(found, cpPrefix, base).takeIf(String::isNotBlank)?.let { return it }
    }
    return ""
  }

  fun extractLiveDeadline(doc: Document): String {
    val candidate = doc.selectFirst(".tmTimeNew, .endTime, .deadline")?.text()?.trim().orEmpty()
    if (candidate.isBlank() || candidate.length > 48) return ""
    return if (candidate.contains("截止") || candidate.contains("剩余") || Regex("""\d{4}[-/.]\d{1,2}[-/.]\d{1,2}""").containsMatchIn(candidate)) {
      candidate.removePrefix("截止时间：").removePrefix("截止时间:").removePrefix("截止：").removePrefix("截止:").trim()
    } else {
      ""
    }
  }

  private fun extractSubmitUrl(doc: Document, html: String, baseUrl: HttpUrl?): String {
    val cpPrefix = extractCpPrefix(html, baseUrl)
    val jsPath = SUBMIT_PATH_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (jsPath.isNotBlank()) {
      resolveWorkPath(jsPath, cpPrefix, baseUrl).takeIf(String::isNotBlank)?.let { return it }
    }
    val formAction = doc.selectFirst("form#form1, form")?.attr("action")?.trim().orEmpty()
    if (formAction.isNotBlank() && formAction != "#" && !formAction.startsWith("javascript:", true)) {
      resolveWorkPath(formAction, cpPrefix, baseUrl).takeIf(String::isNotBlank)?.let { return it }
    }
    return resolveWorkPath("/work/addStudentWorkNew", cpPrefix, baseUrl)
      .ifBlank { "$moocApiBase/mooc-ans/work/addStudentWorkNew" }
  }

  fun extractScore(doc: Document, html: String): String {
    val direct = doc.selectFirst(".finalScore, .mark_score .num, .scoreNum, .stuScore, .score")
      ?.text()
      ?.trim()
      .orEmpty()
    if (direct.isNotBlank() && direct.length <= 24 && direct.any(Char::isDigit)) {
      return if (direct.endsWith("分")) direct else "${direct}分"
    }
    val m = SCORE_REGEX.find(doc.text()) ?: SCORE_REGEX.find(html)
    return m?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty()
  }

  fun extractTeacherComment(doc: Document): String {
    val direct = doc.selectFirst(".py_txt, .teacherComment, .mark_comment, .remarkCon, .comment_con")
      ?.text()
      ?.trim()
      ?.removePrefix("教师评语：")
      ?.removePrefix("评语：")
      ?.trim()
      .orEmpty()
    if (direct.isNotBlank()) return direct.take(400)
    val m = TEACHER_COMMENT_REGEX.find(doc.text())
    return m?.groupValues?.getOrNull(1)?.trim().orEmpty().take(400)
  }

  private fun extractQuestions(
    doc: Document,
    baseUrl: HttpUrl?,
    hiddenFormFields: Map<String, String>,
    isCompletedWork: Boolean = false,
  ): List<ChaoxingWorkQuestion> {
    var blocks = doc.select(".singleQuesId, .questionLi, .TiMu, .padBom50.questionLi, .mark_item > .marBom60, .Py_mian")
      .filter { el ->
        el.text().trim().length >= 2 ||
          el.select("img[src], img[data-original], img[ori-src], img[data-src], img[_src], img[data-url], input[name^=answer], input[name^=type], textarea").isNotEmpty()
      }
      .filterNot { el ->
        el.parents().any { p ->
          p.hasClass("singleQuesId") || p.hasClass("questionLi") || p.hasClass("TiMu") || p.hasClass("Py_mian")
        }
      }

    if (blocks.isEmpty() && !hiddenFormFields["questionId"].isNullOrBlank()) {
      val singleFormRoot = doc.selectFirst("form#form1, form[name=form1], form") ?: doc.body()
      if (singleFormRoot != null && (singleFormRoot.text().trim().length >= 2 || singleFormRoot.select("img").isNotEmpty())) {
        blocks = listOf(singleFormRoot)
      }
    }
    if (blocks.isEmpty()) return emptyList()

    val isSingleQuestionPage = blocks.size == 1
    return blocks.mapIndexedNotNull { idx, block ->
      val qid = resolveQuestionId(block)
        .ifBlank { if (isSingleQuestionPage) hiddenFormFields["questionId"]?.trim().orEmpty() else "" }
      val typeCode = hiddenFormFields["type$qid"].orEmpty()
        .ifBlank { hiddenFormFields["answertype$qid"].orEmpty() }
        .ifBlank { block.selectFirst("input[name=type$qid], input[name=answertype$qid]")?.attr("value").orEmpty() }
        .trim()

      val blockFullText = cleanText(block.text())
      val headerMetaMatch = LEADING_TYPE_SCORE_PAREN_REGEX.find(blockFullText)
      val rawTypeLabel = block.selectFirst(".colorShallow, .newZy_TItle, .type_tit, .mark_name .colorShallow, .titType, .quesType")
        ?.text()
        ?.trim()
        ?.trim('(', ')', '（', '）', '[', ']', '【', '】')
        ?.substringBefore('，')
        ?.substringBefore(',')
        ?.replace(LEADING_INDEX_REGEX, "")
        ?.trim()
        .orEmpty()
        .ifBlank { headerMetaMatch?.groupValues?.getOrNull(1)?.trim().orEmpty() }
        .ifBlank { QUESTION_TYPE_REGEX.find(blockFullText)?.groupValues?.getOrNull(1).orEmpty() }

      val questionType = ChaoxingWorkQuestionType.fromTypeCodeOrLabel(typeCode, rawTypeLabel)
      val typeLabel = rawTypeLabel.ifBlank {
        if (questionType != ChaoxingWorkQuestionType.UNSUPPORTED) questionType.label else ""
      }

      val scoreFromHidden = hiddenFormFields["score$qid"]?.trim()?.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty()
      val scoreText = scoreFromHidden
        .ifBlank { headerMetaMatch?.groupValues?.getOrNull(2)?.trim()?.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty() }
        .ifBlank {
          SCORE_PAREN_REGEX.find(
            block.selectFirst(".mark_name, .Zy_TItle, .tit, h3, .timuStyle")?.text().orEmpty()
              .ifBlank { blockFullText.take(80) },
          )?.groupValues?.getOrNull(1)?.replace(WHITESPACE_REGEX, "")?.trim().orEmpty()
        }

      val blockHtml = block.html()
      val isGradedBlock = isCompletedWork || GRADED_BLOCK_DETECT_REGEX.containsMatchIn(blockHtml)
      val stemEl = block.selectFirst(".timuStyle, .mark_name, .Zy_TItle .clearfix, .Zy_TItle, .stem_tit, .quesTitle, .question_con, .ques_con, .timu_con, .ans-cc, .tit, h3")
      val studentAnswerEls = block.select(".mark_answer .stuAnswerContent, .mark_fill .stuAnswerContent, .myAnswer, .Py_answer, .stuAnswer, .answerCon, .Briefanswer, .fillAnswer, .tk_answer, .answer_span, .stu_fill")
      val hiddenAnswer = hiddenFormFields["answer$qid"].orEmpty().trim()

      // Identify option DOM nodes first so they never leak into stem segments/images.
      val optionExtraction = ChaoxingWorkRichContentParser.extractOptionItemsWithNodes(
        block = block,
        doc = doc,
        type = questionType,
        stemEl = stemEl,
        baseUrl = baseUrl,
        isSingleQuestionPage = isSingleQuestionPage,
        isGradedBlock = isGradedBlock,
      )
      var optionItems = optionExtraction.options

      val gradedPartition = if (isGradedBlock) {
        partitionGradedBlockImages(block, blockHtml, stemEl, studentAnswerEls, hiddenAnswer, baseUrl)
      } else {
        null
      }
      var stemSegments = ChaoxingWorkRichContentParser.extractStemSegments(
        block = block,
        blockHtml = blockHtml,
        stemEl = stemEl,
        matchedOptionNodes = optionExtraction.matchedNodes,
        isGradedBlock = isGradedBlock,
        gradedStemCutoffIdx = gradedPartition?.stemEndIdx ?: -1,
        findGradedCutoffIdx = { htmlChunk -> computeGradedStemCutoffIdx(htmlChunk) },
        excludedImageUrls = gradedPartition?.teacherImages.orEmpty(),
        baseUrl = baseUrl,
        typeLabel = typeLabel,
        leadingIndexRegex = LEADING_INDEX_REGEX,
        leadingTypeScoreRegex = LEADING_TYPE_SCORE_PAREN_REGEX,
        gradedTailSplitRegex = GRADED_TAIL_SPLIT_REGEX,
        ocrNoiseRegex = OCR_WIDGET_NOISE_REGEX,
      )

      if (optionItems.isEmpty() && (questionType == ChaoxingWorkQuestionType.SINGLE_CHOICE || questionType == ChaoxingWorkQuestionType.MULTI_CHOICE)) {
        val (trimmedSegs, inlineOptions) = ChaoxingWorkRichContentParser.splitInlineOptionsFromSegments(stemSegments)
        if (inlineOptions.size >= 2) {
          stemSegments = trimmedSegs
          optionItems = inlineOptions
        }
      }

      val optionImageSet = optionItems.flatMap { it.images }.toSet()
      val stemImagesFromSegments = stemSegments.filter { it.isImage }.map { it.imageUrl }.distinct()
      val (stemImages, myAnswerImages) = if (gradedPartition != null) {
        val mergedStemImgs = LinkedHashSet<String>().apply {
          addAll(stemImagesFromSegments)
          gradedPartition.stemImages.filterNot { it in optionImageSet }.forEach { add(it) }
        }.take(32)
        mergedStemImgs to gradedPartition.studentImages
      } else {
        val sImgs = stemImagesFromSegments.take(32)
        val aImgs = extractAnswerImages(studentAnswerEls, hiddenAnswer, baseUrl)
          .filterNot { it in sImgs || it in optionImageSet }
        sImgs to aImgs
      }

      var stemText = ChaoxingWorkRichContentParser.segmentsToPlainText(stemSegments)
      if (stemText.isBlank() && stemImages.isEmpty()) {
        stemText = cleanStemTextFromElement(stemEl)
        if (stemText.isBlank()) { stemText = cleanText(block.ownText()) }
        stemText = stripGradedTailFromStem(stemText)
        stemText = stripOcrWidgetNoise(stemText)
        stemText = stemText.replace(LEADING_INDEX_REGEX, "").trim()
        stemText = stemText.replace(LEADING_TYPE_SCORE_PAREN_REGEX, "").trim()
        if (stemText == typeLabel) { stemText = "" }
      }

      if (stemText.isBlank() && stemImages.isNotEmpty()) {
        stemText = "（图片题干，见下方题目图片）"
      }
      if (stemText.isBlank()) {
        val cleanedFallback = stripOcrWidgetNoise(stripGradedTailFromStem(blockFullText))
          .replace(LEADING_INDEX_REGEX, "")
          .replace(LEADING_TYPE_SCORE_PAREN_REGEX, "")
          .trim()
        stemText = when {
          cleanedFallback.isNotBlank() && cleanedFallback != typeLabel -> cleanedFallback.take(300)
          qid.isNotBlank() || blockFullText.isNotBlank() -> "（题目内容含图片或富文本，可查看下方附件或点「官方页」对照）"
          else -> ""
        }
      }
      if (stemText.isBlank()) return@mapIndexedNotNull null

      if (optionItems.isEmpty() && (questionType == ChaoxingWorkQuestionType.SINGLE_CHOICE || questionType == ChaoxingWorkQuestionType.MULTI_CHOICE)) {
        val (trimmedStem, inlineOptions) = splitInlineOptionsFromStem(stemText)
        if (inlineOptions.size >= 2) {
          stemText = trimmedStem
          optionItems = inlineOptions
          if (stemSegments.none { it.isImage }) {
            stemSegments = listOf(ChaoxingRichSegment(text = trimmedStem))
          }
        }
      }
      val optionsText = optionItems.map { item ->
        when {
          item.text.isBlank() && item.images.isNotEmpty() -> "${item.key}. [图片选项]"
          item.text.startsWith(item.key) -> item.text
          item.text.isBlank() -> item.key
          else -> "${item.key}. ${item.text}"
        }
      }

      val textareaAnswer = block.selectFirst("textarea[name=answer$qid], textarea[id*=answer], textarea")
        ?.text()
        ?.trim()
        .orEmpty()
      val inputAnswers = extractInputAnswers(block, questionType, qid)
      val gradedAnswerDom = studentAnswerEls
        .map { cleanExtractedAnswer(it.text().trim()) }
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
      val gradedAnswerRegex = INLINE_MY_ANSWER_REGEX.find(blockFullText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      val fillBlankRegex = if (questionType == ChaoxingWorkQuestionType.FILL_BLANK) {
        FILL_BLANK_ANSWER_REGEX.findAll(blockFullText)
          .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotBlank) }
          .toList()
          .joinToString("；")
      } else {
        ""
      }
      val rawMyAnswer = hiddenAnswer
        .ifBlank { textareaAnswer }
        .ifBlank { inputAnswers }
        .ifBlank { gradedAnswerDom }
        .ifBlank { gradedAnswerRegex }
        .ifBlank { fillBlankRegex }
      var myAnswer = if (!isCompletedWork && questionType == ChaoxingWorkQuestionType.SHORT_ANSWER && rawMyAnswer.contains('<')) {
        extractEditableShortAnswerWithAttachments(rawMyAnswer, baseUrl)
      } else {
        cleanExtractedAnswer(stripSimpleHtml(rawMyAnswer))
      }
      val earnedScoreText = extractQuestionEarnedScore(block, blockFullText)
      if (questionType == ChaoxingWorkQuestionType.FILL_BLANK && myAnswer.isBlank()) {
        if (isGradedBlock) {
          val siblingFillAns = extractGradedFillBlankAnswer(
            blockHtml = blockHtml,
            stemEndIdx = gradedPartition?.stemEndIdx ?: -1,
            stemText = stemText,
            blockFullText = blockFullText,
            scoreText = scoreText,
            earnedScoreText = earnedScoreText,
            typeLabel = typeLabel,
          )
          if (siblingFillAns.isNotBlank()) {
            myAnswer = siblingFillAns
          }
        }
        if (myAnswer.isBlank()) {
          val (cleanFillStem, trailingAns) = splitTrailingFillBlankAnswer(stemText)
          if (trailingAns.isNotBlank()) {
            stemText = cleanFillStem
            myAnswer = trailingAns
            stemSegments = trimTrailingTextFromSegments(stemSegments, trailingAns)
          }
        }
      }

      val correctAnswerDom = block.selectFirst(".mark_answer .rightAnswerContent, .rightAnswer, .correctAnswer, .Py_tk")
        ?.text()
        ?.trim()
        .orEmpty()
      val correctAnswerRegex = INLINE_CORRECT_ANSWER_REGEX.find(blockFullText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      val rawCorrectOrComment = correctAnswerDom.ifBlank { correctAnswerRegex }.trim()
      var correctAnswer = ""
      var questionTeacherFeedback = ""
      if (TEACHER_FEEDBACK_PREFIX_REGEX.containsMatchIn(rawCorrectOrComment)) {
        questionTeacherFeedback = rawCorrectOrComment
      } else {
        correctAnswer = cleanExtractedAnswer(rawCorrectOrComment)
      }

      val isCorrect = inferQuestionCorrectness(block, questionType, myAnswer, correctAnswer, scoreText, earnedScoreText)
      val analysisText = extractQuestionAnalysis(block)
        .ifBlank { questionTeacherFeedback }
      val qAttachments = LinkedHashMap<String, ChaoxingWorkAttachment>().apply {
        extractAttachmentsFromElement(block, baseUrl).forEach { putIfAbsent(it.url, it) }
        if (hiddenAnswer.contains('<')) {
          extractAttachmentsFromElement(Jsoup.parseBodyFragment(hiddenAnswer).body(), baseUrl).forEach { putIfAbsent(it.url, it) }
        }
      }.values.toList()

      ChaoxingWorkQuestion(
        index = idx + 1,
        questionId = qid,
        questionType = questionType,
        typeLabel = typeLabel.take(16),
        scoreText = scoreText.take(16),
        earnedScoreText = earnedScoreText.take(16),
        isCorrect = isCorrect,
        stemText = stemText.take(1200),
        stemImages = stemImages,
        stemSegments = stemSegments,
        options = optionsText.take(12),
        optionItems = optionItems.take(12),
        myAnswer = myAnswer.take(2000),
        myAnswerImages = myAnswerImages,
        correctAnswer = correctAnswer.take(800),
        analysisText = analysisText.take(800),
        attachments = qAttachments,
      )
    }
  }

  private fun extractInputAnswers(
    block: Element,
    type: ChaoxingWorkQuestionType,
    qid: String,
  ): String {
    return when (type) {
      ChaoxingWorkQuestionType.SINGLE_CHOICE,
      ChaoxingWorkQuestionType.MULTI_CHOICE,
      ChaoxingWorkQuestionType.TRUE_FALSE,
      -> {
        val checkedVals = block.select("input[type=radio][checked], input[type=checkbox][checked]")
          .map { it.attr("value").trim() }
          .filter { it.isNotBlank() }
        if (checkedVals.isNotEmpty()) {
          if (type == ChaoxingWorkQuestionType.MULTI_CHOICE) checkedVals.joinToString("") else checkedVals.first()
        } else {
          val selectedDomKeys = block.select(".check_answer, .check_answer_dx, .answerBg.selected, .answerBg.active, li.selected, li.active")
            .filterNot { it.hasClass("right") || it.hasClass("correct") || it.hasClass("marking_dui") }
            .mapNotNull { el ->
              el.attr("data-value").ifBlank { el.attr("data") }.ifBlank { el.attr("id-param") }
                .trim()
                .takeIf { it.matches(Regex("""^[A-Ha-h]$""")) }
                ?.uppercase()
            }
            .distinct()
          if (type == ChaoxingWorkQuestionType.MULTI_CHOICE) selectedDomKeys.joinToString("") else selectedDomKeys.firstOrNull().orEmpty()
        }
      }
      ChaoxingWorkQuestionType.FILL_BLANK -> {
        block.select("input[type=text], input[name=answer$qid]")
          .filterNot {
            val t = it.attr("type").lowercase()
            t == "hidden" || t == "radio" || t == "checkbox"
          }
          .map { it.attr("value").trim() }
          .filter { it.isNotBlank() }
          .joinToString("；")
      }
      else -> ""
    }
  }

  private fun cleanStemTextFromElement(stemEl: Element?): String {
    if (stemEl == null) return ""
    val copy = stemEl.clone()
    ChaoxingWorkRichContentParser.removeNoiseElements(copy, includeReviewZones = true)
    return cleanText(copy.text())
  }

  private fun stripOcrWidgetNoise(raw: String): String {
    return raw
      .replace(OCR_WIDGET_NOISE_REGEX, "")
      .replace(WHITESPACE_REGEX, " ")
      .trim()
  }

  private data class GradedImagePartition(
    val stemImages: List<String>,
    val studentImages: List<String>,
    val teacherImages: Set<String>,
    val stemEndIdx: Int,
  )

  private fun partitionGradedBlockImages(
    block: Element,
    blockHtml: String,
    stemEl: Element?,
    studentAnswerEls: List<Element>,
    hiddenAnswerHtml: String,
    baseUrl: HttpUrl?,
  ): GradedImagePartition {
    val studentMarkerIdx = STUDENT_ANSWER_HTML_MARKER_REGEX.find(blockHtml)?.range?.first ?: -1
    val teacherHeaderIdx = TEACHER_HEADER_HTML_MARKER_REGEX.find(blockHtml)?.range?.first ?: -1
    val teacherFeedbackIdx = TEACHER_FEEDBACK_HTML_MARKER_REGEX.find(blockHtml)?.range?.first ?: -1

    val teacherImages = LinkedHashSet<String>()
    if (teacherFeedbackIdx >= 0) {
      Jsoup.parseBodyFragment(blockHtml.substring(teacherFeedbackIdx)).select("img").forEach { img ->
        extractValidContentImageUrl(img, baseUrl)?.let { teacherImages.add(it) }
      }
    }

    val stemEnd = listOf(studentMarkerIdx, teacherHeaderIdx, teacherFeedbackIdx).filter { it >= 0 }.minOrNull() ?: -1
    val stemOut = LinkedHashSet<String>()
    if (stemEnd >= 0) {
      Jsoup.parseBodyFragment(blockHtml.substring(0, stemEnd)).select("img").forEach { img ->
        extractValidContentImageUrl(img, baseUrl)?.takeIf { it !in teacherImages }?.let { stemOut.add(it) }
      }
    } else {
      extractStemImages(stemEl ?: block, baseUrl).filterNot { it in teacherImages }.forEach { stemOut.add(it) }
    }

    val studentOut = LinkedHashSet<String>()
    extractAnswerImages(studentAnswerEls, hiddenAnswerHtml, baseUrl).forEach { url ->
      if (url !in stemOut && url !in teacherImages) studentOut.add(url)
    }
    val studentStart = when {
      studentMarkerIdx >= 0 -> studentMarkerIdx
      teacherHeaderIdx >= 0 -> teacherHeaderIdx
      else -> -1
    }
    if (studentStart >= 0) {
      val studentEnd = if (teacherFeedbackIdx > studentStart) teacherFeedbackIdx else blockHtml.length
      Jsoup.parseBodyFragment(blockHtml.substring(studentStart, studentEnd)).select("img").forEach { img ->
        extractValidContentImageUrl(img, baseUrl)?.let { url ->
          if (url !in stemOut && url !in teacherImages) studentOut.add(url)
        }
      }
    }
    return GradedImagePartition(
      stemImages = stemOut.take(32),
      studentImages = studentOut.take(12),
      teacherImages = teacherImages,
      stemEndIdx = stemEnd,
    )
  }

  private fun extractStemImages(root: Element, baseUrl: HttpUrl?): List<String> {
    val out = LinkedHashSet<String>()
    root.select("img").forEach { img ->
      if (img.parents().any { p ->
          p.hasClass("mark_answer") || p.hasClass("Py_answer") || p.hasClass("Py_tk") ||
            p.hasClass("mark_score") || p.hasClass("marking_dui") || p.hasClass("marking_cuo") ||
            p.hasClass("teacherComment") || p.hasClass("stuAnswer") || p.hasClass("myAnswer") ||
            p.hasClass("Briefanswer") || p.hasClass("stem_answer") || p.hasClass("answerBg")
        }
      ) return@forEach
      extractValidContentImageUrl(img, baseUrl)?.let { out.add(it) }
    }
    return out.take(32)
  }

  private fun computeGradedStemCutoffIdx(html: String): Int {
    val studentMarkerIdx = STUDENT_ANSWER_HTML_MARKER_REGEX.find(html)?.range?.first ?: -1
    val teacherHeaderIdx = TEACHER_HEADER_HTML_MARKER_REGEX.find(html)?.range?.first ?: -1
    val teacherFeedbackIdx = TEACHER_FEEDBACK_HTML_MARKER_REGEX.find(html)?.range?.first ?: -1
    return listOf(studentMarkerIdx, teacherHeaderIdx, teacherFeedbackIdx).filter { it >= 0 }.minOrNull() ?: -1
  }

  private fun extractGradedFillBlankAnswer(
    blockHtml: String,
    stemEndIdx: Int,
    stemText: String,
    blockFullText: String,
    scoreText: String,
    earnedScoreText: String,
    typeLabel: String,
  ): String {
    fun isInvalidFillCandidate(candidate: String): Boolean {
      if (candidate.isBlank() || candidate.length > 120) return true
      if (candidate in ANSWER_PLACEHOLDER_LABELS) return true
      if (candidate == typeLabel || candidate == scoreText || candidate == earnedScoreText) return true
      if (SCORE_ONLY_TEXT_REGEX.matches(candidate)) return true
      return false
    }

    val preGradedHtml = if (stemEndIdx >= 0) blockHtml.substring(0, stemEndIdx) else blockHtml
    val cutFrag = Jsoup.parseBodyFragment(preGradedHtml).body()
    cutFrag.select(
      "script, style, noscript, textarea, button, input, select, svg, " +
        ".mark_answer, .mark_score, .Py_tk, .Py_answer, .getScore, .stuScore, .totalScore, .score_num, .score, " +
        ".marking_dui, .marking_cuo, .rightAnswer, .correctAnswer, .teacherComment, .analysis_con, " +
        ".newZy_TItle, .type_tit, .titType, .quesType, .colorShallow",
    ).remove()

    val stemNodes = cutFrag.select(".timuStyle, .mark_name, .Zy_TItle, .stem_tit, .quesTitle, .question_con, .ques_con, .timu_con, .ans-cc, .tit, h3")
    if (stemNodes.isNotEmpty()) {
      stemNodes.remove()
      val rowCandidates = cutFrag.children()
        .map { cleanFillBlankToken(it.text()) }
        .filterNot(::isInvalidFillCandidate)
        .distinct()
      if (rowCandidates.isNotEmpty()) {
        return rowCandidates.joinToString("；")
      }
      val wholeRemaining = cleanFillBlankToken(cutFrag.text())
      if (!isInvalidFillCandidate(wholeRemaining)) {
        return wholeRemaining
      }
    }

    // Fallback: text strictly between stemText and graded tail inside blockFullText
    val normalizedFull = cleanText(stripGradedTailFromStem(blockFullText))
    val normalizedStem = cleanText(stemText)
    if (normalizedStem.length >= 4) {
      val stemPos = normalizedFull.indexOf(normalizedStem)
      if (stemPos >= 0) {
        val tail = cleanFillBlankToken(normalizedFull.substring(stemPos + normalizedStem.length))
        if (!isInvalidFillCandidate(tail)) {
          return tail
        }
      }
    }
    return ""
  }

  private fun cleanFillBlankToken(raw: String): String {
    val stripped = raw
      .replace(LEADING_CHECK_MARK_REGEX, "")
      .replace(LEADING_INDEX_REGEX, "")
      .replace(WHITESPACE_REGEX, " ")
      .trim()
    return cleanExtractedAnswer(stripped)
  }

  private fun trimTrailingTextFromSegments(
    segments: List<ChaoxingRichSegment>,
    trailingAns: String,
  ): List<ChaoxingRichSegment> {
    val lastTextIdx = segments.indexOfLast { !it.isImage }
    if (lastTextIdx < 0) return segments
    val segText = segments[lastTextIdx].text
    val trimmedTail = segText.trimEnd()
    val suffixPattern = Regex("""(?:\s*[✓✔×✗]?\s*)${Regex.escape(trailingAns)}\s*$""")
    val updated = trimmedTail.replaceFirst(suffixPattern, "").trimEnd()
    if (updated == trimmedTail) return segments
    val out = ArrayList(segments)
    if (updated.isBlank()) {
      out.removeAt(lastTextIdx)
    } else {
      out[lastTextIdx] = ChaoxingRichSegment(text = updated)
    }
    return out
  }

  private fun splitTrailingFillBlankAnswer(stem: String): Pair<String, String> {
    val hasBlankSlot = stem.contains("__") || stem.contains("（）") || stem.contains("()")
    if (!hasBlankSlot) return stem to ""
    val m = TRAILING_FILL_ANSWER_REGEX.find(stem) ?: return stem to ""
    val mainStem = m.groupValues[1].trim()
    val trailing = cleanFillBlankToken(m.groupValues[2].trim())
    return if (mainStem.length >= 6 && trailing.length in 1..40 && !SCORE_ONLY_TEXT_REGEX.matches(trailing)) {
      mainStem to trailing
    } else {
      stem to ""
    }
  }

  private fun extractAnswerImages(
    studentAnswerEls: List<Element>,
    hiddenAnswerHtml: String,
    baseUrl: HttpUrl?,
  ): List<String> {
    val out = LinkedHashSet<String>()
    studentAnswerEls.forEach { el ->
      el.select("img").forEach { img ->
        extractValidContentImageUrl(img, baseUrl)?.let { out.add(it) }
      }
    }
    if (hiddenAnswerHtml.contains("<img", ignoreCase = true)) {
      Jsoup.parseBodyFragment(hiddenAnswerHtml).select("img").forEach { img ->
        extractValidContentImageUrl(img, baseUrl)?.let { out.add(it) }
      }
    }
    return out.take(12)
  }

  private fun extractValidContentImageUrl(img: Element, baseUrl: HttpUrl?): String? =
    ChaoxingWorkRichContentParser.extractValidContentImageUrl(img, baseUrl)

  private fun stripGradedTailFromStem(raw: String): String {
    val m = GRADED_TAIL_SPLIT_REGEX.find(raw) ?: return raw.trim()
    return raw.substring(0, m.range.first).trim()
  }

  private fun splitInlineOptionsFromStem(stem: String): Pair<String, List<ChaoxingWorkOption>> {
    val matches = INLINE_OPTION_MARKER_REGEX.findAll(stem).toList()
    if (matches.size < 2) return stem to emptyList()
    val firstAIdx = matches.indexOfFirst { it.groupValues[1].equals("A", ignoreCase = true) }
    if (firstAIdx < 0) return stem to emptyList()
    val optionMatches = matches.drop(firstAIdx)
    if (optionMatches.size < 2) return stem to emptyList()
    val cleanStem = stem.substring(0, optionMatches.first().range.first).trim()
    if (cleanStem.isBlank()) return stem to emptyList()
    val out = LinkedHashMap<String, ChaoxingWorkOption>()
    optionMatches.forEachIndexed { i, match ->
      val key = match.groupValues[1].uppercase()
      val bodyStart = match.range.last + 1
      val bodyEnd = optionMatches.getOrNull(i + 1)?.range?.first ?: stem.length
      val body = stem.substring(bodyStart, bodyEnd).trim()
      if (body.isNotBlank()) {
        out.putIfAbsent(key, ChaoxingWorkOption(key = key, text = body))
      }
    }
    return if (out.size >= 2) cleanStem to out.values.toList() else stem to emptyList()
  }

  private fun cleanExtractedAnswer(raw: String): String {
    val cleaned = raw
      .removePrefix("我的答案：").removePrefix("我的答案:")
      .removePrefix("学生答案：").removePrefix("学生答案:")
      .removePrefix("學生答案：").removePrefix("學生答案:")
      .removePrefix("正确答案：").removePrefix("正确答案:")
      .removePrefix("正確答案：").removePrefix("正確答案:")
      .removePrefix("参考答案：").removePrefix("参考答案:")
      .removePrefix("參考答案：").removePrefix("參考答案:")
      .replace(TRAILING_EARNED_SCORE_REGEX, "")
      .trim()
      .trimEnd('；', ';', '。', ':', '：', ' ', '\t')
      .trim()
    return if (cleaned in ANSWER_PLACEHOLDER_LABELS) "" else cleaned
  }

  private fun computeSummedScore(questions: List<ChaoxingWorkQuestion>): String {
    val earnedNums = questions.mapNotNull { parseNumericScore(it.earnedScoreText) }
    if (earnedNums.isEmpty()) return ""
    val earnedSum = earnedNums.sum()
    val fullNums = questions.mapNotNull { parseNumericScore(it.scoreText) }
    val fullSum = if (fullNums.size == questions.size) fullNums.sum() else 0.0
    val earnedStr = formatScoreValue(earnedSum)
    return if (fullSum > 0.0 && fullSum >= earnedSum) {
      "$earnedStr / ${formatScoreValue(fullSum)}分"
    } else {
      "${earnedStr}分"
    }
  }

  private fun parseNumericScore(raw: String): Double? {
    val m = NUMERIC_SCORE_REGEX.find(raw) ?: return null
    return m.groupValues[1].toDoubleOrNull()
  }

  private fun formatScoreValue(value: Double): String {
    val rounded = value.toLong()
    return if (kotlin.math.abs(value - rounded.toDouble()) < 0.005) rounded.toString() else String.format("%.1f", value)
  }

  private fun extractReportSummary(doc: Document, todo: ChaoxingTodoItem, scoreText: String): String {
    if (!todo.isCompleted) return ""
    val text = cleanText(doc.selectFirst(".Con, .zwork_info, .pad30, .mark_score")?.text().orEmpty())
    return when {
      text.contains("待批阅") || text.contains("未批阅") -> "作业已提交，当前等待教师批阅"
      scoreText.isNotBlank() -> "作业已批阅，当前得分 $scoreText"
      text.length in 4..180 -> text
      else -> "作业已提交，点击下方「官方页」可查看完整提交回执"
    }
  }

  private fun extractQuestionEarnedScore(block: Element, blockFullText: String): String {
    val direct = block.selectFirst(".mark_score .num, .stuScore, .totalScore, .getScore, .score_num")
      ?.text()
      ?.trim()
      .orEmpty()
    if (direct.isNotBlank() && direct.length <= 16 && direct.any(Char::isDigit)) {
      return if (direct.endsWith("分")) direct else "${direct}分"
    }
    val m = EARNED_SCORE_REGEX.find(blockFullText)
    return m?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty()
  }

  private fun inferQuestionCorrectness(
    block: Element,
    type: ChaoxingWorkQuestionType,
    myAnswer: String,
    correctAnswer: String,
    fullScoreText: String,
    earnedScoreText: String,
  ): Boolean? {
    if (block.select(".marking_dui, .icon-dui, .dui, .right_icon, .correct").isNotEmpty()) return true
    if (block.select(".marking_cuo, .icon-cuo, .cuo, .wrong_icon, .error").isNotEmpty()) return false
    val statusImgs = block.select("img").map { "${it.attr("src")} ${it.attr("alt")} ${it.className()}".lowercase() }
    if (statusImgs.any { it.contains("dui") || it.contains("right") || it.contains("correct") || it.contains("tick") }) return true
    if (statusImgs.any { it.contains("cuo") || it.contains("wrong") || it.contains("error") || it.contains("cross") }) return false
    val text = block.text()
    if (text.contains("回答正确") || text.contains("答对了")) return true
    if (text.contains("回答错误") || text.contains("答错了")) return false
    val fullVal = parseNumericScore(fullScoreText)
    val earnedVal = parseNumericScore(earnedScoreText)
    if (fullVal != null && fullVal > 0.0 && earnedVal != null) {
      if (earnedVal >= fullVal - 0.005) return true
      if (earnedVal <= 0.005) return false
    }
    if (myAnswer.isNotBlank() && correctAnswer.isNotBlank() &&
      (type == ChaoxingWorkQuestionType.SINGLE_CHOICE ||
        type == ChaoxingWorkQuestionType.MULTI_CHOICE ||
        type == ChaoxingWorkQuestionType.TRUE_FALSE)
    ) {
      return formatAnswerForSubmit(type, myAnswer).equals(formatAnswerForSubmit(type, correctAnswer), ignoreCase = true)
    }
    return null
  }

  private fun extractQuestionAnalysis(block: Element): String {
    val direct = block.selectFirst(".mark_answer .analysis, .answerAnalysis, .jx_con, .Py_p, .analysis_con")
      ?.text()
      ?.trim()
      ?.removePrefix("答案解析：")
      ?.removePrefix("解析：")
      ?.trim()
      .orEmpty()
    if (direct.isNotBlank()) return direct
    val m = Regex("""(?:答案解析|题目解析|解析)\s*[:：]\s*([^\n\r]{2,400})""").find(block.text())
    return m?.groupValues?.getOrNull(1)?.trim().orEmpty()
  }

  private fun resolveQuestionId(block: Element): String {
    block.select("input[name]").forEach { input ->
      val name = input.attr("name").trim()
      ANSWER_OR_TYPE_QID_REGEX.matchEntire(name)?.groupValues?.getOrNull(1)?.let { return it }
    }
    listOf("data", "qid", "data-qid", "data-id", "id").forEach { attr ->
      val v = block.attr(attr).trim()
      QID_DIGITS_REGEX.find(v)?.value?.let { return it }
    }
    return ""
  }

  private fun looksLikeExam(pageTitle: String, todoTitle: String, html: String): Boolean {
    val combinedTitle = "$pageTitle $todoTitle"
    if (EXAM_TITLE_REGEX.containsMatchIn(combinedTitle)) return true
    return html.contains("examCountdown", ignoreCase = true) ||
      html.contains("leavePageCount", ignoreCase = true) ||
      html.contains("切屏", ignoreCase = true) ||
      html.contains("防作弊", ignoreCase = true)
  }

  fun formatAnswerForSubmit(type: ChaoxingWorkQuestionType, raw: String): String {
    if (raw.isBlank()) return ""
    return when (type) {
      ChaoxingWorkQuestionType.SINGLE_CHOICE -> raw.trim().uppercase().take(1)
      ChaoxingWorkQuestionType.MULTI_CHOICE -> raw.uppercase().filter { it in 'A'..'Z' }.toList().distinct().sorted().joinToString("")
      ChaoxingWorkQuestionType.TRUE_FALSE -> when (raw.lowercase()) {
        "true", "对", "正确", "t", "1" -> "true"
        "false", "错", "错误", "f", "0" -> "false"
        else -> raw
      }
      ChaoxingWorkQuestionType.SHORT_ANSWER -> {
        if (raw.contains("<p>") || raw.contains("<br")) {
          raw
        } else {
          raw.lines().filter { it.isNotBlank() }.joinToString("") { line ->
            val attachMatch = ATTACH_MARKER_REGEX.matchEntire(line.trim())
            if (attachMatch != null) {
              val name = attachMatch.groupValues[1].replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
              val url = attachMatch.groupValues[2].trim()
              val lowerUrl = url.lowercase()
              val isImg = lowerUrl.endsWith(".png") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg") ||
                lowerUrl.endsWith(".webp") || lowerUrl.endsWith(".gif") ||
                name.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp") }
              if (isImg) {
                "<p><img src=\"$url\" alt=\"$name\"/></p>"
              } else {
                "<p><a href=\"$url\" target=\"_blank\">$name</a></p>"
              }
            } else {
              val escaped = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
              "<p>$escaped</p>"
            }
          }
        }
      }
      else -> raw
    }
  }

  fun typeCodeFor(type: ChaoxingWorkQuestionType): String = when (type) {
    ChaoxingWorkQuestionType.SINGLE_CHOICE -> "0"
    ChaoxingWorkQuestionType.MULTI_CHOICE -> "1"
    ChaoxingWorkQuestionType.FILL_BLANK -> "2"
    ChaoxingWorkQuestionType.TRUE_FALSE -> "3"
    ChaoxingWorkQuestionType.SHORT_ANSWER -> "4"
    ChaoxingWorkQuestionType.UNSUPPORTED -> "4"
  }

  private fun stripSimpleHtml(raw: String): String {
    if (raw.isBlank()) return ""
    if (!raw.contains('<')) return raw.trim()
    return Jsoup.parseBodyFragment(raw).text().trim()
  }

  private fun extractEditableShortAnswerWithAttachments(rawHtml: String, baseUrl: HttpUrl?): String {
    val frag = Jsoup.parseBodyFragment(rawHtml).body()
    val parts = ArrayList<String>()
    val plain = cleanExtractedAnswer(frag.text())
    if (plain.isNotBlank()) parts.add(plain)
    val seen = HashSet<String>()
    frag.select("img").forEach { img ->
      val url = extractValidContentImageUrl(img, baseUrl) ?: return@forEach
      if (seen.add(url)) {
        val name = img.attr("alt").trim().ifBlank { url.substringAfterLast('/').substringBefore('?').ifBlank { "图片附件.jpg" } }
        parts.add("[[ATTACH:$name|$url]]")
      }
    }
    extractAttachmentsFromElement(frag, baseUrl).forEach { att ->
      if (seen.add(att.url)) parts.add("[[ATTACH:${att.name}|${att.url}]]")
    }
    return parts.joinToString("\n")
  }

  private fun extractPageAttachments(
    doc: Document,
    baseUrl: HttpUrl?,
    questions: List<ChaoxingWorkQuestion>,
  ): List<ChaoxingWorkAttachment> {
    val qUrls = questions.flatMap { it.attachments }.map { it.url }.toSet()
    return extractAttachmentsFromElement(doc.body(), baseUrl)
      .filterNot { it.url in qUrls }
      .take(12)
  }

  private fun extractAttachmentsFromElement(
    root: Element?,
    baseUrl: HttpUrl?,
  ): List<ChaoxingWorkAttachment> {
    if (root == null) return emptyList()
    val results = LinkedHashMap<String, ChaoxingWorkAttachment>()

    // 1. Chaoxing embedded rich-media / PPT / PDF / Word widgets (iframe/div/span with JSON data or objectid)
    root.select("iframe[data], iframe[src], [objectid], [data-objectid], [class*=ans-attach], [class*=insertdoc], [class*=insertvideo], [class*=insertaudio], .attachNew, .file_box, .attach_list [onclick]").forEach { el ->
      val dataAttr = el.attr("data").trim()
      val jsonObj = if (dataAttr.startsWith("{")) runCatching { json.parseToJsonElement(dataAttr) as? JsonObject }.getOrNull() else null
      val objectId = (jsonObj?.get("objectid") as? JsonPrimitive)?.content?.trim().orEmpty()
        .ifBlank { (jsonObj?.get("objectId") as? JsonPrimitive)?.content?.trim().orEmpty() }
        .ifBlank { el.attr("objectid").ifBlank { el.attr("data-objectid") }.trim() }
        .ifBlank { OBJECT_ID_PARAM_REGEX.find(el.attr("src") + " " + el.attr("href") + " " + el.attr("onclick"))?.groupValues?.getOrNull(1).orEmpty() }
      val rawUrl = (jsonObj?.get("url") as? JsonPrimitive)?.content?.trim().orEmpty()
        .ifBlank { (jsonObj?.get("http") as? JsonPrimitive)?.content?.trim().orEmpty() }
        .ifBlank { (jsonObj?.get("download") as? JsonPrimitive)?.content?.trim().orEmpty() }
        .ifBlank { el.attr("src").trim().takeUnless { it.isBlank() || it.equals("about:blank", true) || it.startsWith("javascript:", true) }.orEmpty() }
      // Skip Chaoxing empty template iframes like /ananas/common-modules/audioplay/audioplay.html?objectid=
      if (objectId.isBlank() && (rawUrl.endsWith("objectid=", true) || rawUrl.contains("objectid=&", true) || rawUrl.contains("audioplay.html", true))) {
        return@forEach
      }
      val isDirectFileUrl = rawUrl.isNotBlank() && ATTACHMENT_EXT_REGEX.containsMatchIn(rawUrl.lowercase())
      // Prefer /ananas/status/<objectId> over module wrapper iframes so we resolve the real filename + playable mp4/pdf URL.
      val resolved = when {
        isDirectFileUrl -> resolveSafeUrl(rawUrl, baseUrl)
        objectId.isNotBlank() -> "$moocApiBase/ananas/status/$objectId"
        rawUrl.isNotBlank() -> resolveSafeUrl(rawUrl, baseUrl)
        else -> null
      } ?: return@forEach

      val jsonName = (jsonObj?.get("name") as? JsonPrimitive)?.content?.trim().orEmpty()
        .ifBlank { (jsonObj?.get("filename") as? JsonPrimitive)?.content?.trim().orEmpty() }
      val jsonType = (jsonObj?.get("type") as? JsonPrimitive)?.content?.trim().orEmpty().trimStart('.').uppercase()
      val clsLower = el.className().lowercase()
      val ext = jsonType
        .ifBlank { ATTACHMENT_EXT_REGEX.find(jsonName.lowercase())?.groupValues?.getOrNull(1)?.uppercase().orEmpty() }
        .ifBlank { ATTACHMENT_EXT_REGEX.find(resolved.lowercase())?.groupValues?.getOrNull(1)?.uppercase().orEmpty() }
        .ifBlank {
          when {
            clsLower.contains("video") || rawUrl.contains("video", true) -> "MP4"
            clsLower.contains("audio") || rawUrl.contains("audio", true) -> "MP3"
            clsLower.contains("ppt") -> "PPTX"
            clsLower.contains("pdf") || rawUrl.contains("/pdf/", true) -> "PDF"
            clsLower.contains("doc") -> "DOCX"
            else -> ""
          }
        }
      val isRelevantEmbed = objectId.isNotBlank() || ext.isNotBlank() || resolved.contains("download", true)
      if (!isRelevantEmbed) return@forEach
      val label = jsonName
        .ifBlank { cleanText(el.text()) }
        .ifBlank {
          when (ext) {
            "MP4", "MOV", "AVI", "MKV", "WEBM" -> "视频附件"
            "PPT", "PPTX" -> "PPT 课件附件"
            "PDF" -> "PDF 文档附件"
            "DOC", "DOCX" -> "Word 文档附件"
            "MP3", "WAV", "M4A" -> "音频附件"
            else -> "查看附件"
          }
        }
      results.putIfAbsent(resolved, ChaoxingWorkAttachment(name = label.take(80), url = resolved, fileType = ext.take(8)))
    }

    // 2. HTML5 <video> / <audio> / <source> tags
    root.select("video, audio").forEach { mediaEl ->
      val src = mediaEl.attr("src").ifBlank { mediaEl.selectFirst("source[src]")?.attr("src").orEmpty() }.trim()
      val resolved = resolveSafeUrl(src, baseUrl) ?: return@forEach
      val isVideo = mediaEl.tagName().equals("video", ignoreCase = true)
      val ext = ATTACHMENT_EXT_REGEX.find(resolved.lowercase())?.groupValues?.getOrNull(1)?.uppercase()
        ?: if (isVideo) "MP4" else "MP3"
      val label = resolved.substringAfterLast('/').substringBefore('?').ifBlank { if (isVideo) "视频附件" else "音频附件" }
      results.putIfAbsent(resolved, ChaoxingWorkAttachment(name = label.take(80), url = resolved, fileType = ext))
    }

    // 3. Standard <a href> / [data-url] attachment links
    root.select("a[href], [data-url]").forEach { el ->
      val rawHref = el.attr("href").ifBlank { el.attr("data-url") }.trim()
      if (rawHref.isBlank() || rawHref.startsWith("javascript:", ignoreCase = true) || rawHref == "#") return@forEach
      val lower = rawHref.lowercase()
      val labelText = cleanText(el.text())
      val hrefObjectId = OBJECT_ID_PARAM_REGEX.find(rawHref)?.groupValues?.getOrNull(1).orEmpty()
      if (hrefObjectId.isBlank() && (lower.endsWith("objectid=") || lower.contains("objectid=&"))) return@forEach
      val looksLikeAttachment = ATTACHMENT_EXT_REGEX.containsMatchIn(lower) ||
        ATTACHMENT_EXT_REGEX.containsMatchIn(labelText.lowercase()) ||
        lower.contains("download") ||
        hrefObjectId.isNotBlank() ||
        el.hasClass("attach") ||
        el.parents().any { it.hasClass("attach") || it.hasClass("file") }
      if (!looksLikeAttachment) return@forEach

      val isDirectFileHref = ATTACHMENT_EXT_REGEX.containsMatchIn(lower)
      val resolved = if (!isDirectFileHref && hrefObjectId.isNotBlank()) {
        "$moocApiBase/ananas/status/$hrefObjectId"
      } else {
        resolveSafeUrl(rawHref, baseUrl) ?: return@forEach
      }
      val label = labelText.ifBlank {
        resolved.substringAfterLast('/').substringBefore('?').ifBlank { "查看附件" }
      }
      val ext = ATTACHMENT_EXT_REGEX.find(lower)?.groupValues?.getOrNull(1)?.uppercase()
        ?: ATTACHMENT_EXT_REGEX.find(labelText.lowercase())?.groupValues?.getOrNull(1)?.uppercase().orEmpty()
      results.putIfAbsent(resolved, ChaoxingWorkAttachment(name = label.take(80), url = resolved, fileType = ext))
    }

    return results.values.toList()
  }

  fun hasStructuredQuestions(html: String): Boolean {
    return html.contains("singleQuesId", ignoreCase = true) ||
      html.contains("questionLi", ignoreCase = true) ||
      html.contains("TiMu", ignoreCase = true) ||
      html.contains("Zy_TItle", ignoreCase = true) ||
      html.contains("mark_name", ignoreCase = true) ||
      html.contains("name=\"questionId\"", ignoreCase = true) ||
      html.contains("name='questionId'", ignoreCase = true) ||
      html.contains("answertype", ignoreCase = true)
  }

  fun extractSubWorkUrl(html: String, baseUrl: String, preferView: Boolean = false): String {
    val base = baseUrl.toHttpUrlOrNull() ?: return ""
    val cpPrefix = extractCpPrefix(html, base)

    val viewPattern = Regex("""["']((?:/mooc-?ans)?/work/phone/selectWorkQuestionYiPiYue\?[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
    val doPattern = Regex("""["']((?:/mooc-?ans)?/work/phone/doHomeWork\?[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
    val ordered = if (preferView) listOf(viewPattern, doPattern) else listOf(doPattern, viewPattern)
    for (pat in ordered) {
      pat.find(html)?.groupValues?.getOrNull(1)?.let { found ->
        resolveWorkPath(found, cpPrefix, base).takeIf(String::isNotBlank)?.let { return it }
      }
    }

    val m = SUB_WORK_LINK_REGEX.find(html)
    if (m != null) {
      resolveWorkPath(m.groupValues.getOrNull(1).orEmpty(), cpPrefix, base)
        .takeIf(String::isNotBlank)
        ?.let { return it }
    }
    return ""
  }

  fun extractGradedDetailUrl(html: String, baseUrl: String): String {
    val base = baseUrl.toHttpUrlOrNull() ?: return ""
    val cpPrefix = extractCpPrefix(html, base)
    val m = GRADED_DETAIL_LINK_REGEX.find(html)
    if (m != null) {
      var rawPath = m.groupValues.getOrNull(1).orEmpty()
      if (rawPath.endsWith("times=", ignoreCase = true)) {
        val timesVal = Regex("""\btimes\s*=\s*["']?(\d+)["']?""").find(html)?.groupValues?.getOrNull(1) ?: "1"
        rawPath += timesVal
      }
      resolveWorkPath(rawPath, cpPrefix, base).takeIf(String::isNotBlank)?.let { return it }
    }
    if (baseUrl.contains("selectWorkQuestionYiPiYue", ignoreCase = true) &&
      !baseUrl.contains("isReport=false", ignoreCase = true)
    ) {
      return base.newBuilder()
        .setQueryParameter("isReport", "false")
        .build()
        .toString()
    }
    return ""
  }

  fun extractCpPrefix(html: String, baseUrl: HttpUrl?): String {
    return CP_VAR_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
      ?.takeIf { it.startsWith("/") }
      ?: baseUrl?.encodedPath?.substringBefore("/work/", "")?.takeIf { it.startsWith("/") }
      ?: "/mooc-ans"
  }

  private fun resolveWorkPath(rawPath: String, cpPrefix: String, baseUrl: HttpUrl?): String {
    val cleaned = rawPath.replace("&amp;", "&").trim()
    if (cleaned.isBlank()) return ""
    val candidate = when {
      cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) || cleaned.startsWith("//") -> cleaned
      cleaned.startsWith("/work/") -> cpPrefix.trimEnd('/') + cleaned
      else -> cleaned
    }
    val resolved = baseUrl?.resolve(candidate)?.toString() ?: candidate
    return upgradeChaoxingHttps(resolved)
  }

  fun resolveSafeUrl(raw: String, baseUrl: HttpUrl?): String? =
    ChaoxingWorkRichContentParser.resolveSafeUrl(raw, baseUrl)

  fun upgradeChaoxingHttps(url: String): String =
    ChaoxingWorkRichContentParser.upgradeChaoxingHttps(url)

  private fun cleanText(raw: String): String = raw.replace(WHITESPACE_REGEX, " ").trim()

  companion object {
    val UPLOAD_ONLY_SUBMIT_SKIP_KEYS = setOf("uploadEnc", "currentUploadEnc", "uploadType")
    val UPLOAD_DOMAIN_REGEX = Regex(
      """(?:ServerHost\.uploadDomain|uploadDomain)\s*[:=][^;\r\n,}]*?["']((?:https?:)?//[^"'\s]+)["']""",
      RegexOption.IGNORE_CASE,
    )
    val UPLOAD_PATH_AFTER_DOMAIN_REGEX = Regex(
      """ServerHost\.uploadDomain\s*\+\s*["'](/[^"'\s?]+(?:\?[^"'\s]*)?)["']""",
      RegexOption.IGNORE_CASE,
    )
    val ANSWER_OR_TYPE_QID_REGEX = Regex("""^(?:answer|type|answertype|score)(\d{4,})$""", RegexOption.IGNORE_CASE)
    val CP_VAR_REGEX = Regex("""(?i)_CP_\s*=\s*["']([^"']+)["']""")
    val ATTACHMENT_EXT_REGEX = Regex("""\.(pdf|docx?|pptx?|xlsx?|wps|rtf|csv|zip|rar|7z|txt|mp3|wav|m4a|aac|ogg|mp4|mov|avi|mkv|flv|webm|m4v|png|jpe?g|webp|gif|heic)(?:$|[?#])""")

    private val NUMERIC_ID_REGEX = Regex("""^\d{3,}$""")
    private val UPLOAD_META_KEYS = setOf(
      "workExamUploadUrl", "workExamUploadCrcUrl", "uploadEnc", "currentUploadEnc", "puid", "uploadType",
    )
    private val REDO_URL_REGEX = Regex("""["']((?:/mooc-?ans)?/work/phone/redo\?[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
    private val GRADED_BLOCK_DETECT_REGEX = Regex("""(?:我的答案|学生答案|學生答案|教师批阅|老师批阅|教師批閱|老師批閱|教师批语|老师批语|教師批語|老師批語|正确答案|正確答案|参考答案|參考答案|Py_answer|Py_tk)""")
    private val STUDENT_ANSWER_HTML_MARKER_REGEX = Regex("""(?:我的答案|学生答案|學生答案|stuAnswerContent|stuAnswer|myAnswer|Py_answer|Briefanswer|answerCon)""")
    private val TEACHER_HEADER_HTML_MARKER_REGEX = Regex("""(?:教师批阅|老师批阅|教師批閱|老師批閱|mark_answer|mark_score)""")
    private val TEACHER_FEEDBACK_HTML_MARKER_REGEX = Regex("""(?:教师批语|老师批语|教師批語|老師批語|教师评语|老师评语|教師評語|老師評語|批阅评语|批閱評語|正确答案|正確答案|参考答案|參考答案|答案解析|rightAnswer|correctAnswer|teacherComment|Py_tk|py_txt|analysis_con)""")

    private val ANSWER_PLACEHOLDER_LABELS = setOf(
      "教师批阅", "老师批阅", "批阅", "待批阅", "未批阅", "我的答案", "学生答案", "未作答", "暂无作答",
      "教師批閱", "老師批閱", "批閱", "待批閱", "未批閱", "學生答案", "暫無作答",
    )
    private val SCORE_ONLY_TEXT_REGEX = Regex("""^\d+(?:\.\d+)?\s*分$""")
    private val LEADING_CHECK_MARK_REGEX = Regex("""^[✓✔√×✗✘\s]+""")
    private val FILL_BLANK_ANSWER_REGEX = Regex("""(?:第\s*\d+\s*空|填空\s*\d+)(?!题)\s*[:：]?\s*([^；;\n]{1,60})""")
    private val TRAILING_FILL_ANSWER_REGEX = Regex("""^(.+?[。？?])\s+[✓✔√×✗]?\s*([^\s。？?]{1,40})$""", RegexOption.DOT_MATCHES_ALL)
    private val OCR_WIDGET_NOISE_REGEX = Regex(
      """(?:识别\s*识别中\.{0,3}\s*公式预览\s*识别结果\s*重新拍照\s*确定\s*提交|识别中\.{0,3}\s*公式预览|公式预览\s*识别结果\s*重新拍照\s*确定\s*提交)""",
    )
    private val TEACHER_FEEDBACK_PREFIX_REGEX = Regex("""^(?:教师批语|老师批语|教師批語|老師批語|教师评语|老师评语|教師評語|老師評語|批阅评语|批閱評語|评语|評語)\s*[:：]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val LEADING_INDEX_REGEX = Regex("""^\d+\s*[.、．]\s*""")
    private val LEADING_TYPE_SCORE_PAREN_REGEX = Regex(
      """^\s*[（(]\s*(单选题|多选题|判断题|填空题|简答题|论述题|计算题|名词解释|综合题|阅读理解)(?:\s*[,，、]\s*(\d+(?:\.\d+)?)\s*分?)?\s*[）)]\s*""",
    )
    private val GRADED_TAIL_SPLIT_REGEX = Regex("""\s*(?:教师批阅|老师批阅|教師批閱|老師批閱|我的答案\s*[:：]|学生答案\s*[:：]|學生答案\s*[:：]|正确答案\s*[:：]?|正確答案\s*[:：]?|参考答案\s*[:：]?|參考答案\s*[:：]?|答案解析\s*[:：]|批阅得分\s*[:：]?|批閱得分\s*[:：]?)""")
    private val INLINE_OPTION_MARKER_REGEX = Regex("""(?:^|\s)([A-H])\s*[.、．]\s*""")
    private val INLINE_MY_ANSWER_REGEX = Regex("""(?:我的答案|学生答案|學生答案)\s*[:：]\s*(.+?)(?=\s*(?:正确答案|正確答案|参考答案|參考答案|答案解析\s*[:：]|解析\s*[:：]|批阅得分|批閱得分|得\s*\d+(?:\.\d+)?\s*分|教师批阅|教師批閱|$))""")
    private val INLINE_CORRECT_ANSWER_REGEX = Regex("""(?:正确答案|正確答案|参考答案|參考答案)\s*[:：]?\s*(.+?)(?=\s*(?:我的答案|学生答案|學生答案|答案解析\s*[:：]|解析\s*[:：]|批阅得分|批閱得分|得\s*\d+(?:\.\d+)?\s*分|教师评语|教師評語|$))""")
    private val TRAILING_EARNED_SCORE_REGEX = Regex("""\s*(?:得分|批阅得分|批閱得分|得)\s*[:：]?\s*\d+(?:\.\d+)?\s*分?\s*$""")
    private val EARNED_SCORE_REGEX = Regex("""(?:批阅得分|批閱得分|得分|得)\s*[:：]?\s*(\d+(?:\.\d+)?)\s*分""")
    private val NUMERIC_SCORE_REGEX = Regex("""(\d+(?:\.\d+)?)""")
    private val ATTACH_MARKER_REGEX = Regex("""^\[\[ATTACH:([^|\]]+)\|([^\]]+)\]\]$""")
    private val QID_DIGITS_REGEX = Regex("""\d{5,}""")
    private val SCORE_REGEX = Regex("""(?:成绩|总分)\s*[:：]\s*(\d+(?:\.\d+)?)""")
    private val SCORE_PAREN_REGEX = Regex("""[（(][^）)]*?(\d+(?:\.\d+)?\s*分)\s*[）)]""")
    private val TEACHER_COMMENT_REGEX = Regex("""(?:教师评语|老师评语|评语)\s*[:：]\s*([^\n\r]{2,200})""")
    private val QUESTION_TYPE_REGEX = Regex("""[（(\[【]\s*(单选题|多选题|判断题|填空题|简答题|论述题|计算题|名词解释|综合题|阅读理解)(?:\s*[,，][^）)\]】]*)?\s*[）)\]】]""")
    private val EXAM_TITLE_REGEX = Regex("""(?:期中考试|期末考试|在线考试|随堂考试|期中试卷|期末试卷|闭卷考试|exam)""", RegexOption.IGNORE_CASE)
    private val OBJECT_ID_PARAM_REGEX = Regex("""(?:objectid|objectId)\s*[=:]\s*["']?([A-Za-z0-9_-]{8,64})""")
    private val SUB_WORK_LINK_REGEX = Regex(
      """(?:href|src)\s*=\s*["']([^"']*(?:/mooc2/work/dowork|/work/doHomeWorkNew|/work/phone/doHomeWork|/work/phone/selectWorkQuestionYiPiYue|/work/view)[^"']*)["']""",
      RegexOption.IGNORE_CASE,
    )
    private val GRADED_DETAIL_LINK_REGEX = Regex(
      """["']((?:/mooc-?ans)?/work/phone/selectWorkQuestionYiPiYue\?[^"'\s<>]*isReport=false[^"'\s<>]*)["']""",
      RegexOption.IGNORE_CASE,
    )
    private val SUBMIT_PATH_REGEX = Regex(
      """["']((?:/mooc-?ans)?/work/(?:phone/)?(?:doNormalHomeWorkSubmit|addStudentWorkNew|saveWork|submitWork)[^"'\s<>]*)["']""",
      RegexOption.IGNORE_CASE,
    )
  }
}
