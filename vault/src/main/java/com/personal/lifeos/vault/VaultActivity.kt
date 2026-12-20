package com.personal.lifeos.vault

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@androidx.annotation.RequiresApi(30)
class VaultActivity : ComponentActivity() {
    private val store by lazy { VaultStore(applicationContext) }
    private var items by mutableStateOf<List<Login>?>(null)
    private var selected by mutableStateOf<Int?>(null)
    private var draft by mutableStateOf<Login?>(null)
    private var showSecurity by mutableStateOf(false)
    private var showTotp by mutableStateOf(false)
    private var targetPackage by mutableStateOf("")
    private var reveal by mutableStateOf(false)
    private var confirmDelete by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var pending: CancellationSignal? = null
    private var authenticatedAction: (() -> Unit)? = null

    private var backup by mutableStateOf<EncryptedBackup?>(null)
    private var pendingExport: ByteArray? = null
    private var pendingImport by mutableStateOf<ByteArray?>(null)
    private var recoveryCode by mutableStateOf("")
    private var transferring by mutableStateOf(false)

    private val createBackupFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = pendingExport
        pendingExport = null
        if (uri != null && bytes != null) transfer("Cadangan terenkripsi disimpan.") {
            val stream = contentResolver.openOutputStream(uri, "wt")
                ?: error("Backup output unavailable")
            stream.use { it.write(bytes) }
        }
    }

    private val openBackupFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer("") {
            val stream = contentResolver.openInputStream(uri) ?: error("Backup input unavailable")
            val bytes = stream.use(::readBackup)
            withContext(Dispatchers.Main) { pendingImport = bytes }
        }
    }

    private fun transfer(successMessage: String, operation: suspend () -> Unit) {
        transferring = true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                message = successMessage
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Berkas cadangan tidak dapat diproses."
            } finally {
                transferring = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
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
                        if (entry == null && !showSecurity && backup == null && pendingImport == null) {
                            TextButton(onClick = {
                                startActivity(android.content.Intent(this@VaultActivity, DeviceTransferActivity::class.java))
                            }) { Text("Transfer antarperangkat") }
                        }
                        if (entries != null && entry == null && !showSecurity) {
                            TextButton(onClick = {
                                startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                                    android.net.Uri.parse("package:" + packageName)))
                            }) { Text("Aktifkan autofill Android") }
                        }
                        if (message.isNotEmpty()) Text(message)
                        val preparedBackup = backup
                        val chosenBackup = pendingImport
                        if (preparedBackup != null) {
                            Text("Catat kode pemulihan dan simpan terpisah dari berkas cadangan.")
                            Text(preparedBackup.recoveryCode)
                            Button(onClick = {
                                pendingExport = preparedBackup.file
                                lock()
                                createBackupFile.launch("life-os-vault.lov")
                            }) { Text("Kode sudah dicatat, simpan berkas") }
                            TextButton(onClick = { backup = null }) { Text("Batal") }
                        } else if (chosenBackup != null) {
                            Text("Pemulihan hanya tersedia untuk Vault kosong.")
                            OutlinedTextField(recoveryCode, { recoveryCode = it.take(64) },
                                label = { Text("Kode pemulihan") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = PasswordVisualTransformation())
                            Button(enabled = recoveryCode.trim().length == 43, onClick = {
                                authenticate {
                                    try {
                                        val restored = importBackup(chosenBackup, recoveryCode)
                                        store.restore(restored)
                                        lock()
                                        message = "Cadangan dipulihkan. Buka Vault untuk melihat login."
                                    } catch (_: Exception) {
                                        recoveryCode = ""
                                        message = "Pemulihan gagal. Pastikan Vault kosong, berkas utuh, dan kode benar."
                                    }
                                }
                            }) { Text("Pulihkan") }
                            TextButton(onClick = { lock() }) { Text("Batal") }
                        } else if (entries == null) {
                            Button(enabled = !transferring, onClick = {
                                authenticate { items = store.read() }
                            }) { Text("Buka Vault") }
                            TextButton(enabled = !transferring, onClick = {
                                openBackupFile.launch(arrayOf("application/octet-stream", "application/*"))
                            }) { Text("Pulihkan cadangan") }
                        } else {
                            TextButton(onClick = { lock() }) { Text("Kunci") }
                            if (entry == null && showSecurity) {
                                val warnings = remember(entries) { checkPasswords(entries) }
                                Text("Pusat Keamanan", style = MaterialTheme.typography.titleLarge)
                                Text("Pemeriksaan lokal. Hasil ini tidak mencakup kebocoran data.")
                                if (warnings.none { it.isNotEmpty() }) {
                                    Text(if (entries.isEmpty()) "Belum ada login." else "Tidak ada temuan dari pemeriksaan ini.")
                                }
                                entries.forEachIndexed { index, login ->
                                    val findings = warnings[index]
                                    if (findings.isNotEmpty()) {
                                        TextButton(onClick = {
                                            selected = index
                                            draft = login
                                            targetPackage = login.androidTarget?.packageName.orEmpty()
                                        }) { Text(login.label) }
                                        Text(findings.joinToString(" · ") {
                                            when (it) {
                                                PasswordWarning.SHORT -> "Kurang dari 15 karakter"
                                                PasswordWarning.COMMON -> "Sandi umum"
                                                PasswordWarning.REUSED -> "Dipakai ulang"
                                            }
                                        })
                                    }
                                }
                                TextButton(onClick = { showSecurity = false }) { Text("Kembali ke Vault") }
                            } else if (entry == null) {
                                TextButton(onClick = { showSecurity = true }) { Text("Pusat Keamanan") }
                                TextButton(enabled = entries.isNotEmpty(), onClick = {
                                    authenticate { backup = exportBackup(entries) }
                                }) { Text("Buat cadangan terenkripsi") }
                                Button(enabled = entries.size < VaultStore.MAX_ITEMS, onClick = {
                                    draft = Login("", "", "")
                                }) { Text("Tambah login") }
                                if (entries.isEmpty()) Text("Belum ada login.")
                                entries.forEachIndexed { index, login ->
                                    TextButton(onClick = { selected = index; draft = login; targetPackage = login.androidTarget?.packageName.orEmpty() }) { Text(login.label) }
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
                                OutlinedTextField(entry.totpSeed.orEmpty(), { draft = entry.copy(totpSeed = it.take(256)); showTotp = false },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Kunci autentikator Base32 (opsional)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation())
                                val savedSeed = selected?.let { entries[it].totpSeed }
                                if (savedSeed != null && savedSeed == entry.totpSeed) {
                                    TextButton(onClick = { showTotp = !showTotp }) {
                                        Text(if (showTotp) "Sembunyikan kode" else "Tampilkan kode autentikator")
                                    }
                                    if (showTotp) {
                                        var now by remember(savedSeed) { mutableStateOf(System.currentTimeMillis() / 1000) }
                                        LaunchedEffect(savedSeed) {
                                            while (true) {
                                                delay(250)
                                                now = System.currentTimeMillis() / 1000
                                            }
                                        }
                                        val code = remember(savedSeed, now / TOTP_PERIOD) { totp(savedSeed, now) }
                                        Text("$code · ${TOTP_PERIOD - now % TOTP_PERIOD} detik")
                                    }
                                }
                                OutlinedTextField(targetPackage, { targetPackage = it.take(255) },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Paket Android untuk autofill (opsional)") },
                                    supportingText = { Text("Contoh com.contoh.app. Isi hanya untuk aplikasi yang Anda kenal.") })
                                entry.androidTarget?.let { target ->
                                    Text("Sertifikat tersimpan: …" + target.signingSha256.takeLast(12))
                                }
                                Button(enabled = entry.label.isNotBlank() && entry.password.isNotEmpty(), onClick = {
                                    val index = selected
                                    val targetName = targetPackage.trim()
                                    val saved = if (targetName.isEmpty()) {
                                        entry.copy(androidTarget = null)
                                    } else {
                                        val target = installedTarget(targetName)
                                        if (target == null) {
                                            message = "Paket tidak ditemukan atau identitasnya tidak dapat diperiksa."
                                            return@Button
                                        }
                                        if (entry.androidTarget?.packageName == targetName && entry.androidTarget != target) {
                                            message = "Sertifikat berubah. Lepas tautan terlebih dahulu jika ingin menautkan ulang."
                                            return@Button
                                        }
                                        entry.copy(androidTarget = target)
                                    }
                                    val seed = normalizeTotpSeed(entry.totpSeed.orEmpty())
                                    if (seed == null) {
                                        message = "Masukkan kunci Base32 autentikator yang valid."
                                        return@Button
                                    }
                                    val updated = saved.copy(totpSeed = seed.takeIf(String::isNotEmpty))
                                    persist(entries.toMutableList().apply {
                                        if (index == null) add(updated) else set(index, updated)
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
        targetPackage = ""
        selected = null
        reveal = false
        showTotp = false
        confirmDelete = false
    }

    private fun lock() {
        val signal = pending
        pending = null
        authenticatedAction = null
        signal?.cancel()
        items = null
        showSecurity = false
        backup = null
        pendingImport = null
        recoveryCode = ""
        clearEditor()
        message = ""
    }

    override fun onStop() {
        lock()
        super.onStop()
    }
}
