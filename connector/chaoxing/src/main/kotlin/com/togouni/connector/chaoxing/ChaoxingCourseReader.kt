package com.togouni.connector.chaoxing

import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.awaitResponse
import com.togouni.core.data.network.runSuspendCatching
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.VaultKeys
import com.togouni.core.model.ChaoxingChapterNode
import com.togouni.core.model.ChaoxingCourse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Compliant read-only Chaoxing course chapter tree reader grounded in R3 verified
 * `/gas/clazz` JSON response (App UA -> HTTP 200 with keys `[indexorder,name,id,label,layer,parentnodeid]`).
 * Strictly read-only: never automates video playback, speed hacks, or chapter completion.
 */
class ChaoxingCourseReader(
  private val httpClient: OkHttpClient,
  private val cookieStore: PersistentCookieStore,
  private val vault: SecureVault,
  moocApiBase: String = ChaoxingClient.DEFAULT_MOOC_API_BASE,
  mooc2Base: String = ChaoxingClient.DEFAULT_MOOC2_BASE,
) {
  private val moocApiRoot = moocApiBase.trimEnd('/')
  private val mooc2Root = mooc2Base.trimEnd('/')
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  suspend fun fetchChapterTree(course: ChaoxingCourse): Result<List<ChaoxingChapterNode>> =
    withContext(Dispatchers.IO) {
      runSuspendCatching {
        ensureSessionLoaded()
        require(course.clazzId.isNotBlank()) { "当前课程缺少班级编号（clazzId），请先下拉同步学习通数据" }
        val url = "$moocApiRoot/gas/clazz?id=${course.clazzId}" +
          "&fields=id,name,state,course.fields(id,name,knowledge.fields(id,name,indexOrder,parentnodeid,layer,label))&view=json"
        val req = Request.Builder()
          .url(url)
          .header("User-Agent", MOBILE_APP_USER_AGENT)
          .header("Referer", "$moocApiRoot/")
          .header("Accept", "application/json, text/plain, */*")
          .get()
          .build()
        httpClient.newCall(req).awaitResponse().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (resp.code == 401 || resp.code == 403 || body.contains("fanyalogin", ignoreCase = true)) {
            throw ChaoxingSessionExpiredException()
          }
          if (!resp.isSuccessful) {
            throw IllegalStateException("课程章节获取失败 (HTTP ${resp.code})")
          }
          parseChapterTreeJson(raw = body, course = course)
        }
      }
    }

  fun buildStudentCourseUrl(course: ChaoxingCourse): String = buildString {
    append("$mooc2Root/mooc2-ans/mycourse/studentcourse?courseid=${course.courseId}&clazzid=${course.clazzId}&ut=s")
    if (course.cpi.isNotBlank()) append("&cpi=${course.cpi}")
  }

  fun buildChapterWebUrl(course: ChaoxingCourse, chapterId: String): String = buildString {
    append("$mooc2Root/mooc2-ans/mycourse/studentstudy?courseId=${course.courseId}&clazzid=${course.clazzId}&chapterId=$chapterId&ut=s")
    if (course.cpi.isNotBlank()) append("&cpi=${course.cpi}")
  }

  internal fun parseChapterTreeJson(raw: String, course: ChaoxingCourse): List<ChaoxingChapterNode> {
    val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    val dataArr = root["data"] as? JsonArray ?: return emptyList()
    val firstClazz = dataArr.firstOrNull() as? JsonObject ?: return emptyList()
    val courseObj = (firstClazz["course"] as? JsonObject)
      ?.get("data")?.let { (it as? JsonArray)?.firstOrNull() as? JsonObject }
      ?: return emptyList()
    val knowledgeArr = (courseObj["knowledge"] as? JsonObject)?.get("data") as? JsonArray ?: return emptyList()

    val nodes = knowledgeArr.mapNotNull { el ->
      val obj = el as? JsonObject ?: return@mapNotNull null
      val id = obj.str("id")
      val name = obj.str("name")
      if (id.isBlank() || name.isBlank()) return@mapNotNull null
      ChaoxingChapterNode(
        id = id,
        courseId = course.courseId,
        clazzId = course.clazzId,
        parentNodeId = obj.str("parentnodeid", "parentNodeId"),
        label = obj.str("label"),
        name = name,
        layer = obj.int("layer") ?: 1,
        indexOrder = obj.int("indexorder", "indexOrder") ?: 0,
      )
    }

    // Build natural depth-first outline order respecting parentnodeid and indexorder
    val byParent = nodes.groupBy { it.parentNodeId.ifBlank { "0" } }
    val ordered = ArrayList<ChaoxingChapterNode>(nodes.size)
    val visited = HashSet<String>(nodes.size)
    fun visit(parentId: String) {
      val children = byParent[parentId].orEmpty().sortedBy { it.indexOrder }
      for (child in children) {
        if (visited.add(child.id)) {
          ordered += child
          visit(child.id)
        }
      }
    }
    visit("0")
    // Append any orphan nodes whose parent wasn't "0"
    nodes.filter { visited.add(it.id) }.sortedWith(compareBy({ it.layer }, { it.indexOrder })).forEach { ordered += it }
    return ordered
  }

  private suspend fun ensureSessionLoaded() {
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      cookieStore.loadFromVault(vault, VaultKeys.CHAOXING_COOKIE_STORE)
    }
    if (!cookieStore.hasCookie("UID") && !cookieStore.hasCookie("_uid") && !cookieStore.hasCookie("vc3")) {
      throw ChaoxingSessionExpiredException()
    }
  }

  private fun JsonObject.str(vararg keys: String): String {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
      if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
    }
    return ""
  }

  private fun JsonObject.int(vararg keys: String): Int? {
    for (k in keys) {
      val v = (this[k] as? JsonPrimitive)?.intOrNull
      if (v != null) return v
    }
    return null
  }

  companion object {
    private const val MOBILE_APP_USER_AGENT =
      "Dalvik/2.1.0 (Linux; U; Android 14; Pixel Build/UP1A.231005.007) com.chaoxing.mobile/ChaoXingStudy_3_6.1.4_android_phone_10817_249"
  }
}
