package com.togouni.core.data.network

import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JwxsRedirectAndCookieTest {

  @Test
  fun resolveRedirectUrl_upgradesProtectedHttpToHttps() {
    val origin = "https://jwxs.tiangong.edu.cn/j_spring_security_check".toHttpUrl()
    val upgraded = JwxsHttpsRedirectInterceptor.resolveRedirectUrl(
      currentUrl = origin,
      locationHeader = "http://jwxs.tiangong.edu.cn/index",
    )
    assertNotNull(upgraded)
    assertEquals("https", upgraded!!.scheme)
    assertEquals("jwxs.tiangong.edu.cn", upgraded.host)
    assertEquals(443, upgraded.port)
    assertEquals("/index", upgraded.encodedPath)
  }

  @Test
  fun resolveRedirectUrl_leavesUnprotectedHttpUntouched() {
    val origin = "http://wxykt.tiangong.edu.cn/plat/login".toHttpUrl()
    val resolved = JwxsHttpsRedirectInterceptor.resolveRedirectUrl(
      currentUrl = origin,
      locationHeader = "http://wxykt.tiangong.edu.cn/plat/shouyeUser?index=1",
    )
    assertNotNull(resolved)
    assertEquals("http", resolved!!.scheme)
    assertEquals("wxykt.tiangong.edu.cn", resolved.host)
  }

  @Test
  fun persistentCookieStore_respectsSecureFlag() {
    val store = PersistentCookieStore()
    val httpsUrl = "https://jwxs.tiangong.edu.cn/j_spring_security_check".toHttpUrl()
    val httpUrl = "http://jwxs.tiangong.edu.cn/index".toHttpUrl()
    val secureCookie = Cookie.parse(
      httpsUrl,
      "student.urpSoft.cn=mock_session; Path=/; Secure; HttpOnly",
    )!!

    store.saveFromResponse(httpsUrl, listOf(secureCookie))
    assertEquals(1, store.loadForRequest("https://jwxs.tiangong.edu.cn/index".toHttpUrl()).size)
    assertTrue(store.loadForRequest(httpUrl).isEmpty())
  }

  @Test
  fun redirectInterceptor_convertsPost302ToGetAndPreservesCookies() {
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(302)
        .addHeader("Set-Cookie", "student.urpSoft.cn=session_abc; Path=/; HttpOnly")
        .addHeader("Location", "/index"),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("URP_INDEX_OK"),
    )
    server.start()
    try {
      val cookieStore = PersistentCookieStore()
      val client = OkHttpClient.Builder()
        .cookieJar(cookieStore)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(JwxsHttpsRedirectInterceptor(upgradeToHttps = false))
        .build()

      val postReq = Request.Builder()
        .url(server.url("/j_spring_security_check"))
        .post(FormBody.Builder().add("j_username", "test").build())
        .build()

      client.newCall(postReq).execute().use { resp ->
        assertEquals(200, resp.code)
        assertEquals("URP_INDEX_OK", resp.body?.string())
      }

      val first = server.takeRequest()
      val second = server.takeRequest()
      assertEquals("POST", first.method)
      assertEquals("GET", second.method)
      assertEquals("/index", second.path)
      assertTrue(second.getHeader("Cookie").orEmpty().contains("student.urpSoft.cn=session_abc"))
    } finally {
      server.shutdown()
    }
  }
}
