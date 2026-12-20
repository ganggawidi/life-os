package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class VaultActivity : ComponentActivity() {
    private val store by lazy { VaultStore(applicationContext) }
    private var items by mutableStateOf<List<Login>?>(null)
    private var selected by mutableStateOf<Int?>(null)
    private var draft by mutableStateOf<Login?>(null)
    private var reveal by mutableStateOf(false)
    private var confirmDelete by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var pending: CancellationSignal? = null
    private var authenticatedAction: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val entries = items
                    val entry = draft
                    LaunchedEffect(entries != null) {
                        if (entries != null) {
                            delay(60_000)
                            lock()
                        }
                    }
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Life OS Vault", style = MaterialTheme.typography.headlineMedium)
                        Text("Versi uji. Gunakan akun contoh.")
                        if (message.isNotEmpty()) Text(message)
                        if (entries == null) {
                            Button(onClick = { authenticate { items = store.read() } }) { Text("Buka Vault") }
                        } else {
                            TextButton(onClick = { lock() }) { Text("Kunci") }
                            if (entry == null) {
                                Button(enabled = entries.size < VaultStore.MAX_ITEMS, onClick = {
                                    draft = Login("", "", "")
                                }) { Text("Tambah login") }
                                if (entries.isEmpty()) Text("Belum ada login.")
                                entries.forEachIndexed { index, login ->
                                    TextButton(onClick = { selected = index; draft = login }) { Text(login.label) }
                                }
                            } else {
                                OutlinedTextField(entry.label, { draft = entry.copy(label = it.take(120)) },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("Nama layanan") }, singleLine = true)
                                OutlinedTextField(entry.username, { draft = entry.copy(username = it.take(256)) },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("Nama pengguna") }, singleLine = true)
                                OutlinedTextField(entry.password, { draft = entry.copy(password = it.take(512)) },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("Sandi") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation())
                                Row {
                                    TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Sembunyikan" else "Tampilkan") }
                                    TextButton(onClick = { draft = entry.copy(password = generatePassword()); reveal = false }) {
                                        Text("Buat sandi")
                                    }
                                }
                                Button(enabled = entry.label.isNotBlank() && entry.password.isNotEmpty(), onClick = {
                                    val index = selected
                                    persist(entries.toMutableList().apply {
                                        if (index == null) add(entry) else set(index, entry)
                                    })
                                }) { Text("Simpan") }
                                TextButton(onClick = { clearEditor() }) { Text("Batal") }
                                if (selected != null) {
                                    TextButton(onClick = {
                                        if (confirmDelete) persist(entries.filterIndexed { i, _ -> i != selected })
                                        else confirmDelete = true
                                    }) { Text(if (confirmDelete) "Konfirmasi hapus" else "Hapus login") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun persist(entries: List<Login>) {
        authenticate {
            store.write(entries)
            items = entries
            clearEditor()
        }
    }

    private fun authenticate(action: () -> Unit) {
        if (pending != null) return
        message = ""
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (getSystemService(BiometricManager::class.java).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS) {
            message = "Aktifkan kunci layar Android untuk menggunakan Vault."
            return
        }
        val signal = CancellationSignal()
        pending = signal
        authenticatedAction = action
        BiometricPrompt.Builder(this)
            .setTitle("Autentikasi Life OS Vault")
            .setAllowedAuthenticators(authenticators)
            .build()
            .authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (pending !== signal) return
                    pending = null
                    val operation = authenticatedAction
                    authenticatedAction = null
                    try {
                        operation?.invoke()
                    } catch (_: Exception) {
                        lock()
                        message = "Vault tidak dapat dibaca atau disimpan. Data tidak direset."
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (pending !== signal) return
                    pending = null
                    authenticatedAction = null
                    message = "Autentikasi tidak selesai."
                }
            })
    }

    private fun clearEditor() {
        draft = null
        selected = null
        reveal = false
        confirmDelete = false
    }

    private fun lock() {
        val signal = pending
        pending = null
        authenticatedAction = null
        signal?.cancel()
        items = null
        clearEditor()
        message = ""
    }

    override fun onStop() {
        lock()
        super.onStop()
    }
}
