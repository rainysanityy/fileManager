// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/**
 * Optional app lock, built on the platform BiometricPrompt (no support library).
 *
 * Only Class 3 ("strong") biometrics or the device credential are accepted;
 * weak face unlock implementations do not qualify.
 *
 * Scope: this is an access gate for the UI of this app. It does not encrypt
 * anything, since the files live in shared storage owned by their provider.
 */
object AppLock {

    private const val AUTHENTICATORS = Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL

    fun isAvailable(context: Context): Boolean {
        val manager = context.getSystemService(BiometricManager::class.java) ?: return false
        return manager.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * [onFailure] receives true when the attempt should count against the
     * user (cancelled or locked out by the system), false when the prompt
     * merely went away (app left the foreground, hardware unavailable).
     */
    fun authenticate(activity: Activity, title: String, onSuccess: () -> Unit, onFailure: (Boolean) -> Unit = {}) {
        if (!isAvailable(activity)) {
            onFailure(false)
            return
        }
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setAllowedAuthenticators(AUTHENTICATORS)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFailure(
                    errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
                )
            },
        )
    }
}
