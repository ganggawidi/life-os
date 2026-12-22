package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@androidx.annotation.RequiresApi(30)
class SaveLoginActivity : ComponentActivity() {
    private var signal: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val pkg = intent?.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val webDomain = intent?.getStringExtra(EXTRA_WEB_DOMAIN)?.takeIf { it.isNotBlank() }
        val username = intent?.getStringExtra(EXTRA_USERNAME).orEmpty()
        val password = intent?.getStringExtra(EXTRA_PASSWORD).orEmpty()

        if (password.isEmpty() || (pkg.isEmpty() && webDomain == null)) {
            finish()
            return
        }

        val defaultLabel = webDomain?.substringBefore('.')?.replaceFirstChar { it.uppercase() }
            ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }

        setContent {
            VaultTheme {
                var label by remember { mutableStateOf(defaultLabel) }
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Simpan ke Life OS Vault?", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (webDomain != null) {
                                "Situs: $webDomain · Username: ${username.ifBlank { "-" }}"
                            } else {
                                "Aplikasi: $pkg · Username: ${username.ifBlank { "-" }}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it.take(120) },
                            label = { Text("Nama Layanan") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextButton(onClick = { finish() }, modifier = Modifier.weight(1f)) {
                                Text("Batal")
                            }
                            Button(
                                enabled = label.isNotBlank(),
                                onClick = {
                                    authenticateAndSave(
                                        label = label.trim(),
                                        username = username,
                                        password = password,
                                        packageName = pkg,
                                        webDomain = webDomain
                                    )
                                },
                                modifier = Modifier.weight(1.4f)
                            ) {
                                Text("Simpan / Perbarui")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun authenticateAndSave(
        label: String,
        username: String,
        password: String,
        packageName: String,
        webDomain: String?
    ) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (getSystemService(BiometricManager::class.java).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            Toast.makeText(this, "Aktifkan kunci layar Android terlebih dahulu.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val cancel = CancellationSignal()
        signal = cancel
        BiometricPrompt.Builder(this)
            .setTitle("Simpan Login ke Vault")
            .setAllowedAuthenticators(authenticators)
            .build()
            .authenticate(cancel, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (signal !== cancel || isFinishing) return
                    signal = null
                    runCatching {
                        val store = VaultStore(applicationContext)
                        val existing = store.read().toMutableList()
                        val target = if (webDomain == null && packageName.isNotBlank()) installedTarget(packageName) else null
                        val matchIdx = existing.indexOfFirst { item ->
                            item.itemType == VaultItemType.LOGIN &&
                                item.username.equals(username, ignoreCase = true) &&
                                (
                                    (webDomain != null && normalizeWebHost(item.url) == normalizeWebHost(webDomain)) ||
                                        (target != null && item.androidTarget == target)
                                    )
                        }
                        if (matchIdx >= 0) {
                            val prev = existing[matchIdx]
                            val nextHist = if (prev.password.isNotEmpty() && prev.password != password) {
                                (listOf(prev.password) + prev.passwordHistory).distinct().take(5)
                            } else prev.passwordHistory
                            existing[matchIdx] = prev.copy(
                                label = label,
                                password = password,
                                passwordHistory = nextHist
                            )
                            store.write(existing)
                            Toast.makeText(applicationContext, "Sandi '$label' diperbarui di Vault.", Toast.LENGTH_SHORT).show()
                        } else if (existing.size < VaultStore.MAX_ITEMS) {
                            existing.add(
                                Login(
                                    label = label,
                                    username = username,
                                    password = password,
                                    androidTarget = target,
                                    itemType = VaultItemType.LOGIN,
                                    url = webDomain?.let { "https://$it" }.orEmpty()
                                )
                            )
                            store.write(existing)
                            Toast.makeText(applicationContext, "Login '$label' tersimpan di Vault.", Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure {
                        Toast.makeText(applicationContext, "Gagal menyimpan ke Vault.", Toast.LENGTH_SHORT).show()
                    }
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!isFinishing) finish()
                }
            })
    }

    override fun onStop() {
        signal?.cancel()
        signal = null
        if (!isFinishing) finish()
        super.onStop()
    }

    companion object {
        const val EXTRA_PACKAGE = "save.extra.package"
        const val EXTRA_WEB_DOMAIN = "save.extra.web_domain"
        const val EXTRA_USERNAME = "save.extra.username"
        const val EXTRA_PASSWORD = "save.extra.password"
    }
}
