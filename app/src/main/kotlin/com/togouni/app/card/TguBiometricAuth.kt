package com.togouni.app.card

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

/**
 * Zero-dependency wrapper over Android's platform [BiometricPrompt] & [BiometricManager] (API 31+),
 * compatible with [androidx.activity.ComponentActivity] without requiring FragmentActivity.
 */
object TguBiometricAuth {
  private const val ALLOWED_AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_STRONG or
      BiometricManager.Authenticators.BIOMETRIC_WEAK

  fun isBiometricAvailable(context: Context): Boolean {
    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
    return bm.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
  }

  fun authenticate(
    context: Context,
    title: String,
    subtitle: String,
    negativeButtonText: String = "改用密码",
    onSuccess: () -> Unit,
    onFallbackToPin: () -> Unit,
    onError: (String) -> Unit,
  ): CancellationSignal? {
    if (!isBiometricAvailable(context)) {
      onFallbackToPin()
      return null
    }
    val executor = ContextCompat.getMainExecutor(context)
    val cancellationSignal = CancellationSignal()
    val builder = BiometricPrompt.Builder(context)
      .setTitle(title)
      .setSubtitle(subtitle)
      .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
      .setNegativeButton(negativeButtonText, executor) { _, _ ->
        onFallbackToPin()
      }
    val started = runCatching {
      builder.build().authenticate(
        cancellationSignal,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
            onSuccess()
          }

          override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            val isUserCancel = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
              errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
            if (isUserCancel) {
              onFallbackToPin()
            } else {
              onError(errString?.toString().orEmpty().ifBlank { "生物识别验证失败，请改用密码" })
              onFallbackToPin()
            }
          }
        },
      )
      true
    }.getOrDefault(false)
    if (!started) {
      onFallbackToPin()
      return null
    }
    return cancellationSignal
  }
}
