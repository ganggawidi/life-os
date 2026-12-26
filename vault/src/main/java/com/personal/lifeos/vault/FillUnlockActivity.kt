package com.personal.lifeos.vault

import android.app.assist.AssistStructure
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.os.SystemClock
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Suppress("DEPRECATION")
@androidx.annotation.RequiresApi(30)
class FillUnlockActivity : ComponentActivity() {
    private var cancellation: CancellationSignal? = null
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
            .setTitle("Buka Life OS Vault")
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
        val allLoginItems = allLogins
            .filter { it.itemType == VaultItemType.LOGIN }
            .sortedByDescending { it.isFavorite }
        val webDomain = request.first.webDomain
        val exactMatches = if (webDomain != null) {
            loginsForWebDomain(allLoginItems, webDomain)
        } else {
            loginsForTarget(allLoginItems, request.second)
        }
        val matchedSet = exactMatches.toSet()
        val otherLogins = allLoginItems.filterNot { it in matchedSet }
        val targetLabel = webDomain ?: request.second.packageName

        setContent {
            VaultTheme {
                AutofillPickerSheet(
                    targetLabel = targetLabel,
                    exactMatches = exactMatches,
                    otherLogins = otherLogins,
                    onSelect = { login ->
                        if (verifiedRequest() == request) {
                            val fields = request.first
                            val dsBuilder = Dataset.Builder(
                                fillLabel(login.label, login.username.ifBlank { targetLabel })
                            )
                            fields.username?.let { dsBuilder.setValue(it, AutofillValue.forText(login.username)) }
                            fields.password?.let { dsBuilder.setValue(it, AutofillValue.forText(login.password)) }
                            // Auto-salin kode 2FA (TOTP) ke clipboard (ditandai sensitif) agar tinggal tempel
                            val seed = login.totpSeed?.takeIf { it.isNotBlank() }
                            if (seed != null) {
                                val code = runCatching { totp(seed, System.currentTimeMillis() / 1000L) }.getOrNull()
                                if (!code.isNullOrBlank()) {
                                    val cm = getSystemService(ClipboardManager::class.java)
                                    val clip = ClipData.newPlainText("Life OS Vault 2FA", code).apply {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            description.extras = PersistableBundle().apply {
                                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                            }
                                        }
                                    }
                                    cm?.setPrimaryClip(clip)
                                    val formatted = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code
                                    Toast.makeText(
                                        applicationContext,
                                        "Kode 2FA ($formatted) disalin otomatis — tinggal tempel",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            setResult(
                                RESULT_OK,
                                Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dsBuilder.build())
                            )
                        }
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onStop() {
        cancellation?.cancel()
        cancellation = null
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(expire)
        super.onDestroy()
    }
}

@Composable
private fun AutofillPickerSheet(
    targetLabel: String,
    exactMatches: List<Login>,
    otherLogins: List<Login>,
    onSelect: (Login) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    val filteredExact = remember(exactMatches, q) {
        if (q.isEmpty()) exactMatches else exactMatches.filter { matchesQuery(it, q) }
    }
    val filteredOther = remember(otherLogins, q) {
        if (q.isEmpty()) otherLogins else otherLogins.filter { matchesQuery(it, q) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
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
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                // Drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outline)
                )

                Spacer(Modifier.height(14.dp))

                // Header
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
                            text = "Life OS Vault",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = targetLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (exactMatches.isEmpty() && otherLogins.isEmpty()) {
                    VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Brankas login masih kosong",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Tambahkan atau impor akun terlebih dahulu di menu Password Manager Life OS.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tutup")
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                "Cari layanan, email, atau domain...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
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

                    Spacer(Modifier.height(12.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        if (filteredExact.isNotEmpty()) {
                            item {
                                Text(
                                    text = "COCOK UNTUK SITUS INI",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
                                )
                            }
                            itemsIndexed(filteredExact, key = { i, it -> "exact_${i}_${it.label}_${it.username}" }) { _, login ->
                                AutofillAccountRow(login = login, highlighted = true, onClick = { onSelect(login) })
                            }
                        }

                        if (filteredOther.isNotEmpty()) {
                            item {
                                if (filteredExact.isNotEmpty()) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                }
                                Text(
                                    text = if (filteredExact.isNotEmpty()) "AKUN LAINNYA" else "PILIH AKUN",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
                                )
                            }
                            itemsIndexed(filteredOther, key = { i, it -> "other_${i}_${it.label}_${it.username}" }) { _, login ->
                                AutofillAccountRow(login = login, highlighted = false, onClick = { onSelect(login) })
                            }
                        }

                        if (filteredExact.isEmpty() && filteredOther.isEmpty()) {
                            item {
                                Text(
                                    text = "Tidak ada akun yang cocok dengan \"$query\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutofillAccountRow(
    login: Login,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val initial = login.label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "L"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (highlighted) 1.25.dp else 1.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (highlighted) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = login.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!login.totpSeed.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "2FA",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = login.username.ifBlank { login.url.ifBlank { "-" } },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun matchesQuery(login: Login, q: String): Boolean {
    return login.label.lowercase().contains(q) ||
        login.username.lowercase().contains(q) ||
        login.url.lowercase().contains(q) ||
        login.folder.lowercase().contains(q)
}
