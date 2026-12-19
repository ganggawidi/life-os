package com.personal.lifeos.security

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

object BiometricGate {

    fun isDeviceSecure(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isDeviceSecure == true
    }

    fun authenticate(
        context: Context,
        title: String = "Buka Kunci Life OS",
        subtitle: String = "Gunakan sidik jari atau kunci layar HP Anda",
        onSuccess: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        if (!isDeviceSecure(context) || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(context)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                super.onAuthenticationError(errorCode, errString)
                onError(errString?.toString() ?: "Verifikasi dibatalkan.")
            }
        }

        runCatching {
            val prompt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
            } else {
                BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setNegativeButton("Batal", executor) { _, _ ->
                        onError("Dibatalkan.")
                    }
                    .build()
            }
            prompt.authenticate(CancellationSignal(), executor, callback)
        }.onFailure {
            // Jangan sampai pengguna terkunci jika hardware biometrik gagal dipanggil
            onSuccess()
        }
    }
}
