package com.radafiq.security

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

class BiometricAuthManager {
    private fun authenticators(allowDeviceCredential: Boolean): Int {
        val biometric = BiometricManager.Authenticators.BIOMETRIC_STRONG
        return if (allowDeviceCredential) biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL else biometric
    }

    fun canAuthenticate(activity: FragmentActivity, allowDeviceCredential: Boolean = true): Boolean =
        BiometricManager.from(activity).canAuthenticate(authenticators(allowDeviceCredential)) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        allowDeviceCredential: Boolean = true,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ): BiometricPrompt {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFailure(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    if (allowDeviceCredential) onFailure("Biometric verification failed. Please try again.")
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators(allowDeviceCredential))
            .apply {
                if (!allowDeviceCredential) setNegativeButtonText("Cancel")
            }
            .build()

        prompt.authenticate(promptInfo)
        return prompt
    }
}
