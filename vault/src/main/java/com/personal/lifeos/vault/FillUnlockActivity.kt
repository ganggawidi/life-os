package com.personal.lifeos.vault

import android.app.AlertDialog
import android.app.assist.AssistStructure
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import androidx.activity.ComponentActivity

@Suppress("DEPRECATION")
@androidx.annotation.RequiresApi(30)
class FillUnlockActivity : ComponentActivity() {
    private var cancellation: CancellationSignal? = null
    private var chooser: AlertDialog? = null
    private val expire = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setResult(RESULT_CANCELED)
        val request = verifiedRequest()
        if (request == null || savedInstanceState != null) {
            finish()
            return
        }
        window.decorView.postDelayed(expire, expiry() - SystemClock.elapsedRealtime())
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (getSystemService(BiometricManager::class.java).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            finish()
            return
        }
        val signal = CancellationSignal()
        cancellation = signal
        val subtitle = request.first.webDomain ?: request.second.packageName
        BiometricPrompt.Builder(this)
            .setTitle("Buka Vault untuk Autofill")
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()
            .authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (cancellation !== signal || isFinishing) return
                    cancellation = null
                    chooseLogin()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!isFinishing) finish()
                }
            })
    }

    private fun expiry() = intent.getLongExtra(FILL_EXPIRES, -1)

    private fun verifiedRequest(): Pair<LoginFields, AndroidTarget>? {
        if (SystemClock.elapsedRealtime() >= expiry()) return null
        val expected = intent.getStringExtra(FILL_PACKAGE) ?: return null
        val expectedDomain = intent.getStringExtra(FILL_WEB_DOMAIN)?.takeIf { it.isNotBlank() }
        val current = installedTarget(expected) ?: return null
        if (current.signingSha256 != intent.getStringExtra(FILL_CERT)) return null
        val structure = intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
            ?: return null
        val fields = if (expectedDomain != null) {
            parseBrowserLogin(structure)
        } else {
            parseNativeLogin(structure)
        } ?: return null
        if (fields.packageName != expected ||
            fields.webDomain != expectedDomain ||
            fields.username != intent.getParcelableExtra<AutofillId>(FILL_USERNAME) ||
            fields.password != intent.getParcelableExtra<AutofillId>(FILL_PASSWORD)
        ) return null
        return fields to current
    }

    private fun chooseLogin() {
        val request = verifiedRequest()
        if (request == null) {
            finish()
            return
        }
        val allLogins = try {
            VaultStore(applicationContext).read()
        } catch (_: Exception) {
            finish()
            return
        }
        val webDomain = request.first.webDomain
        val logins = if (webDomain != null) {
            loginsForWebDomain(allLogins, webDomain)
        } else {
            loginsForTarget(allLogins, request.second)
        }
        val targetLabel = webDomain ?: request.second.packageName
        if (logins.isEmpty()) {
            chooser = AlertDialog.Builder(this)
                .setTitle("Belum ada login cocok")
                .setMessage(
                    if (webDomain != null) {
                        "Belum ada login dengan URL '$webDomain' di Life OS Vault."
                    } else {
                        "Tautkan akun ke ${request.second.packageName} dari editor Vault."
                    }
                )
                .setPositiveButton("Tutup") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
            return
        }
        chooser = AlertDialog.Builder(this)
            .setTitle("Isi ke $targetLabel")
            .setItems(logins.map { "${it.label} · ${it.username}" }.toTypedArray()) { _, index ->
                if (verifiedRequest() == request) {
                    val login = logins[index]
                    val fields = request.first
                    val dataset = Dataset.Builder(fillLabel(login.label))
                        .setValue(fields.username, AutofillValue.forText(login.username))
                        .setValue(fields.password, AutofillValue.forText(login.password))
                        .build()
                    setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
                }
                finish()
            }
            .setNegativeButton("Batal") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    override fun onStop() {
        cancellation?.cancel()
        cancellation = null
        chooser?.dismiss()
        chooser = null
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(expire)
        super.onDestroy()
    }
}
