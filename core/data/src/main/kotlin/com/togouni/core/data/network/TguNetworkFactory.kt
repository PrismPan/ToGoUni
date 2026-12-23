package com.togouni.core.data.network

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Centralized OkHttp factory ensuring strict protocol policies per upstream portal:
 * - jwxs: manual redirect handling with HTTP -> HTTPS upgrade to protect Secure cookies.
 * - wxykt: 25s WebSocket ping interval (fixes official H5 dead heartbeat code).
 */
object TguNetworkFactory {
  /** Shared base client so all connector clients reuse one ConnectionPool and Dispatcher. */
  private val baseClient: OkHttpClient by lazy {
    OkHttpClient.Builder().build()
  }

  fun createJwxsClient(cookieStore: PersistentCookieStore): OkHttpClient =
    baseClient.newBuilder()
      .cookieJar(cookieStore)
      .followRedirects(false)
      .followSslRedirects(false)
      .addInterceptor(JwxsHttpsRedirectInterceptor())
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .build()

  fun createWxyktClient(cookieStore: PersistentCookieStore): OkHttpClient =
    baseClient.newBuilder()
      .cookieJar(cookieStore)
      .pingInterval(25, TimeUnit.SECONDS)
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .build()

  fun createUjingClient(): OkHttpClient =
    baseClient.newBuilder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()

  fun createChaoxingClient(cookieStore: PersistentCookieStore): OkHttpClient =
    baseClient.newBuilder()
      .cookieJar(cookieStore)
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .build()

  fun createGenericClient(): OkHttpClient =
    baseClient.newBuilder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()
}
