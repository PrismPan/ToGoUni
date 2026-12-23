package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.model.ChaoxingTodoItem
import com.togouni.core.model.ChaoxingWorkAttachment
import com.togouni.core.model.ChaoxingWorkDetail
import com.togouni.core.model.ChaoxingWorkQuestion
import com.togouni.core.model.ChaoxingWorkQuestionType
import com.togouni.core.model.ChaoxingWorkSubmitOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup

/**
 * Compliant native homework engine for Chaoxing (V1.6.2).
 *
 * Grounded in live Tiangong University (fid=2276) mobile `task-work` -> `doHomeWork` /
 * `selectWorkQuestionYiPiYue` diagnostics:
 * 1. Follows the authenticated `task-work` mobile card 1-hop into `doHomeWork` (pending/redo)
 *    or `selectWorkQuestionYiPiYue` (completed report + detailed graded review).
 * 2. Delegates HTML/JSON parsing, question/option/grading extraction, and payload formatting
 *    to [ChaoxingWorkHtmlParser].
 * 3. Supports strictly user-triggered manual cloud draft save (`tempSave=true`) and manual
 *    homework submission (`tempSave=false`) for standard objective & short-answer questions.
 * 4. Automatically enforces compliance guardrails: timed/proctored exams, CAPTCHA challenges,
 *    audio/video/formula-heavy or unsupported interactive items fall back cleanly to the
 *    authenticated in-app official WebView (`canNativeSubmit = false`).
 */
class ChaoxingWorkEngine(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore? = null,
  private val vault: SecureVault? = null,
  private val moocApiBase: String = "https://mooc1-api.chaoxing.com",
) {

  private val json = Json { ignoreUnknownKeys = true }
  private val parser = ChaoxingWorkHtmlParser(moocApiBase = moocApiBase, json = json)

  suspend fun fetchWorkDetail(
    todo: ChaoxingTodoItem,
    forceRedo: Boolean = false,
    explicitRedoUrl: String = "",
  ): Result<ChaoxingWorkDetail> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      val startUrl = if (forceRedo && explicitRedoUrl.isNotBlank()) explicitRedoUrl.trim() else todo.detailUrl.trim()
      if (startUrl.isBlank()) {
        return@runSuspendCatching ChaoxingWorkDetail(
          workId = todo.id,
          title = todo.title,
          courseName = todo.courseName,
          statusText = todo.displayStatusLabel,
          deadlineText = todo.deadlineText,
          hasComplexContent = true,
          canNativeSubmit = false,
          nativeFallbackReason = "未获取到作业详情链接，请在官方学习通 App 中查看",
          detailUrl = "",
          fetchedAtEpochMs = System.currentTimeMillis(),
        )
      }

      val firstFetch = fetchHtml(parser.upgradeChaoxingHttps(startUrl), referer = "$moocApiBase/mooc-ans/work/stu-work")
      var effectiveHtml = firstFetch.body
      var effectiveUrl = firstFetch.finalUrl
      var reportScoreFallback = ""
      var reportCommentFallback = ""
      val hop0Doc = Jsoup.parse(firstFetch.body, firstFetch.finalUrl)
      var canRedoFromHops = parser.detectCanRedo(firstFetch.body, hop0Doc)
      var redoUrlFromHops = explicitRedoUrl.trim().ifBlank { parser.extractRedoUrl(firstFetch.body, firstFetch.finalUrl) }
      var liveDeadlineFromHops = parser.extractLiveDeadline(hop0Doc)

      // Hop 1: mobile `task-work` card -> `redo`/`doHomeWork` (pending or redo) or `selectWorkQuestionYiPiYue` (completed)
      val subUrl = if (forceRedo) {
        parser.extractRedoUrl(effectiveHtml, effectiveUrl).ifBlank {
          extractSubWorkUrl(effectiveHtml, effectiveUrl, preferView = false)
        }
      } else {
        extractSubWorkUrl(effectiveHtml, effectiveUrl, preferView = todo.isCompleted)
      }
      if (subUrl.isNotBlank() && subUrl != effectiveUrl && !parser.hasStructuredQuestions(effectiveHtml)) {
        runSuspendCatching {
          val secondFetch = fetchHtml(parser.upgradeChaoxingHttps(subUrl), referer = effectiveUrl)
          if (secondFetch.body.length > 200) {
            effectiveHtml = secondFetch.body
            effectiveUrl = secondFetch.finalUrl
            val hop1Doc = Jsoup.parse(effectiveHtml, effectiveUrl)
            if (parser.detectCanRedo(effectiveHtml, hop1Doc)) canRedoFromHops = true
            if (redoUrlFromHops.isBlank()) redoUrlFromHops = parser.extractRedoUrl(effectiveHtml, effectiveUrl)
            if (liveDeadlineFromHops.isBlank()) liveDeadlineFromHops = parser.extractLiveDeadline(hop1Doc)
          }
        }
      }

      // In forceRedo mode, if hop1 landed on a transitional redo/task page, follow 1 more hop into doHomeWork
      if (forceRedo && !parser.hasStructuredQuestions(effectiveHtml)) {
        val nextDoUrl = extractSubWorkUrl(effectiveHtml, effectiveUrl, preferView = false)
        if (nextDoUrl.isNotBlank() && nextDoUrl != effectiveUrl) {
          runSuspendCatching {
            val redoFetch = fetchHtml(parser.upgradeChaoxingHttps(nextDoUrl), referer = effectiveUrl)
            if (redoFetch.body.length > 200) {
              effectiveHtml = redoFetch.body
              effectiveUrl = redoFetch.finalUrl
            }
          }
        }
      }

      // Hop 2 (completed read-only works only): `作业报告` -> detailed graded question view (`isReport=false`)
      if (todo.isCompleted && !forceRedo && (
          effectiveHtml.contains("isReport=false", ignoreCase = true) ||
            (effectiveUrl.contains("selectWorkQuestionYiPiYue", ignoreCase = true) && !parser.hasStructuredQuestions(effectiveHtml))
          )
      ) {
        val reportDoc = Jsoup.parse(effectiveHtml, effectiveUrl)
        reportScoreFallback = parser.extractScore(reportDoc, effectiveHtml)
        reportCommentFallback = parser.extractTeacherComment(reportDoc)
        if (parser.detectCanRedo(effectiveHtml, reportDoc)) canRedoFromHops = true
        if (redoUrlFromHops.isBlank()) redoUrlFromHops = parser.extractRedoUrl(effectiveHtml, effectiveUrl)
        val detailViewUrl = parser.extractGradedDetailUrl(effectiveHtml, effectiveUrl)
        if (detailViewUrl.isNotBlank() && detailViewUrl != effectiveUrl) {
          runSuspendCatching {
            val thirdFetch = fetchHtml(parser.upgradeChaoxingHttps(detailViewUrl), referer = effectiveUrl)
            if (thirdFetch.body.length > 300) {
              effectiveHtml = thirdFetch.body
              effectiveUrl = thirdFetch.finalUrl
            }
          }
        }
      }

      var parsed = parseWorkDetailHtml(
        html = effectiveHtml,
        finalUrl = effectiveUrl,
        todo = todo,
        fallbackScore = reportScoreFallback,
        fallbackComment = reportCommentFallback,
        canRedoFromHops = canRedoFromHops,
        redoUrlFromHops = redoUrlFromHops,
        liveDeadlineFromHops = liveDeadlineFromHops,
        isRedoMode = forceRedo,
      )
      if ((!todo.isCompleted || forceRedo) &&
        parsed.questions.size == 1 &&
        parsed.hiddenFormFields.containsKey("index") &&
        parsed.hiddenFormFields.containsKey("questionId") &&
        (effectiveHtml.contains("getTheNextQuestion", ignoreCase = true) ||
          (parsed.hiddenFormFields["index"]?.trim()?.toIntOrNull() ?: 0) > 0)
      ) {
        parsed = fetchPaginatedSingleQuestions(
          firstDetail = parsed,
          firstHtml = effectiveHtml,
          firstUrl = effectiveUrl,
          todo = todo,
          forceRedo = forceRedo,
          canRedoFromHops = canRedoFromHops,
          redoUrlFromHops = redoUrlFromHops,
          liveDeadlineFromHops = liveDeadlineFromHops,
        )
      }
      if ((!todo.isCompleted || forceRedo) &&
        parsed.hiddenFormFields["workExamUploadUrl"].isNullOrBlank() &&
        parsed.hiddenFormFields["workExamUploadCrcUrl"].isNullOrBlank()
      ) {
        val resolvedFromScript = resolveUploadUrlFromPageScripts(effectiveHtml, effectiveUrl)
        if (resolvedFromScript.isNotBlank()) {
          val updatedFields = parsed.hiddenFormFields.toMutableMap()
          updatedFields["workExamUploadUrl"] = resolvedFromScript
          parsed = parsed.copy(hiddenFormFields = updatedFields)
        }
      }
      resolveAnanasAttachmentsInDetail(parsed, referer = effectiveUrl)
    }
  }

  private suspend fun fetchPaginatedSingleQuestions(
    firstDetail: ChaoxingWorkDetail,
    firstHtml: String,
    firstUrl: String,
    todo: ChaoxingTodoItem,
    forceRedo: Boolean,
    canRedoFromHops: Boolean,
    redoUrlFromHops: String,
    liveDeadlineFromHops: String,
  ): ChaoxingWorkDetail {
    val firstQ = firstDetail.questions.firstOrNull() ?: return firstDetail
    val firstQid = firstQ.questionId.trim()
    if (firstQid.isBlank()) return firstDetail
    val startIndex = (firstDetail.hiddenFormFields["index"]?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0)
    val seenQids = LinkedHashSet<String>().apply { add(firstQid) }
    val questionsByIndex = java.util.TreeMap<Int, ChaoxingWorkQuestion>().apply {
      put(startIndex, firstQ)
    }
    val mergedHidden = LinkedHashMap(firstDetail.hiddenFormFields).apply {
      put("_qIndex_$firstQid", startIndex.toString())
    }
    val mergedAttachments = LinkedHashMap<String, ChaoxingWorkAttachment>().apply {
      firstDetail.attachments.forEach { put(it.url, it) }
    }
    var currentHidden = firstDetail.hiddenFormFields
    var currentReferer = firstUrl

    suspend fun fetchAndMergeIndex(targetIdx: Int): Boolean {
      val nextUrl = buildIndexedDoHomeWorkUrl(
        baseUrl = firstUrl,
        html = firstHtml,
        hiddenFields = currentHidden,
        targetIndex = targetIdx,
      )
      if (nextUrl.isBlank()) return false
      val nextFetch = runSuspendCatching { fetchHtml(parser.upgradeChaoxingHttps(nextUrl), referer = currentReferer) }.getOrNull()
        ?: return false
      if (nextFetch.body.length < 200) return false
      val nextParsed = parseWorkDetailHtml(
        html = nextFetch.body,
        finalUrl = nextFetch.finalUrl,
        todo = todo,
        canRedoFromHops = canRedoFromHops,
        redoUrlFromHops = redoUrlFromHops,
        liveDeadlineFromHops = liveDeadlineFromHops,
        isRedoMode = forceRedo,
      )
      val nextQ = nextParsed.questions.firstOrNull() ?: return false
      val nextQid = nextQ.questionId.trim()
      if (nextQid.isBlank() || !seenQids.add(nextQid)) return false
      val pageIdx = nextParsed.hiddenFormFields["index"]?.trim()?.toIntOrNull() ?: targetIdx
      questionsByIndex[pageIdx] = nextQ
      mergedHidden["_qIndex_$nextQid"] = pageIdx.toString()
      listOf("type$nextQid", "answertype$nextQid", "score$nextQid", "answer$nextQid").forEach { key ->
        nextParsed.hiddenFormFields[key]?.let { mergedHidden[key] = it }
      }
      nextParsed.attachments.forEach { mergedAttachments.putIfAbsent(it.url, it) }
      if (nextParsed.hiddenFormFields.isNotEmpty()) {
        currentHidden = nextParsed.hiddenFormFields
      }
      currentReferer = nextFetch.finalUrl
      return true
    }

    // After a cloud tempSave, Chaoxing resumes doHomeWork at the last saved index (often N-1).
    // Backfill 0 until startIndex with bounded concurrency (Semaphore(3)), then merge deterministically
    // before scanning forward from startIndex + 1.
    val backfillCount = startIndex.coerceAtMost(MAX_PAGINATED_QUESTIONS)
    if (backfillCount > 0) {
      val gate = Semaphore(3)
      val snapshotHidden = currentHidden
      val backfilled = coroutineScope {
        (0 until backfillCount).map { targetIdx ->
          async {
            gate.withPermit {
              val nextUrl = buildIndexedDoHomeWorkUrl(
                baseUrl = firstUrl,
                html = firstHtml,
                hiddenFields = snapshotHidden,
                targetIndex = targetIdx,
              )
              if (nextUrl.isBlank()) return@withPermit null
              val nextFetch = runSuspendCatching { fetchHtml(parser.upgradeChaoxingHttps(nextUrl), referer = firstUrl) }.getOrNull()
                ?: return@withPermit null
              if (nextFetch.body.length < 200) return@withPermit null
              targetIdx to parseWorkDetailHtml(
                html = nextFetch.body,
                finalUrl = nextFetch.finalUrl,
                todo = todo,
                canRedoFromHops = canRedoFromHops,
                redoUrlFromHops = redoUrlFromHops,
                liveDeadlineFromHops = liveDeadlineFromHops,
                isRedoMode = forceRedo,
              )
            }
          }
        }.awaitAll()
      }
      backfilled.filterNotNull().sortedBy { it.first }.forEach { (targetIdx, nextParsed) ->
        val nextQ = nextParsed.questions.firstOrNull() ?: return@forEach
        val nextQid = nextQ.questionId.trim()
        if (nextQid.isBlank() || !seenQids.add(nextQid)) return@forEach
        val pageIdx = nextParsed.hiddenFormFields["index"]?.trim()?.toIntOrNull() ?: targetIdx
        questionsByIndex[pageIdx] = nextQ
        mergedHidden["_qIndex_$nextQid"] = pageIdx.toString()
        listOf("type$nextQid", "answertype$nextQid", "score$nextQid", "answer$nextQid").forEach { key ->
          nextParsed.hiddenFormFields[key]?.let { mergedHidden[key] = it }
        }
        nextParsed.attachments.forEach { mergedAttachments.putIfAbsent(it.url, it) }
      }
    }
    for (offset in 1..MAX_PAGINATED_QUESTIONS) {
      if (!fetchAndMergeIndex(startIndex + offset)) break
    }

    if (questionsByIndex.size <= 1) return firstDetail
    val orderedQuestions = questionsByIndex.values.mapIndexed { i, q -> q.copy(index = i + 1) }
    mergedHidden["_paginatedSingleMode"] = "true"
    return firstDetail.copy(
      questions = orderedQuestions,
      hiddenFormFields = mergedHidden,
      attachments = mergedAttachments.values.toList(),
    )
  }

  internal fun buildIndexedDoHomeWorkUrl(
    baseUrl: String,
    html: String,
    hiddenFields: Map<String, String>,
    targetIndex: Int,
  ): String {
    val parsedBase = baseUrl.toHttpUrlOrNull() ?: moocApiBase.toHttpUrlOrNull() ?: return ""
    val cpPrefix = ChaoxingWorkHtmlParser.CP_VAR_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      .ifBlank {
        val p = parsedBase.encodedPath
        when {
          p.startsWith("/mooc2-ans/") -> "/mooc2-ans"
          p.startsWith("/mooc-ans/") -> "/mooc-ans"
          else -> "/mooc-ans"
        }
      }.trimEnd('/')
    val courseId = hiddenFields["courseId"]?.trim().orEmpty().ifBlank { parsedBase.queryParameter("courseId").orEmpty() }
    val classId = hiddenFields["classId"]?.trim().orEmpty().ifBlank { parsedBase.queryParameter("classId").orEmpty() }
    val workId = hiddenFields["workRelationId"]?.trim().orEmpty()
      .ifBlank { hiddenFields["workId"]?.trim().orEmpty() }
      .ifBlank { parsedBase.queryParameter("workId").orEmpty() }
    val workAnswerId = hiddenFields["workRelationAnswerId"]?.trim().orEmpty()
      .ifBlank { hiddenFields["workAnswerId"]?.trim().orEmpty() }
      .ifBlank { parsedBase.queryParameter("workAnswerId").orEmpty() }
    val knowledgeId = hiddenFields["knowledgeid"]?.trim().orEmpty().ifBlank { "0" }
    val enc = hiddenFields["enc"]?.trim().orEmpty().ifBlank { parsedBase.queryParameter("enc").orEmpty() }
    val source = hiddenFields["source"]?.trim().orEmpty().ifBlank { "0" }
    val vx = hiddenFields["vx"]?.trim().orEmpty()
    val cpi = hiddenFields["cpi"]?.trim().orEmpty().ifBlank { parsedBase.queryParameter("cpi").orEmpty() }
    if (courseId.isBlank() || workId.isBlank()) return ""

    val builder = parsedBase.newBuilder()
      .encodedPath("$cpPrefix/work/phone/doHomeWork")
      .query(null)
      .addQueryParameter("courseId", courseId)
      .addQueryParameter("classId", classId)
      .addQueryParameter("workId", workId)
      .addQueryParameter("workAnswerId", workAnswerId)
      .addQueryParameter("knowledgeid", knowledgeId)
      .addQueryParameter("enc", enc)
      .addQueryParameter("mooc", "1")
      .addQueryParameter("source", source)
      .addQueryParameter("index", targetIndex.toString())
    if (vx == "1") {
      builder.addQueryParameter("vx", "1")
    }
    if (cpi.isNotBlank()) {
      builder.addQueryParameter("cpi", cpi)
    }
    builder.addQueryParameter("keyboardDisplayRequiresUserAction", "1")
    return builder.build().toString()
  }

  /**
   * Strictly user-triggered manual cloud draft save ([tempSave] = true) or final submission
   * ([tempSave] = false) against Chaoxing's verified mobile homework endpoint.
   */
  suspend fun submitWork(
    detail: ChaoxingWorkDetail,
    answers: Map<String, String>,
    tempSave: Boolean,
  ): Result<ChaoxingWorkSubmitOutcome> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      if (!detail.canNativeSubmit) {
        return@runSuspendCatching ChaoxingWorkSubmitOutcome(
          success = false,
          isTempSave = tempSave,
          message = detail.nativeFallbackReason.ifBlank { "当前作业需在应用内官方页完成提交" },
          requiresWebFallback = true,
        )
      }
      val targetUrl = parser.upgradeChaoxingHttps(
        detail.submitUrl.ifBlank { "$moocApiBase/mooc-ans/work/addStudentWorkNew" },
      )
      val payload = LinkedHashMap<String, String>()
      detail.hiddenFormFields.forEach { (k, v) ->
        if (!k.startsWith("workExamUpload", ignoreCase = true) && !k.startsWith("_") && k !in ChaoxingWorkHtmlParser.UPLOAD_ONLY_SUBMIT_SKIP_KEYS) {
          payload[k] = v
        }
      }

      val detailHttpUrl = detail.detailUrl.toHttpUrlOrNull()
      val cpiVal = payload["cpi"]?.trim().orEmpty()
        .ifBlank { detailHttpUrl?.queryParameter("cpi")?.trim().orEmpty() }
      if (cpiVal.isNotBlank()) {
        payload.putIfAbsent("cpi", cpiVal)
      }

      // Standard mobile Chaoxing work submission parameters
      payload["tempSave"] = if (tempSave) "true" else "false"
      payload["pyFlag"] = if (tempSave) "1" else ""
      payload.putIfAbsent("ua", "app")
      payload.putIfAbsent("formType", "post")
      payload.putIfAbsent("saveStatus", "1")
      payload.putIfAbsent("version", "1")
      if (payload["workId"].isNullOrBlank() && !payload["workRelationId"].isNullOrBlank()) {
        payload["workId"] = payload["workRelationId"].orEmpty()
      }
      if (payload["workAnswerId"].isNullOrBlank() && !payload["workRelationAnswerId"].isNullOrBlank()) {
        payload["workAnswerId"] = payload["workRelationAnswerId"].orEmpty()
      }

      val questionIds = ArrayList<String>()
      detail.questions.forEach { q ->
        val qid = q.questionId.trim()
        if (qid.isBlank()) return@forEach
        questionIds.add(qid)
        val rawAnswer = answers[qid].orEmpty().trim()
        val hadPriorShortAnswer = q.questionType == ChaoxingWorkQuestionType.SHORT_ANSWER &&
          (q.myAnswer.isNotBlank() || !detail.hiddenFormFields["answer$qid"].isNullOrBlank())
        val formatted = if (rawAnswer.isBlank() && hadPriorShortAnswer) {
          // Chaoxing's tempSave ignores completely blank answer<qid> instead of clearing prior HTML/attachments.
          "<p><br/></p>"
        } else {
          parser.formatAnswerForSubmit(q.questionType, rawAnswer)
        }
        payload["answer$qid"] = formatted
        if (!payload.containsKey("answertype$qid") && !payload.containsKey("type$qid")) {
          payload["type$qid"] = parser.typeCodeFor(q.questionType)
        }
      }
      if (questionIds.isNotEmpty() && payload["answerwqbid"].isNullOrBlank()) {
        payload["answerwqbid"] = questionIds.joinToString(",") + ","
      }

      val isMobileNormalSubmit = targetUrl.contains("doNormalHomeWorkSubmit", ignoreCase = true)
      // Mobile doHomeWork submits to /work/phone/doNormalHomeWorkSubmit?tempSave=true|false;
      // PC addStudentWorkNew validates _classId, courseid, token (=encWork), totalQuestionNum & tempsave in query string.
      val finalSubmitUrl = targetUrl.toHttpUrlOrNull()?.let { parsed ->
        val b = parsed.newBuilder()
        if (isMobileNormalSubmit) {
          b.setQueryParameter("tempSave", if (tempSave) "true" else "false")
        } else {
          val classIdVal = payload["classId"]?.trim().orEmpty()
          val courseIdVal = payload["courseId"]?.trim().orEmpty()
          val tokenVal = payload["encWork"]?.trim().orEmpty().ifBlank { payload["enc"]?.trim().orEmpty() }
          if (classIdVal.isNotBlank() && parsed.queryParameter("_classId").isNullOrBlank()) {
            b.addQueryParameter("_classId", classIdVal)
          }
          if (courseIdVal.isNotBlank() && parsed.queryParameter("courseid").isNullOrBlank()) {
            b.addQueryParameter("courseid", courseIdVal)
          }
          if (tokenVal.isNotBlank() && parsed.queryParameter("token").isNullOrBlank()) {
            b.addQueryParameter("token", tokenVal)
          }
          if (parsed.queryParameter("totalQuestionNum").isNullOrBlank()) {
            b.addQueryParameter("totalQuestionNum", detail.questions.size.toString())
          }
          if (parsed.queryParameter("ua").isNullOrBlank()) b.addQueryParameter("ua", "app")
          if (parsed.queryParameter("formType").isNullOrBlank()) b.addQueryParameter("formType", "post")
          if (parsed.queryParameter("saveStatus").isNullOrBlank()) b.addQueryParameter("saveStatus", "1")
          if (parsed.queryParameter("version").isNullOrBlank()) b.addQueryParameter("version", "1")
          if (tempSave && parsed.queryParameter("tempsave").isNullOrBlank()) {
            b.addQueryParameter("tempsave", "1")
          }
          if (cpiVal.isNotBlank() && parsed.queryParameter("cpi").isNullOrBlank()) {
            b.addQueryParameter("cpi", cpiVal)
          }
        }
        b.build().toString()
      } ?: targetUrl

      suspend fun executeSubmitRaw(
        urlStr: String,
        bodyFields: Map<String, String>,
        stepTempSave: Boolean,
      ): Pair<ChaoxingWorkSubmitOutcome, String> {
        val fb = FormBody.Builder()
        bodyFields.forEach { (k, v) -> fb.add(k, v) }
        val req = Request.Builder()
          .url(urlStr)
          .header("User-Agent", WORK_MOBILE_UA)
          .header("Accept", "application/json, text/javascript, */*; q=0.01")
          .header("X-Requested-With", "XMLHttpRequest")
          .header("Referer", detail.detailUrl.ifBlank { "$moocApiBase/mooc-ans/work/stu-work" })
          .post(fb.build())
          .build()
        return httpClient.newCall(req).awaitResponse().use { resp ->
          val bodyText = resp.body?.string().orEmpty()
          parseSubmitResponse(httpCode = resp.code, body = bodyText, tempSave = stepTempSave) to bodyText
        }
      }

      suspend fun executeSubmit(urlStr: String, bodyFields: Map<String, String>): ChaoxingWorkSubmitOutcome =
        executeSubmitRaw(urlStr, bodyFields, tempSave).first

      // Paginated mobile single-question homework: Chaoxing expects one doNormalHomeWorkSubmit POST per question
      // (with its own questionId, index, answer<qid>, type<qid>, score<qid>); intermediate steps use tempSave=true.
      val isPaginatedSingle = isMobileNormalSubmit &&
        detail.hiddenFormFields["_paginatedSingleMode"] == "true" &&
        questionIds.size > 1
      if (isPaginatedSingle) {
        val validQuestions = detail.questions.filter { it.questionId.isNotBlank() }
        var currentAnswerId = payload["workRelationAnswerId"]?.trim().orEmpty()
        for ((idx, q) in validQuestions.withIndex()) {
          val qid = q.questionId.trim()
          val isLast = idx == validQuestions.lastIndex
          val stepTempSave = if (tempSave) true else !isLast
          val qPayload = LinkedHashMap<String, String>()
          payload.forEach { (k, v) ->
            if (!ChaoxingWorkHtmlParser.ANSWER_OR_TYPE_QID_REGEX.matches(k) && k != "answerwqbid" && k != "questionId" && k != "index") {
              qPayload[k] = v
            }
          }
          qPayload["questionId"] = qid
          qPayload["index"] = detail.hiddenFormFields["_qIndex_$qid"]?.trim().orEmpty().ifBlank { idx.toString() }
          qPayload["tempSave"] = if (stepTempSave) "true" else "false"
          qPayload["pyFlag"] = if (stepTempSave) "1" else ""
          if (currentAnswerId.isNotBlank()) {
            qPayload["workRelationAnswerId"] = currentAnswerId
            qPayload["workAnswerId"] = currentAnswerId
          }
          qPayload["answer$qid"] = payload["answer$qid"].orEmpty()
          listOf("type$qid", "answertype$qid", "score$qid").forEach { key ->
            payload[key]?.let { qPayload[key] = it }
          }
          if (!qPayload.containsKey("type$qid") && !qPayload.containsKey("answertype$qid")) {
            qPayload["type$qid"] = parser.typeCodeFor(q.questionType)
          }
          qPayload["answerwqbid"] = "$qid,"
          val stepUrl = targetUrl.toHttpUrlOrNull()?.newBuilder()
            ?.setQueryParameter("tempSave", if (stepTempSave) "true" else "false")
            ?.build()
            ?.toString()
            ?: finalSubmitUrl
          val (stepOutcome, stepBody) = executeSubmitRaw(stepUrl, qPayload, stepTempSave)
          if (!stepOutcome.success) {
            return@runSuspendCatching stepOutcome.copy(
              isTempSave = tempSave,
              message = "第 ${idx + 1} 题：${stepOutcome.message}",
            )
          }
          val returnedAnswerId = parser.extractNumericDataFromSubmitBody(stepBody)
          if (returnedAnswerId.isNotBlank()) {
            currentAnswerId = returnedAnswerId
          }
        }
        return@runSuspendCatching ChaoxingWorkSubmitOutcome(
          success = true,
          isTempSave = tempSave,
          message = if (tempSave) "已将全部 ${validQuestions.size} 题暂存到学习通云端" else "全部 ${validQuestions.size} 题已提交成功",
        )
      }

      val firstOutcome = executeSubmit(finalSubmitUrl, payload)
      if (!isMobileNormalSubmit && !firstOutcome.success && (firstOutcome.message.contains("code-2", ignoreCase = true) || firstOutcome.message.contains("无效的参数"))) {
        val altToken = payload["enc"]?.trim().orEmpty()
        val altUrl = targetUrl.toHttpUrlOrNull()?.let { parsed ->
          val b = parsed.newBuilder()
          val classIdVal = payload["classId"]?.trim().orEmpty()
          val courseIdVal = payload["courseId"]?.trim().orEmpty()
          if (classIdVal.isNotBlank()) b.setQueryParameter("_classId", classIdVal)
          if (courseIdVal.isNotBlank()) b.setQueryParameter("courseid", courseIdVal)
          if (altToken.isNotBlank()) b.setQueryParameter("token", altToken)
          b.setQueryParameter("totalQuestionNum", detail.questions.size.toString())
          b.setQueryParameter("ua", "mobile")
          b.setQueryParameter("isphone", "true")
          b.setQueryParameter("formType", "post")
          b.setQueryParameter("saveStatus", "1")
          b.setQueryParameter("version", "1")
          if (tempSave) b.setQueryParameter("tempsave", "1")
          if (cpiVal.isNotBlank()) b.setQueryParameter("cpi", cpiVal)
          b.build().toString()
        }
        if (!altUrl.isNullOrBlank() && altUrl != finalSubmitUrl) {
          val altPayload = LinkedHashMap(payload).apply {
            this["ua"] = "mobile"
            this["isphone"] = "true"
            if (tempSave) this["tempsave"] = "1"
          }
          return@runSuspendCatching executeSubmit(altUrl, altPayload)
        }
      }
      firstOutcome
    }
  }

  /**
   * Uploads a user-selected image or document attachment for a short-answer question using the
   * upload endpoint dynamically embedded in the live homework form (`workExamUploadUrl`).
   */
  suspend fun uploadWorkAttachment(
    detail: ChaoxingWorkDetail,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
  ): Result<ChaoxingWorkAttachment> = withContext(Dispatchers.IO) {
    runSuspendCatching {
      require(bytes.isNotEmpty()) { "所选文件内容为空" }
      require(bytes.size <= MAX_UPLOAD_BYTES) { "附件大小不能超过 25 MB" }

      val rawUploadUrl = detail.hiddenFormFields["workExamUploadUrl"]?.trim().orEmpty()
        .ifBlank { detail.hiddenFormFields["workExamUploadCrcUrl"]?.trim().orEmpty() }
      if (rawUploadUrl.isBlank()) {
        error("当前作业页面未提供原生上传接口，请切到官方页上传附件")
      }
      val baseUrl = detail.detailUrl.toHttpUrlOrNull() ?: moocApiBase.toHttpUrlOrNull()
      val resolvedUploadUrl = parser.resolveSafeUrl(rawUploadUrl, baseUrl)
        ?: error("附件上传地址解析失败，请切到官方页上传")

      val isUploadBase64 = resolvedUploadUrl.contains("uploadBase64", ignoreCase = true)
      val uploadOrigin = resolvedUploadUrl.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}${if (it.port != 80 && it.port != 443) ":${it.port}" else ""}" }.orEmpty()
      val freshPanToken = if (!isUploadBase64 && uploadOrigin.isNotBlank()) fetchPanUploadToken(uploadOrigin, detail.detailUrl) else ""
      val uploadToken = freshPanToken.ifBlank {
        detail.hiddenFormFields["currentUploadEnc"]
          ?.ifBlank { detail.hiddenFormFields["uploadEnc"].orEmpty() }
          .orEmpty()
          .trim()
      }
      val puid = detail.hiddenFormFields["puid"]?.trim().orEmpty()
        .ifBlank { resolveUidFromCookies(resolvedUploadUrl.toHttpUrlOrNull()) }
        .ifBlank { resolveUidFromCookies(baseUrl) }
        .ifBlank { baseUrl?.queryParameter("userId")?.trim().orEmpty() }
        .ifBlank { baseUrl?.queryParameter("uid")?.trim().orEmpty() }

      val safeName = fileName.trim().ifBlank { "attachment.jpg" }.take(80)
      val fileTypeExt = safeName.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..10 }
        ?: when {
          mimeType.contains("png", ignoreCase = true) -> "png"
          mimeType.contains("pdf", ignoreCase = true) -> "pdf"
          mimeType.contains("webp", ignoreCase = true) -> "webp"
          else -> "jpg"
        }
      val mediaType = mimeType.trim().ifBlank { "application/octet-stream" }.toMediaTypeOrNull()
      val referer = detail.detailUrl.ifBlank { "$moocApiBase/mooc-ans/work/stu-work" }
      val origin = referer.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}" } ?: moocApiBase

      suspend fun executeUpload(targetRawUrl: String, useFilePart: Boolean): Pair<Int, String> {
        val finalUrl = if (useFilePart) {
          targetRawUrl
        } else {
          targetRawUrl.toHttpUrlOrNull()?.let { parsed ->
            val b = parsed.newBuilder()
            if (uploadToken.isNotBlank() && parsed.queryParameter("_token").isNullOrBlank()) {
              b.addQueryParameter("_token", uploadToken)
            }
            b.build().toString()
          } ?: targetRawUrl
        }

        val multipart = MultipartBody.Builder()
          .setType(MultipartBody.FORM)
          .addFormDataPart("fileType", fileTypeExt)
        if (useFilePart) {
          // Verified live Chaoxing mobile doHomeWork uploadFile() protocol: fileType + filePart
          multipart.addFormDataPart("filePart", safeName, bytes.toRequestBody(mediaType))
        } else {
          if (puid.isNotBlank()) {
            multipart.addFormDataPart("puid", puid)
          }
          if (uploadToken.isNotBlank()) {
            multipart.addFormDataPart("_token", uploadToken)
            multipart.addFormDataPart("enc", uploadToken)
          }
          multipart.addFormDataPart("file", safeName, bytes.toRequestBody(mediaType))
        }

        val req = Request.Builder()
          .url(finalUrl)
          .header("User-Agent", WORK_MOBILE_UA)
          .header("Accept", "application/json, text/plain, */*")
          .header("Origin", origin)
          .header("Referer", referer)
          .post(multipart.build())
          .build()

        return httpClient.newCall(req).awaitResponse().use { resp ->
          resp.code to resp.body?.string().orEmpty()
        }
      }

      var (httpCode, body) = executeUpload(resolvedUploadUrl, useFilePart = isUploadBase64)
      val usedPath = resolvedUploadUrl.toHttpUrlOrNull()?.encodedPath.orEmpty()
      if (body.contains("get parameter error", ignoreCase = true) && !isUploadBase64) {
        val retry = executeUpload(resolvedUploadUrl, useFilePart = true)
        if (retry.first in 200..299 && !retry.second.contains("get parameter error", ignoreCase = true)) {
          httpCode = retry.first
          body = retry.second
        }
      }

      if (body.contains("get parameter error", ignoreCase = true)) {
        error("get parameter error [ep=$usedPath, ft=$fileTypeExt, part=${if (isUploadBase64) "filePart" else "file"}]")
      }

      parseUploadAttachmentResponse(
        httpCode = httpCode,
        body = body,
        fileName = safeName,
        baseUrl = baseUrl,
      )
    }
  }

  private suspend fun fetchPanUploadToken(uploadOrigin: String, referer: String): String {
    val tokenUrl = "${uploadOrigin.trimEnd('/')}/api/token/uservalid"
    return runSuspendCatching {
      val req = Request.Builder()
        .url(tokenUrl)
        .header("User-Agent", WORK_MOBILE_UA)
        .header("Accept", "application/json, text/plain, */*")
        .header("Referer", referer.ifBlank { "$moocApiBase/mooc-ans/work/stu-work" })
        .get()
        .build()
      httpClient.newCall(req).awaitResponse().use { resp ->
        if (!resp.isSuccessful) return@use ""
        val body = resp.body?.string().orEmpty().trim()
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return@use ""
        (root["_token"] as? JsonPrimitive)?.content?.trim().orEmpty()
          .ifBlank { (root["token"] as? JsonPrimitive)?.content?.trim().orEmpty() }
      }
    }.getOrDefault("")
  }

  private fun resolveUidFromCookies(baseUrl: HttpUrl?): String {
    val url = baseUrl ?: moocApiBase.toHttpUrlOrNull()
    val scoped = if (url != null) {
      runCatching { cookieStore?.loadForRequest(url) }.getOrNull().orEmpty()
    } else {
      emptyList()
    }
    scoped.firstOrNull { it.name.equals("_uid", ignoreCase = true) || it.name.equals("UID", ignoreCase = true) }
      ?.value
      ?.trim()
      ?.takeIf(String::isNotBlank)
      ?.let { return it }
    // Fallback across all active Chaoxing cookies (handles hostOnly WebView-imported UID cookies)
    return runCatching { cookieStore?.snapshot().orEmpty() }.getOrDefault(emptyList())
      .firstOrNull { c ->
        (c.name.equals("_uid", ignoreCase = true) || c.name.equals("UID", ignoreCase = true)) &&
          c.domain.endsWith("chaoxing.com", ignoreCase = true)
      }
      ?.value
      ?.trim()
      .orEmpty()
  }

  internal fun parseUploadAttachmentResponse(
    httpCode: Int,
    body: String,
    fileName: String,
    baseUrl: HttpUrl? = moocApiBase.toHttpUrlOrNull(),
  ): ChaoxingWorkAttachment = parser.parseUploadAttachmentResponse(
    httpCode = httpCode,
    body = body,
    fileName = fileName,
    baseUrl = baseUrl,
  )

  internal fun parseWorkDetailHtml(
    html: String,
    finalUrl: String,
    todo: ChaoxingTodoItem,
    fallbackScore: String = "",
    fallbackComment: String = "",
    canRedoFromHops: Boolean = false,
    redoUrlFromHops: String = "",
    liveDeadlineFromHops: String = "",
    isRedoMode: Boolean = false,
  ): ChaoxingWorkDetail = parser.parseWorkDetailHtml(
    html = html,
    finalUrl = finalUrl,
    todo = todo,
    fallbackScore = fallbackScore,
    fallbackComment = fallbackComment,
    canRedoFromHops = canRedoFromHops,
    redoUrlFromHops = redoUrlFromHops,
    liveDeadlineFromHops = liveDeadlineFromHops,
    isRedoMode = isRedoMode,
  )

  internal fun parseSubmitResponse(
    httpCode: Int,
    body: String,
    tempSave: Boolean,
  ): ChaoxingWorkSubmitOutcome = parser.parseSubmitResponse(
    httpCode = httpCode,
    body = body,
    tempSave = tempSave,
  )

  internal fun extractSubWorkUrl(html: String, baseUrl: String, preferView: Boolean = false): String =
    parser.extractSubWorkUrl(html = html, baseUrl = baseUrl, preferView = preferView)

  private suspend fun resolveUploadUrlFromPageScripts(html: String, pageUrl: String): String {
    val baseUrl = pageUrl.toHttpUrlOrNull() ?: return ""
    val uploadPath = ChaoxingWorkHtmlParser.UPLOAD_PATH_AFTER_DOMAIN_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      .ifBlank { "/upload/uploadfile" }
    val doc = Jsoup.parse(html, pageUrl)
    val candidates = doc.select("script[src]")
      .mapNotNull { el ->
        val raw = el.attr("src").trim()
        if (raw.isBlank()) return@mapNotNull null
        parser.resolveSafeUrl(raw, baseUrl)
      }
      .filter { url ->
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        host.endsWith(".chaoxing.com", ignoreCase = true) || host.equals(baseUrl.host, ignoreCase = true)
      }
      .filter { url ->
        val lower = url.lowercase()
        lower.contains("serverhost") || lower.contains("domain") || lower.contains("host") ||
          lower.contains("upload") || lower.contains("work-do")
      }
      .distinct()
      .sortedByDescending { url ->
        val lower = url.lowercase()
        when {
          lower.contains("serverhost") -> 3
          lower.contains("domain") || lower.contains("host") -> 2
          else -> 1
        }
      }
      .take(4)

    for (scriptUrl in candidates) {
      val scriptBody = runSuspendCatching { fetchHtml(scriptUrl, referer = pageUrl).body }.getOrNull().orEmpty()
      if (scriptBody.isBlank()) continue
      val domain = ChaoxingWorkHtmlParser.UPLOAD_DOMAIN_REGEX.find(scriptBody)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      if (domain.isNotBlank()) {
        val resolvedDomain = parser.resolveSafeUrl(domain, baseUrl) ?: continue
        return "${resolvedDomain.trimEnd('/')}$uploadPath"
      }
    }
    return ""
  }

  private suspend fun resolveAnanasAttachmentsInDetail(detail: ChaoxingWorkDetail, referer: String): ChaoxingWorkDetail {
    val hasPending = detail.attachments.any { it.url.contains("/ananas/status/") } ||
      detail.questions.any { q -> q.attachments.any { it.url.contains("/ananas/status/") } }
    if (!hasPending) return detail
    val cache = HashMap<String, ChaoxingWorkAttachment>()
    suspend fun resolveOne(att: ChaoxingWorkAttachment): ChaoxingWorkAttachment {
      if (!att.url.contains("/ananas/status/")) return att
      cache[att.url]?.let { return it }
      val resolved = runSuspendCatching {
        val req = Request.Builder()
          .url(att.url)
          .header("User-Agent", WORK_MOBILE_UA)
          .header("Referer", referer.ifBlank { "$moocApiBase/ananas/modules/video/index.html" })
          .get()
          .build()
        httpClient.newCall(req).awaitResponse().use { resp ->
          val body = resp.body?.string().orEmpty().trim()
          if (!resp.isSuccessful || !body.startsWith("{")) return@use null
          val obj = json.parseToJsonElement(body) as? JsonObject ?: return@use null
          val httpUrl = (obj["http"] as? JsonPrimitive)?.content?.trim().orEmpty()
          val pdfUrl = (obj["pdf"] as? JsonPrimitive)?.content?.trim().orEmpty()
          val downloadUrl = (obj["download"] as? JsonPrimitive)?.content?.trim().orEmpty()
          val filename = (obj["filename"] as? JsonPrimitive)?.content?.trim().orEmpty()
          val ext = att.fileType.ifBlank {
            ChaoxingWorkHtmlParser.ATTACHMENT_EXT_REGEX.find(filename.lowercase())?.groupValues?.getOrNull(1)?.uppercase().orEmpty()
          }
          val isVideoOrAudio = ext in setOf("MP4", "MOV", "AVI", "MKV", "FLV", "WEBM", "M4V", "MP3", "WAV", "M4A")
          val bestUrl = when {
            isVideoOrAudio && httpUrl.isNotBlank() -> parser.upgradeChaoxingHttps(httpUrl)
            pdfUrl.isNotBlank() -> parser.upgradeChaoxingHttps(pdfUrl)
            httpUrl.isNotBlank() -> parser.upgradeChaoxingHttps(httpUrl)
            downloadUrl.isNotBlank() -> parser.upgradeChaoxingHttps(downloadUrl)
            else -> att.url
          }
          att.copy(
            name = filename.ifBlank { att.name }.take(80),
            url = bestUrl,
            fileType = ext.take(8),
          )
        }
      }.getOrNull() ?: att
      cache[att.url] = resolved
      return resolved
    }
    return detail.copy(
      attachments = detail.attachments.map { resolveOne(it) },
      questions = detail.questions.map { q -> q.copy(attachments = q.attachments.map { resolveOne(it) }) },
    )
  }

  private data class HtmlFetchResult(val finalUrl: String, val body: String)

  private suspend fun fetchHtml(url: String, referer: String): HtmlFetchResult {
    var currentUrl = parser.upgradeChaoxingHttps(url)
    repeat(6) {
      val req = Request.Builder()
        .url(currentUrl)
        .header("User-Agent", WORK_MOBILE_UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .header("Referer", referer)
        .get()
        .build()

      httpClient.newCall(req).awaitResponse().use { resp ->
        if (resp.code in 300..399) {
          val loc = resp.header("Location")?.trim().orEmpty()
          if (loc.isBlank()) error("作业页面重定向缺少 Location")
          val next = resp.request.url.resolve(loc)?.toString() ?: loc
          currentUrl = parser.upgradeChaoxingHttps(next)
          return@repeat
        }
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          error("获取作业详情失败（HTTP ${resp.code}）")
        }
        return HtmlFetchResult(finalUrl = resp.request.url.toString(), body = body)
      }
    }
    error("作业页面重定向次数过多")
  }

  private companion object {
    const val WORK_MOBILE_UA =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    const val MAX_UPLOAD_BYTES = 25 * 1024 * 1024
    const val MAX_PAGINATED_QUESTIONS = 25
  }
}
