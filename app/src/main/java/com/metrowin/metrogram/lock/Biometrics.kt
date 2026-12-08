package com.metrowin.metrogram.lock

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Fingerprint or face to open the lock, with the class of the Android framework (Android 10 and later): no library is added for it. The prompt is not tied to a key,
 * since the lock only closes the screens; the code stays the way in when the sensor says no.
 */
interface Biometrics {
    fun available(context: Context): Boolean

    /** Shows the system prompt; [onOk] only when the sensor recognised the person. Cancelling or failing does nothing: the code is still there. */
    fun ask(context: Context, title: String, cancel: String, onOk: () -> Unit)
}

object FrameworkBiometrics : Biometrics {
    @SuppressLint("MissingPermission")
    override fun available(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val m = context.getSystemService(BiometricManager::class.java) ?: return false
        return runCatching {
            (if (Build.VERSION.SDK_INT >= 30) m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) else @Suppress("DEPRECATION") m.canAuthenticate()) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }

    override fun ask(context: Context, title: String, cancel: String, onOk: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return
        runCatching {
            val executor = context.mainExecutor
            val builder = BiometricPrompt.Builder(context).setTitle(title).setNegativeButton(cancel, executor) { _, _ -> }
            if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            builder.build().authenticate(
                CancellationSignal(), executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { onOk() }
                },
            )
        }
    }
}
