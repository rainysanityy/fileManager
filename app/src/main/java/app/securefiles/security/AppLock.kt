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

    fun authenticate(activity: Activity, title: String, onSuccess: () -> Unit, onFailure: () -> Unit = {}) {
        if (!isAvailable(activity)) {
            onFailure()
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
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFailure()
            },
        )
    }
}
