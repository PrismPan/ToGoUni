package com.togouni.app.system

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.togouni.app.ToGoUniApplication
import com.togouni.core.model.ParcelPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional, opt-in on-device notification listener for parcel pickup SMS and delivery alerts.
 * - Disabled by default; only active when the user explicitly grants Android Notification Access
 *   AND enables the in-app toggle after reviewing [PermissionRationaleDialog].
 * - Zero network upload; ignores ToGoUni's own notifications and non-delivery chatter.
 */
class TguParcelNotificationListener : NotificationListenerService() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    val notification = sbn?.notification ?: return
    val pkg = sbn.packageName.orEmpty()
    if (pkg.isBlank() || pkg == packageName) return
    if (!isInAppAutoCaptureEnabled(this)) return

    val extras = notification.extras ?: return
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
    val combined = listOf(title, bigText.ifBlank { text }).filter { it.isNotBlank() }.joinToString(" ")
    if (combined.length < 8) return

    // Fast pre-filter before running regex parser so unrelated chat notifications cost ~0ms
    val hasDeliverySignal = DELIVERY_FAST_KEYWORDS.any { combined.contains(it) }
    if (!hasDeliverySignal) return

    scope.launch {
      runCatching {
        val container = (application as ToGoUniApplication).container
        val result = container.parcelCoordinator.ingestFromText(
          rawText = combined,
          sourcePlatform = ParcelPlatform.NOTIFICATION,
        )
        if (result.addedCount > 0) {
          val latestStation = container.repository.getParcelPickupItemsOnce()
            .firstOrNull()?.stationName.orEmpty()
          TguNotificationCenter.notifyParcelPickupAdded(
            context = applicationContext,
            addedCount = result.addedCount,
            stationHint = latestStation,
          )
        }
      }
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    scope.cancel()
  }

  companion object {
    private const val PREFS_NAME = "tgu_parcel_listener_prefs"
    private const val KEY_AUTO_CAPTURE_ENABLED = "auto_capture_enabled"

    private val DELIVERY_FAST_KEYWORDS = listOf(
      "取件码", "取货码", "提货码", "凭码", "驿站", "快递柜", "丰巢",
      "菜鸟", "妈妈驿站", "兔喜", "顺丰", "圆通", "中通", "申通", "韵达", "极兔", "京东快递",
    )

    fun isSystemAccessGranted(context: Context): Boolean {
      val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners",
      ).orEmpty()
      val self = ComponentName(context, TguParcelNotificationListener::class.java).flattenToString()
      return enabledListeners.contains(self) || enabledListeners.contains(context.packageName)
    }

    fun isInAppAutoCaptureEnabled(context: Context): Boolean =
      context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_AUTO_CAPTURE_ENABLED, false)

    fun setInAppAutoCaptureEnabled(context: Context, enabled: Boolean) {
      context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_AUTO_CAPTURE_ENABLED, enabled)
        .apply()
    }

    fun createNotificationAccessSettingsIntent(): Intent =
      Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
  }
}
