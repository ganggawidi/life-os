package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.RequiresApi(30)
class DeviceTransferActivity : ComponentActivity() {
    private var receiver by mutableStateOf<TransferReceiver?>(null)
    private var request by mutableStateOf<ByteArray?>(null)
    private var packageBytes by mutableStateOf<ByteArray?>(null)
    private var outgoing by mutableStateOf<ByteArray?>(null)
    private var savedCode by mutableStateOf("")
    private var code by mutableStateOf("")
    private var message by mutableStateOf("")
    private var working by mutableStateOf(false)
    private var promptSignal: CancellationSignal? = null
    private var authenticatedAction: (() -> Unit)? = null

    private val saveRequest = registerForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        val bytes = receiver?.request
        if (uri != null && bytes != null) runFileOperation {
            writeFile(uri, bytes)
            message = "Permintaan disimpan. Cocokkan kodenya langsung dengan perangkat pengirim."
        }
    }
    private val openRequest = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runFileOperation {
            request = readFile(uri).also { require(it.size in 1..MAX_TRANSFER_REQUEST) }
            code = ""
        }
    }
    private val savePackage = registerForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        val bytes = outgoing
        if (uri != null && bytes != null) runFileOperation {
            writeFile(uri, bytes)
            outgoing = null
            savedCode = transferCode(bytes)
            message = "Paket tersimpan. Cocokkan kode paket langsung dengan perangkat penerima."
        }
    }
    private val openPackage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && receiver != null) runFileOperation {
            packageBytes = readFile(uri)
            code = ""
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val themeMode = intent?.getStringExtra(EXTRA_VAULT_THEME_MODE)

        setContent {
            VaultTheme(themeMode = themeMode) {
                val receiving = receiver
                val selectedRequest = request
                val selectedPackage = packageBytes
                val prepared = outgoing
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(Unit) {
                    delay(10 * 60_000L)
                    finish()
                }

                LaunchedEffect(message) {
                    if (message.isNotEmpty()) {
                        snackbarHostState.showSnackbar(message)
                        message = ""
                    }
                }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = { Text("Transfer Antarperangkat", style = MaterialTheme.typography.titleLarge) },
                            navigationIcon = {
                                IconButton(onClick = { finish() }) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                            Text("Enkripsi Pascakuantum (HPKE X-Wing)", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Transfer satu kali lewat berkas terenkripsi ke Vault kosong. Biarkan layar ini tetap terbuka pada perangkat penerima hingga selesai.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        when {
                            receiving != null -> {
                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Langkah 1 · Bagikan Permintaan", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Cocokkan kode verifikasi berikut langsung dengan layar perangkat pengirim:",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = transferCode(receiving.request),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Button(
                                        enabled = !working,
                                        onClick = { saveRequest.launch("vault-permintaan.lovreq") },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Simpan Berkas Permintaan (.lovreq)")
                                    }
                                }

                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Langkah 2 · Terima Paket Transfer", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        enabled = !working,
                                        onClick = { openPackage.launch(arrayOf(MIME)) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Pilih Paket dari Pengirim (.lovpkg)")
                                    }
                                    if (selectedPackage != null) {
                                        Spacer(Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = code,
                                            onValueChange = { code = it.take(80) },
                                            label = { Text("Kode Paket dari Perangkat Pengirim") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Button(
                                            enabled = !working && code.isNotBlank(),
                                            onClick = {
                                                val verifiedCode = code
                                                authenticate {
                                                    val logins = receiving.decrypt(selectedPackage, verifiedCode)
                                                    VaultStore(applicationContext).restore(logins)
                                                    receiver = null
                                                    packageBytes = null
                                                    code = ""
                                                    message = "Transfer diterima. Buka Vault untuk melihat login."
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Pulihkan ke Vault Kosong")
                                        }
                                    }
                                }
                            }

                            prepared != null -> {
                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Paket Terenkripsi Siap Disimpan", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        enabled = !working,
                                        onClick = { savePackage.launch("vault-transfer.lovpkg") },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Simpan Paket Transfer (.lovpkg)")
                                    }
                                }
                            }

                            savedCode.isNotEmpty() -> {
                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Kode Verifikasi Paket", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Tunjukkan kode ini ke perangkat penerima untuk membuka paket transfer:",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = savedCode,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }

                            selectedRequest != null -> {
                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Verifikasi Kode Penerima", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = code,
                                        onValueChange = { code = it.take(80) },
                                        label = { Text("Kode dari Perangkat Penerima") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Button(
                                        enabled = !working && code.isNotBlank(),
                                        onClick = {
                                            val verifiedCode = code
                                            authenticate {
                                                require(matchesTransferCode(selectedRequest, verifiedCode))
                                                outgoing = encryptTransfer(
                                                    selectedRequest,
                                                    verifiedCode,
                                                    VaultStore(applicationContext).read()
                                                )
                                                request = null
                                                code = ""
                                                message = "Paket terenkripsi siap disimpan."
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Buat Paket Transfer")
                                    }
                                }
                            }

                            else -> {
                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Perangkat Baru (Penerima)", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Buat berkas permintaan kunci sekali pakai di HP tujuan (Vault harus kosong).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Button(
                                        enabled = !working,
                                        onClick = {
                                            try {
                                                receiver = TransferReceiver.create()
                                                message = ""
                                            } catch (_: Exception) {
                                                message = "X-Wing tidak tersedia pada perangkat ini."
                                            } catch (_: LinkageError) {
                                                message = "X-Wing tidak tersedia pada perangkat ini."
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Terima dari Perangkat Lama")
                                    }
                                }

                                VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("Perangkat Lama (Pengirim)", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Buka berkas permintaan (.lovreq) dari HP tujuan untuk mengenkripsi isi Vault Anda.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedButton(
                                        enabled = !working,
                                        onClick = { openRequest.launch(arrayOf(MIME)) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Buka Permintaan Perangkat Penerima")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun readFile(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        requireNotNull(contentResolver.openInputStream(uri)).use(::readBackup)
    }

    private suspend fun writeFile(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    private fun runFileOperation(operation: suspend () -> Unit) {
        working = true
        lifecycleScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Berkas transfer tidak dapat diproses."
            } finally {
                working = false
            }
        }
    }

    private fun authenticate(operation: () -> Unit) {
        if (promptSignal != null) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (getSystemService(BiometricManager::class.java).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            message = "Aktifkan kunci layar Android untuk transfer."
            return
        }
        val signal = CancellationSignal()
        promptSignal = signal
        authenticatedAction = operation
        BiometricPrompt.Builder(this)
            .setTitle("Autentikasi Transfer Vault")
            .setAllowedAuthenticators(authenticators)
            .build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (promptSignal !== signal || isFinishing) return
                    promptSignal = null
                    val action = authenticatedAction
                    authenticatedAction = null
                    try {
                        action?.invoke()
                    } catch (_: Exception) {
                        message = "Transfer gagal. Periksa kode, dukungan X-Wing, dan pastikan Vault penerima kosong."
                    } catch (_: LinkageError) {
                        message = "X-Wing tidak tersedia pada perangkat ini."
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (promptSignal !== signal) return
                    promptSignal = null
                    authenticatedAction = null
                    message = "Autentikasi tidak selesai."
                }
            })
    }

    override fun onStop() {
        val signal = promptSignal
        authenticatedAction = null
        promptSignal = null
        signal?.cancel()
        super.onStop()
    }

    private companion object {
        const val MIME = "application/octet-stream"
    }
}
