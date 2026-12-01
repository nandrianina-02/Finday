package com.finday.app.ui.lock

import android.app.KeyguardManager
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Verrouillage de Finday par biométrie ou code de l'appareil (CDC 17).
 * Finday ne gère aucun code à lui : il s'appuie sur l'écran de verrouillage
 * d'Android, que l'utilisateur sait déjà utiliser et récupérer.
 */
object Biometrics {

    // BIOMETRIC_STRONG combiné au code de l'appareil n'est pas accepté avant
    // Android 11 ; la combinaison WEAK + code l'est partout.
    const val AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /** L'appareil a-t-il un moyen de déverrouillage (empreinte, visage, code, schéma) ? */
    fun available(context: Context): Boolean {
        val biometrie = runCatching {
            BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
        val code = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        return biometrie || code
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String? = null,
        onSuccess: () -> Unit,
        onFailure: () -> Unit = {},
    ) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFailure()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onFailure() }
    }
}
