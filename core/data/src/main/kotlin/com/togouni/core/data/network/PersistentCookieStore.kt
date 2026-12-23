package com.togouni.core.data.network

import android.webkit.CookieManager
import com.togouni.core.data.security.SecureVault
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe CookieJar backed by optional encrypted vault persistence and WebView synchronization.
 * Strictly respects `secure` cookies (never sent over plain HTTP) and cookie expiration.
 */
class PersistentCookieStore(
  private val clockMs: () -> Long = System::currentTimeMillis,
) : CookieJar {
  private val cookiesByKey = ConcurrentHashMap<String, Cookie>()
  private val json = Json { ignoreUnknownKeys = true }

  override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    val now = clockMs()
    for (cookie in cookies) {
      val key = cookieKey(cookie)
      if (cookie.expiresAt <= now) {
        cookiesByKey.remove(key)
      } else {
        cookiesByKey[key] = cookie
      }
    }
  }

  override fun loadForRequest(url: HttpUrl): List<Cookie> {
    val now = clockMs()
    val expiredKeys = mutableListOf<String>()
    val matching = mutableListOf<Cookie>()

    for ((key, cookie) in cookiesByKey) {
      if (cookie.expiresAt <= now) {
        expiredKeys += key
      } else if (cookie.matches(url)) {
        matching += cookie
      }
    }
    expiredKeys.forEach { cookiesByKey.remove(it) }
    return matching
  }

  fun clear() {
    cookiesByKey.clear()
  }

  /** Captures non-expired in-memory cookies so aborted login attempts never destroy active sessions. */
  fun snapshot(): List<Cookie> {
    val now = clockMs()
    return cookiesByKey.values.filter { it.expiresAt > now }
  }

  /** Restores previously captured cookies back into the jar. */
  fun restore(cookies: List<Cookie>) {
    cookiesByKey.clear()
    val now = clockMs()
    for (cookie in cookies) {
      if (cookie.expiresAt > now) {
        cookiesByKey[cookieKey(cookie)] = cookie
      }
    }
  }

  /** Formats all active cookies matching [url] as a standard `name=value; ...` Cookie header. */
  fun exportCookieHeader(url: HttpUrl): String =
    loadForRequest(url)
      .sortedBy { it.name.lowercase() }
      .joinToString("; ") { "${it.name}=${it.value}" }

  suspend fun saveToVault(vault: SecureVault, vaultKey: String) {
    val now = clockMs()
    val records = cookiesByKey.values
      .filter { it.expiresAt > now }
      .map { c ->
        SerializedCookie(
          name = c.name,
          value = c.value,
          expiresAt = c.expiresAt,
          domain = c.domain,
          path = c.path,
          secure = c.secure,
          httpOnly = c.httpOnly,
          hostOnly = c.hostOnly,
        )
      }
    vault.putString(vaultKey, json.encodeToString(records))
  }

  suspend fun loadFromVault(vault: SecureVault, vaultKey: String) {
    val raw = vault.getString(vaultKey) ?: return
    val records = runCatching { json.decodeFromString<List<SerializedCookie>>(raw) }.getOrNull() ?: return
    val now = clockMs()
    for (rec in records) {
      if (rec.expiresAt <= now) continue
      val cookie = runCatching {
        val builder = Cookie.Builder()
          .name(rec.name)
          .value(rec.value)
          .expiresAt(rec.expiresAt)
          .path(rec.path)
        if (rec.hostOnly) builder.hostOnlyDomain(rec.domain) else builder.domain(rec.domain)
        if (rec.secure) builder.secure()
        if (rec.httpOnly) builder.httpOnly()
        builder.build()
      }.getOrNull() ?: continue
      cookiesByKey[cookieKey(cookie)] = cookie
    }
  }

  /** Pushes matching cookies into Android WebView CookieManager for seamless hybrid fallback. */
  fun syncToWebView(url: HttpUrl) {
    val webViewCookies = CookieManager.getInstance()
    val urlStr = url.toString()
    for (cookie in loadForRequest(url)) {
      webViewCookies.setCookie(urlStr, cookie.toString())
    }
    webViewCookies.flush()
  }

  /** Imports updated session cookies from WebView back into OkHttp after fallback web login. */
  fun importFromWebView(url: HttpUrl) {
    val header = CookieManager.getInstance().getCookie(url.toString()) ?: return
    importWebViewCookieHeader(url, header)
  }

  /**
   * Pure-Kotlin helper parsing WebView's stripped `name=value; ...` header while preserving
   * `Secure` for HTTPS origins (since Android `CookieManager.getCookie()` omits cookie attributes).
   */
  internal fun importWebViewCookieHeader(url: HttpUrl, rawHeader: String) {
    if (rawHeader.isBlank()) return
    val parsed = rawHeader.split(';')
      .map { it.trim() }
      .filter { it.contains('=') }
      .mapNotNull { segment ->
        val raw = runCatching { Cookie.parse(url, segment) }.getOrNull() ?: return@mapNotNull null
        if (!url.isHttps || raw.secure) {
          raw
        } else {
          runCatching {
            val builder = Cookie.Builder()
              .name(raw.name)
              .value(raw.value)
              .expiresAt(raw.expiresAt)
              .path(raw.path)
            if (raw.hostOnly) builder.hostOnlyDomain(raw.domain) else builder.domain(raw.domain)
            builder.secure()
            if (raw.httpOnly) builder.httpOnly()
            builder.build()
          }.getOrNull()
        }
      }
    saveFromResponse(url, parsed)
  }

  /**
   * Imports a raw `name=value; ...` Cookie header scoped to a parent [domain] (e.g. "chaoxing.com")
   * so cookies captured from WebView apply across sibling HTTPS subdomains.
   */
  fun importRawCookieHeader(
    domain: String,
    rawCookieHeader: String,
    secure: Boolean = true,
    ttlMs: Long = 30L * 24 * 3600_000L,
  ): Int {
    val cleanDomain = domain.trim().trimStart('.')
    if (cleanDomain.isBlank() || rawCookieHeader.isBlank()) return 0
    val expiresAt = clockMs() + ttlMs
    var imported = 0
    rawCookieHeader.split(';').forEach { part ->
      val idx = part.indexOf('=')
      if (idx <= 0) return@forEach
      val name = part.substring(0, idx).trim()
      val value = part.substring(idx + 1).trim()
      if (name.isBlank() || value.isBlank()) return@forEach
      val cookie = runCatching {
        val builder = Cookie.Builder()
          .name(name)
          .value(value)
          .domain(cleanDomain)
          .path("/")
          .expiresAt(expiresAt)
        if (secure) builder.secure()
        builder.build()
      }.getOrNull() ?: return@forEach
      cookiesByKey[cookieKey(cookie)] = cookie
      imported++
    }
    return imported
  }

  fun hasCookie(name: String): Boolean {
    val now = clockMs()
    return cookiesByKey.values.any { it.name.equals(name, ignoreCase = true) && it.expiresAt > now }
  }

  fun hasCookiesFor(url: HttpUrl): Boolean = loadForRequest(url).isNotEmpty()

  fun isEmpty(): Boolean {
    val now = clockMs()
    return cookiesByKey.values.none { it.expiresAt > now }
  }

  private fun cookieKey(cookie: Cookie): String = "${cookie.domain}|${cookie.path}|${cookie.name}"

  @Serializable
  private data class SerializedCookie(
    val name: String,
    val value: String,
    val expiresAt: Long,
    val domain: String,
    val path: String,
    val secure: Boolean,
    val httpOnly: Boolean,
    val hostOnly: Boolean,
  )
}
