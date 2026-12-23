package com.togouni.app

import android.app.Application
import android.content.Context
import com.togouni.connector.chaoxing.ChaoxingClient
import com.togouni.connector.chaoxing.ChaoxingSyncCoordinator
import com.togouni.connector.jwxs.JwxsClient
import com.togouni.connector.jwxs.JwxsSyncCoordinator
import com.togouni.connector.parcel.ParcelCoordinator
import com.togouni.connector.parcel.ParcelTrackingClient
import com.togouni.connector.ujing.UjingBleController
import com.togouni.connector.ujing.UjingClient
import com.togouni.connector.ujing.UjingSyncCoordinator
import com.togouni.connector.wxykt.PayCodeSocketClient
import com.togouni.connector.wxykt.WxyktClient
import com.togouni.connector.wxykt.WxyktSyncCoordinator
import com.togouni.core.data.CampusHubRepository
import com.togouni.core.data.TguPreferencesStore
import com.togouni.core.data.local.TguDatabase
import com.togouni.core.data.network.PersistentCookieStore
import com.togouni.core.data.network.TguNetworkFactory
import com.togouni.core.data.security.SecureVault
import com.togouni.core.data.security.TinkDataStoreVault
import okhttp3.OkHttpClient

/**
 * Lean manual DI container wiring core SSOT, Tink vault, and V1.0 real-network connectors.
 * All subsystems initialize lazily on first touch so lightweight background receivers, widgets,
 * and Quick Settings tile cold starts never pay for Tink/OkHttp/Room setup on Application.onCreate().
 */
class AppContainer(context: Context) {
  private val appContext: Context = context.applicationContext

  val database: TguDatabase by lazy { TguDatabase.build(appContext) }
  val secureVault: SecureVault by lazy { TinkDataStoreVault(appContext) }
  val preferencesStore: TguPreferencesStore by lazy { TguPreferencesStore(appContext) }
  val repository: CampusHubRepository by lazy { CampusHubRepository(database) }

  val jwxsCookieStore: PersistentCookieStore by lazy { PersistentCookieStore() }
  val wxyktCookieStore: PersistentCookieStore by lazy { PersistentCookieStore() }
  val chaoxingCookieStore: PersistentCookieStore by lazy { PersistentCookieStore() }
  val jwxsHttpClient: OkHttpClient by lazy { TguNetworkFactory.createJwxsClient(jwxsCookieStore) }
  val wxyktHttpClient: OkHttpClient by lazy { TguNetworkFactory.createWxyktClient(wxyktCookieStore) }
  val ujingHttpClient: OkHttpClient by lazy { TguNetworkFactory.createUjingClient() }
  val chaoxingHttpClient: OkHttpClient by lazy { TguNetworkFactory.createChaoxingClient(chaoxingCookieStore) }

  val jwxsClient: JwxsClient by lazy {
    JwxsClient(
      httpClient = jwxsHttpClient,
      cookieStore = jwxsCookieStore,
      vault = secureVault,
    )
  }
  val jwxsCoordinator: JwxsSyncCoordinator by lazy {
    JwxsSyncCoordinator(
      client = jwxsClient,
      repository = repository,
      preferencesStore = preferencesStore,
    )
  }

  val wxyktClient: WxyktClient by lazy {
    WxyktClient(
      httpClient = wxyktHttpClient,
      vault = secureVault,
    )
  }
  val wxyktCoordinator: WxyktSyncCoordinator by lazy {
    WxyktSyncCoordinator(
      client = wxyktClient,
      repository = repository,
      preferencesStore = preferencesStore,
    )
  }
  val payCodeSocketClient: PayCodeSocketClient by lazy { PayCodeSocketClient(wxyktHttpClient) }

  val ujingClient: UjingClient by lazy {
    UjingClient(
      httpClient = ujingHttpClient,
      vault = secureVault,
    )
  }
  val ujingBleController: UjingBleController by lazy { UjingBleController(ujingClient) }
  val ujingCoordinator: UjingSyncCoordinator by lazy {
    UjingSyncCoordinator(
      client = ujingClient,
      repository = repository,
      preferencesStore = preferencesStore,
      vault = secureVault,
    )
  }

  val chaoxingClient: ChaoxingClient by lazy {
    ChaoxingClient(
      httpClient = chaoxingHttpClient,
      cookieStore = chaoxingCookieStore,
      vault = secureVault,
    )
  }
  val chaoxingCoordinator: ChaoxingSyncCoordinator by lazy {
    ChaoxingSyncCoordinator(
      client = chaoxingClient,
      repository = repository,
      preferencesStore = preferencesStore,
    )
  }

  val parcelTrackingClient: ParcelTrackingClient by lazy {
    ParcelTrackingClient(
      okHttpClient = TguNetworkFactory.createGenericClient(),
    )
  }

  val parcelCoordinator: ParcelCoordinator by lazy {
    ParcelCoordinator(
      store = repository,
      trackingClient = parcelTrackingClient,
    )
  }
}

class ToGoUniApplication : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
  }
}
