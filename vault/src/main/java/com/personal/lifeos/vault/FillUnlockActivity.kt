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
        val allLoginItems = allLogins.filter { it.itemType == VaultItemType.LOGIN }
        val webDomain = request.first.webDomain
        val exactMatches = if (webDomain != null) {
            loginsForWebDomain(allLoginItems, webDomain)
        } else {
            loginsForTarget(allLoginItems, request.second)
        }
        val targetLabel = webDomain ?: request.second.packageName
        if (allLoginItems.isEmpty()) {
            chooser = AlertDialog.Builder(this)
                .setTitle("Brankas Login Kosong")
                .setMessage("Tambahkan atau impor akun terlebih dahulu di Life OS Vault.")
                .setPositiveButton("Tutup") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
            return
        }

        val listToShow = if (exactMatches.isNotEmpty()) exactMatches else allLoginItems
        val dialogTitle = if (exactMatches.isNotEmpty()) {
            "Isi ke $targetLabel"
        } else {
            "Pilih Akun untuk $targetLabel"
        }

        chooser = AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setItems(listToShow.map { "${it.label} · ${it.username.ifBlank { "-" }}" }.toTypedArray()) { _, index ->
                if (verifiedRequest() == request) {
                    val login = listToShow[index]
                    val fields = request.first
                    val dsBuilder = Dataset.Builder(fillLabel(login.label))
                    fields.username?.let { dsBuilder.setValue(it, AutofillValue.forText(login.username)) }
                    fields.password?.let { dsBuilder.setValue(it, AutofillValue.forText(login.password)) }
                    setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dsBuilder.build()))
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
