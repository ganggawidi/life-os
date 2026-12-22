package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        val targetSubtitle = webDomain ?: pkg

        setContent {
            VaultTheme {
                var label by remember { mutableStateOf(defaultLabel) }
                var showPassword by remember { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp,
                        shadowElevation = 16.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(38.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.outline)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Simpan ke Life OS Vault?",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = targetSubtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { finish() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Tutup",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Username / Email",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = username.ifBlank { "-" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Kata Sandi",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = if (showPassword) password else "•".repeat(password.length.coerceIn(8, 16)),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = "Tampilkan sandi",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = label,
                                onValueChange = { label = it.take(120) },
                                label = { Text("Nama Layanan") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { finish() },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Nanti")
                                }
                                Button(
                                    enabled = label.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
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
                                    Text("Simpan ke Vault")
                                }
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
