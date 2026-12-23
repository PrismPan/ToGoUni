package com.togouni.core.data.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore

interface SecureVault {
  suspend fun putString(key: String, value: String)
  suspend fun getString(key: String): String?
  suspend fun remove(key: String)
  suspend fun clearAll()
}

object VaultKeys {
  const val WXYKT_ACCESS_TOKEN = "wxykt_access_token"
  const val WXYKT_PAYCODE_BATCH = "wxykt_paycode_batch"
  const val WXYKT_AUTHCODE_BATCH = "wxykt_authcode_batch"
  const val WXYKT_BIOMETRIC_CARD_PIN = "wxykt_biometric_card_pin"
  const val JWXS_COOKIE_STORE = "jwxs_cookie_store"
  const val JWXS_SAVED_CREDENTIALS = "jwxs_saved_credentials"
  const val UJING_ACCESS_TOKEN = "ujing_access_token"
  const val UJING_SUBJECT_ID = "ujing_subject_id"
  const val UJING_PHONE_MASKED = "ujing_phone_masked"
  const val CHAOXING_COOKIE_STORE = "chaoxing_cookie_store"
  const val CHAOXING_LIBRARY_DEPT_ID_ENC = "chaoxing_library_dept_id_enc"
  const val REMOTE_RULES_CACHE = "remote_rules_cache"
}

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "togouni_secure_vault",
  corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Encrypted local key-value store backed by Google Tink AES256-GCM + Android Keystore.
 * Self-heals cleanly if hardware Keystore / Tink keyset or DataStore file is invalidated
 * (e.g. device-to-device transfer or TEE reset) instead of entering an unrecoverable crash loop.
 */
class TinkDataStoreVault(context: Context) : SecureVault {
  private val appContext = context.applicationContext
  private val aeadMutex = Mutex()
  @Volatile private var cachedAead: Aead? = null

  private fun buildAead(): Aead {
    AeadConfig.register()
    val keysetHandle = AndroidKeysetManager.Builder()
      .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREFS)
      .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
      .withMasterKeyUri(MASTER_KEY_URI)
      .build()
      .keysetHandle
    return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
  }

  private suspend fun resetCorruptedKeysetAndVault() {
    cachedAead = null
    runCatching {
      val deleted = appContext.deleteSharedPreferences(KEYSET_PREFS)
      if (!deleted) {
        appContext.getSharedPreferences(KEYSET_PREFS, Context.MODE_PRIVATE)
          .edit()
          .clear()
          .commit()
      }
    }
    runCatching {
      val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
      if (ks.containsAlias(MASTER_KEY_ALIAS)) {
        ks.deleteEntry(MASTER_KEY_ALIAS)
      }
    }
    runCatching {
      appContext.vaultDataStore.edit { it.clear() }
    }
  }

  private suspend fun getOrCreateAead(forceReset: Boolean = false): Aead {
    if (!forceReset) {
      cachedAead?.let { return it }
    }
    return aeadMutex.withLock {
      if (!forceReset) {
        cachedAead?.let { return@withLock it }
      }
      if (forceReset) {
        resetCorruptedKeysetAndVault()
      }
      val resolved = try {
        buildAead()
      } catch (e: Exception) {
        if (e is GeneralSecurityException || e is IOException || e is RuntimeException) {
          resetCorruptedKeysetAndVault()
          buildAead()
        } else {
          throw e
        }
      }
      cachedAead = resolved
      resolved
    }
  }

  override suspend fun putString(key: String, value: String) = withContext(Dispatchers.IO) {
    val plainBytes = value.toByteArray(StandardCharsets.UTF_8)
    val aadBytes = key.toByteArray(StandardCharsets.UTF_8)
    val ciphertext = try {
      getOrCreateAead().encrypt(plainBytes, aadBytes)
    } catch (_: GeneralSecurityException) {
      getOrCreateAead(forceReset = true).encrypt(plainBytes, aadBytes)
    }
    val encoded = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    val prefKey = stringPreferencesKey(key)
    appContext.vaultDataStore.edit { prefs ->
      prefs[prefKey] = encoded
    }
    Unit
  }

  override suspend fun getString(key: String): String? = withContext(Dispatchers.IO) {
    val prefKey = stringPreferencesKey(key)
    val encoded = appContext.vaultDataStore.data.first()[prefKey] ?: return@withContext null
    val aead = runCatching { getOrCreateAead() }.getOrNull() ?: return@withContext null
    runCatching {
      val ciphertext = Base64.decode(encoded, Base64.NO_WRAP)
      val plaintext = aead.decrypt(ciphertext, key.toByteArray(StandardCharsets.UTF_8))
      String(plaintext, StandardCharsets.UTF_8)
    }.onFailure {
      // Remove undecryptable stale ciphertext so subsequent reads short-circuit cleanly.
      runCatching { appContext.vaultDataStore.edit { prefs -> prefs.remove(prefKey) } }
    }.getOrNull()
  }

  override suspend fun remove(key: String) = withContext(Dispatchers.IO) {
    val prefKey = stringPreferencesKey(key)
    appContext.vaultDataStore.edit { prefs -> prefs.remove(prefKey) }
    Unit
  }

  override suspend fun clearAll() = withContext(Dispatchers.IO) {
    appContext.vaultDataStore.edit { prefs -> prefs.clear() }
    Unit
  }

  companion object {
    private const val KEYSET_NAME = "togouni_tink_keyset"
    private const val KEYSET_PREFS = "togouni_tink_prefs"
    private const val MASTER_KEY_ALIAS = "togouni_vault_master_key"
    private const val MASTER_KEY_URI = "android-keystore://$MASTER_KEY_ALIAS"
  }
}
