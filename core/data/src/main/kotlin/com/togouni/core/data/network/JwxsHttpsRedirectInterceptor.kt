package com.togouni.core.data.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Handles URP's login redirect quirk: POST https://jwxs.tiangong.edu.cn/j_spring_security_check
 * replies with `302 Location: http://jwxs.tiangong.edu.cn/index`. Upgrading the redirect scheme
 * back to HTTPS before following prevents OkHttp from dropping the `Secure` session cookie.
 */
class JwxsHttpsRedirectInterceptor(
  private val protectedHosts: Set<String> = DEFAULT_PROTECTED_HOSTS,
  private val upgradeToHttps: Boolean = true,
  private val maxRedirects: Int = 10,
) : Interceptor {

  override fun intercept(chain: Interceptor.Chain): Response {
    var request = chain.request()
    var response = chain.proceed(request)
    var redirectCount = 0

    while (response.code in REDIRECT_CODES && redirectCount < maxRedirects) {
      val location = response.header("Location") ?: break
      val targetUrl = resolveRedirectUrl(
        currentUrl = request.url,
        locationHeader = location,
        protectedHosts = protectedHosts,
        upgradeToHttps = upgradeToHttps,
      ) ?: break

      response.close()
      val nextBuilder = request.newBuilder().url(targetUrl)
      if (response.code == 303 || ((response.code == 301 || response.code == 302) && request.method == "POST")) {
        nextBuilder.method("GET", null)
        nextBuilder.removeHeader("Transfer-Encoding")
        nextBuilder.removeHeader("Content-Length")
        nextBuilder.removeHeader("Content-Type")
      }
      request = nextBuilder.build()
      response = chain.proceed(request)
      redirectCount++
    }

    return response
  }

  companion object {
    val DEFAULT_PROTECTED_HOSTS: Set<String> = setOf("jwxs.tiangong.edu.cn")
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    fun resolveRedirectUrl(
      currentUrl: HttpUrl,
      locationHeader: String,
      protectedHosts: Set<String> = DEFAULT_PROTECTED_HOSTS,
      upgradeToHttps: Boolean = true,
    ): HttpUrl? {
      val resolved = currentUrl.resolve(locationHeader) ?: return null
      val shouldUpgrade = upgradeToHttps &&
        resolved.scheme == "http" &&
        protectedHosts.any { it.equals(resolved.host, ignoreCase = true) }

      return if (shouldUpgrade) {
        resolved.newBuilder()
          .scheme("https")
          .port(if (resolved.port == 80) 443 else resolved.port)
          .build()
      } else {
        resolved
      }
    }
  }
}
