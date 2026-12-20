package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val receiving = receiver
                    val selectedRequest = request
                    val selectedPackage = packageBytes
                    val prepared = outgoing
                    LaunchedEffect(Unit) {
                        delay(10 * 60_000L)
                        finish()
                    }
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Transfer antarperangkat", style = MaterialTheme.typography.headlineMedium)
                        Text("Gunakan akun contoh. Biarkan layar transfer tetap terbuka pada perangkat penerima.")
                        if (message.isNotEmpty()) Text(message)
                        when {
                            receiving != null -> {
                                Text("Cocokkan kode permintaan ini langsung dengan perangkat pengirim.")
                                Text(transferCode(receiving.request))
                                Button(enabled = !working, onClick = { saveRequest.launch("vault-permintaan.lovreq") }) {
                                    Text("Simpan permintaan")
                                }
                                TextButton(enabled = !working, onClick = { openPackage.launch(arrayOf(MIME)) }) {
                                    Text("Pilih paket dari pengirim")
                                }
                                if (selectedPackage != null) {
                                    OutlinedTextField(code, { code = it.take(80) }, modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Kode paket dari perangkat pengirim") }, singleLine = true)
                                    Button(enabled = !working && code.isNotBlank(), onClick = {
                                        val verifiedCode = code
                                        authenticate {
                                            val logins = receiving.decrypt(selectedPackage, verifiedCode)
                                            VaultStore(applicationContext).restore(logins)
                                            receiver = null
                                            packageBytes = null
                                            code = ""
                                            message = "Transfer diterima. Buka Vault untuk melihat login."
                                        }
                                    }) { Text("Pulihkan ke Vault kosong") }
                                }
                            }
                            prepared != null -> {
                                Button(enabled = !working, onClick = { savePackage.launch("vault-transfer.lovpkg") }) {
                                    Text("Simpan paket transfer")
                                }
                            }
                            savedCode.isNotEmpty() -> Text(savedCode)
                            selectedRequest != null -> {
                                OutlinedTextField(code, { code = it.take(80) }, modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Kode dari perangkat penerima") }, singleLine = true)
                                Button(enabled = !working && code.isNotBlank(), onClick = {
                                    val verifiedCode = code
                                    authenticate {
                                        require(matchesTransferCode(selectedRequest, verifiedCode))
                                        outgoing = encryptTransfer(selectedRequest, verifiedCode,
                                            VaultStore(applicationContext).read())
                                        request = null
                                        code = ""
                                        message = "Paket terenkripsi siap disimpan."
                                    }
                                }) { Text("Buat paket transfer") }
                            }
                            else -> {
                                Button(enabled = !working, onClick = {
                                    try {
                                        receiver = TransferReceiver.create()
                                        message = ""
                                    } catch (_: Exception) {
                                        message = "X-Wing tidak tersedia pada perangkat ini."
                                    } catch (_: LinkageError) {
                                        message = "X-Wing tidak tersedia pada perangkat ini."
                                    }
                                }) { Text("Terima dari perangkat lama") }
                                TextButton(enabled = !working, onClick = { openRequest.launch(arrayOf(MIME)) }) {
                                    Text("Buka permintaan perangkat penerima")
                                }
                            }
                        }
                        TextButton(onClick = { finish() }) { Text("Tutup transfer") }
                    }
                }
            }
        }
    }

    private suspend fun readFile(uri: android.net.Uri): ByteArray = withContext(Dispatchers.IO) {
        requireNotNull(contentResolver.openInputStream(uri)).use(::readBackup)
    }

    private suspend fun writeFile(uri: android.net.Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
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
            BiometricManager.BIOMETRIC_SUCCESS) {
            message = "Aktifkan kunci layar Android untuk transfer."
            return
        }
        val signal = CancellationSignal()
        promptSignal = signal
        authenticatedAction = operation
        BiometricPrompt.Builder(this)
            .setTitle("Autentikasi transfer Vault")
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
