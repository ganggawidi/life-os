package com.personal.lifeos.vault

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.RequiresApi(30)
class VaultActivity : ComponentActivity() {
    private val store by lazy { VaultStore(applicationContext) }
    private var items by mutableStateOf<List<Login>?>(null)
    private var selected by mutableStateOf<Int?>(null)
    private var draft by mutableStateOf<Login?>(null)
    private var activeTab by mutableIntStateOf(0) // 0=Brankas, 1=Keamanan, 2=Pengaturan
    private var searchQuery by mutableStateOf("")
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
                if (successMessage.isNotEmpty()) message = successMessage
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Berkas cadangan tidak dapat diproses."
            } finally {
                transferring = false
            }
        }
    }

    private fun copyToClipboard(label: String, value: String, sensitive: Boolean) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, value)
        if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        message = "$label disalin."
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val themeMode = intent?.getStringExtra(EXTRA_THEME_MODE)

        setContent {
            VaultTheme(themeMode = themeMode) {
                val dark = when (themeMode?.uppercase()) {
                    "DARK" -> true
                    "LIGHT" -> false
                    else -> isSystemInDarkTheme()
                }
                val positiveColor = if (dark) VaultEmeraldDark else VaultEmeraldLight
                val warningColor = if (dark) VaultAmberDark else VaultAmberLight
                val dangerColor = if (dark) VaultRedDark else VaultRedLight

                val entries = items
                val entry = draft
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(entries != null) {
                    if (entries != null) {
                        delay(60_000)
                        lock()
                    }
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
                            title = {
                                Text(
                                    text = "Password Manager",
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            navigationIcon = {
                                IconButton(onClick = { finish() }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = "Kembali"
                                    )
                                }
                            },
                            actions = {
                                if (entries != null) {
                                    IconButton(onClick = { lock() }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lock,
                                            contentDescription = "Kunci Vault"
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        if (entries != null && activeTab == 0 && entry == null && entries.size < VaultStore.MAX_ITEMS) {
                            FloatingActionButton(
                                onClick = {
                                    selected = null
                                    targetPackage = ""
                                    reveal = false
                                    showTotp = false
                                    confirmDelete = false
                                    draft = Login("", "", "")
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Tambah Login")
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (entries == null) {
                            LockedVaultContent(
                                transferring = transferring,
                                onUnlock = { authenticate { items = store.read() } },
                                onRestoreBackup = {
                                    openBackupFile.launch(arrayOf("application/octet-stream", "application/*"))
                                },
                                onOpenTransfer = {
                                    startActivity(
                                        Intent(this@VaultActivity, DeviceTransferActivity::class.java)
                                            .putExtra(EXTRA_THEME_MODE, themeMode)
                                    )
                                }
                            )
                        } else {
                            val warnings = remember(entries) { checkPasswords(entries) }
                            val issueCount = remember(warnings) { warnings.count { it.isNotEmpty() } }

                            Column(modifier = Modifier.fillMaxSize()) {
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                ) {
                                    val tabLabels = listOf(
                                        "Brankas (${entries.size})",
                                        if (issueCount > 0) "Keamanan ($issueCount)" else "Keamanan",
                                        "Pengaturan"
                                    )
                                    tabLabels.forEachIndexed { idx, label ->
                                        SegmentedButton(
                                            selected = activeTab == idx,
                                            onClick = { activeTab = idx },
                                            shape = SegmentedButtonDefaults.itemShape(idx, tabLabels.size)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                when (activeTab) {
                                    0 -> VaultEntriesTab(
                                        entries = entries,
                                        warnings = warnings,
                                        searchQuery = searchQuery,
                                        onSearchChange = { searchQuery = it },
                                        warningColor = warningColor,
                                        positiveColor = positiveColor,
                                        onOpenEntry = { index, login ->
                                            selected = index
                                            draft = login
                                            targetPackage = login.androidTarget?.packageName.orEmpty()
                                            reveal = false
                                            showTotp = false
                                            confirmDelete = false
                                        },
                                        onCopyUsername = { login ->
                                            if (login.username.isNotBlank()) {
                                                copyToClipboard("Username", login.username, sensitive = false)
                                            }
                                        },
                                        onCopyPassword = { login ->
                                            copyToClipboard("Sandi", login.password, sensitive = true)
                                        }
                                    )
                                    1 -> VaultSecurityTab(
                                        entries = entries,
                                        warnings = warnings,
                                        positiveColor = positiveColor,
                                        warningColor = warningColor,
                                        dangerColor = dangerColor,
                                        onFixEntry = { index, login ->
                                            selected = index
                                            draft = login
                                            targetPackage = login.androidTarget?.packageName.orEmpty()
                                            reveal = false
                                            showTotp = false
                                            confirmDelete = false
                                        }
                                    )
                                    else -> VaultSettingsTab(
                                        hasEntries = entries.isNotEmpty(),
                                        onOpenAutofillSettings = {
                                            startActivity(
                                                Intent(
                                                    Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                                                    Uri.parse("package:$packageName")
                                                )
                                            )
                                        },
                                        onExportBackup = {
                                            authenticate { backup = exportBackup(entries) }
                                        },
                                        onOpenTransfer = {
                                            startActivity(
                                                Intent(this@VaultActivity, DeviceTransferActivity::class.java)
                                                    .putExtra(EXTRA_THEME_MODE, themeMode)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Sheet Editor Login (konsisten dengan TransactionEditorSheet / NoteEditorSheet)
                if (entries != null && entry != null) {
                    val savedSeed = selected?.let { entries.getOrNull(it)?.totpSeed }
                    LoginEditorSheet(
                        entry = entry,
                        isEditing = selected != null,
                        targetPackage = targetPackage,
                        revealPassword = reveal,
                        showTotpCode = showTotp,
                        savedSeedForLiveTotp = savedSeed,
                        confirmDelete = confirmDelete,
                        onEntryChange = { draft = it },
                        onTargetPackageChange = { targetPackage = it },
                        onToggleReveal = { reveal = !reveal },
                        onGeneratePassword = {
                            draft = entry.copy(password = generatePassword())
                            reveal = true
                        },
                        onCopyField = { label, value, sensitive ->
                            copyToClipboard(label, value, sensitive)
                        },
                        onToggleTotp = { showTotp = !showTotp },
                        onDismiss = { clearEditor() },
                        onDeleteClick = {
                            if (confirmDelete) {
                                persist(entries.filterIndexed { i, _ -> i != selected })
                            } else {
                                confirmDelete = true
                            }
                        },
                        onSave = {
                            val index = selected
                            val targetName = targetPackage.trim()
                            val saved = if (targetName.isEmpty()) {
                                entry.copy(androidTarget = null)
                            } else {
                                val target = installedTarget(targetName)
                                if (target == null) {
                                    message = "Paket tidak ditemukan atau identitasnya tidak dapat diperiksa."
                                    return@LoginEditorSheet
                                }
                                if (entry.androidTarget?.packageName == targetName && entry.androidTarget != target) {
                                    message = "Sertifikat berubah. Lepas tautan terlebih dahulu jika ingin menautkan ulang."
                                    return@LoginEditorSheet
                                }
                                entry.copy(androidTarget = target)
                            }
                            val seed = normalizeTotpSeed(entry.totpSeed.orEmpty())
                            if (seed == null) {
                                message = "Masukkan kunci Base32 autentikator yang valid."
                                return@LoginEditorSheet
                            }
                            val updated = saved.copy(totpSeed = seed.takeIf(String::isNotEmpty))
                            persist(entries.toMutableList().apply {
                                if (index == null) add(updated) else set(index, updated)
                            })
                        }
                    )
                }

                // Dialog Ekspor Cadangan Terenkripsi (.lov)
                backup?.let { preparedBackup ->
                    AlertDialog(
                        onDismissRequest = { backup = null },
                        title = { Text("Kode Pemulihan Cadangan") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Catat kode pemulihan ini dan simpan terpisah dari berkas .lov. Tanpa kode ini, cadangan tidak bisa dibuka.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = preparedBackup.recoveryCode,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        copyToClipboard("Kode pemulihan", preparedBackup.recoveryCode, sensitive = true)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Salin Kode Pemulihan")
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    pendingExport = preparedBackup.file
                                    lock()
                                    createBackupFile.launch("life-os-vault.lov")
                                }
                            ) {
                                Text("Simpan Berkas .lov")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { backup = null }) { Text("Batal") }
                        }
                    )
                }

                // Dialog Pemulihan Cadangan (.lov)
                pendingImport?.let { chosenBackup ->
                    AlertDialog(
                        onDismissRequest = { lock() },
                        title = { Text("Pulihkan Cadangan Vault") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Pemulihan hanya tersedia untuk Vault kosong agar data login yang sudah ada tetap terlindungi.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = recoveryCode,
                                    onValueChange = { recoveryCode = it.take(64) },
                                    label = { Text("Kode Pemulihan (43 karakter)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = recoveryCode.trim().length == 43,
                                onClick = {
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
                                }
                            ) {
                                Text("Pulihkan")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { lock() }) { Text("Batal") }
                        }
                    )
                }
            }
        }
    }

    private fun persist(entries: List<Login>) {
        authenticate {
            store.write(entries)
            items = entries
            clearEditor()
            message = "Perubahan brankas tersimpan."
        }
    }

    private fun authenticate(action: () -> Unit) {
        if (pending != null) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (getSystemService(BiometricManager::class.java).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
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
        activeTab = 0
        searchQuery = ""
        backup = null
        pendingImport = null
        recoveryCode = ""
        clearEditor()
    }

    override fun onStop() {
        lock()
        super.onStop()
    }

    companion object {
        const val EXTRA_THEME_MODE = EXTRA_VAULT_THEME_MODE
    }
}

@Composable
private fun LockedVaultContent(
    transferring: Boolean,
    onUnlock: () -> Unit,
    onRestoreBackup: () -> Unit,
    onOpenTransfer: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                modifier = Modifier.size(30.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = "Life OS Vault Terkunci",
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = "Terenkripsi lokal dengan AES-256-GCM & Android Keystore. Tidak tersinkron ke cloud maupun AI. Versi uji — gunakan akun contoh.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Button(
            enabled = !transferring,
            onClick = onUnlock,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Buka Vault dengan Biometrik")
        }

        Spacer(Modifier.height(8.dp))

        VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
            Text("Pemulihan & Transfer", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Pulihkan cadangan terenkripsi (.lov) ke Vault kosong atau pindahkan akun dari perangkat lama.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = !transferring,
                    onClick = onRestoreBackup,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Pulihkan .lov")
                }
                OutlinedButton(
                    enabled = !transferring,
                    onClick = onOpenTransfer,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Transfer HP")
                }
            }
        }
    }
}

@Composable
private fun VaultEntriesTab(
    entries: List<Login>,
    warnings: List<Set<PasswordWarning>>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    warningColor: androidx.compose.ui.graphics.Color,
    positiveColor: androidx.compose.ui.graphics.Color,
    onOpenEntry: (Int, Login) -> Unit,
    onCopyUsername: (Login) -> Unit,
    onCopyPassword: (Login) -> Unit
) {
    val indexedFiltered = remember(entries, searchQuery) {
        val q = searchQuery.trim().lowercase()
        entries.mapIndexed { idx, login -> idx to login }.filter { (_, login) ->
            q.isEmpty() ||
                login.label.lowercase().contains(q) ||
                login.username.lowercase().contains(q) ||
                (login.androidTarget?.packageName?.lowercase()?.contains(q) == true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Cari layanan, email, atau paket app...") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        if (indexedFiltered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (entries.isEmpty()) "Brankas Masih Kosong" else "Tidak Ada Hasil",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (entries.isEmpty()) {
                        "Ketuk tombol + di kanan bawah untuk menyimpan akun login pertama Anda."
                    } else {
                        "Coba kata kunci lain."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(indexedFiltered, key = { (idx, login) -> "${idx}_${login.label}" }) { (origIdx, login) ->
                    val entryWarnings = warnings.getOrNull(origIdx).orEmpty()
                    VaultCleanCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenEntry(origIdx, login) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = login.label,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (login.username.isNotBlank()) {
                                    Text(
                                        text = login.username,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val metaParts = buildList {
                                    if (login.totpSeed != null) add("2FA TOTP")
                                    if (login.androidTarget != null) add("Autofill")
                                }
                                if (metaParts.isNotEmpty() || entryWarnings.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (metaParts.isNotEmpty()) {
                                            Text(
                                                text = metaParts.joinToString(" · "),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = positiveColor
                                            )
                                        }
                                        if (entryWarnings.isNotEmpty()) {
                                            Text(
                                                text = "${entryWarnings.size} peringatan",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = warningColor
                                            )
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (login.username.isNotBlank()) {
                                    IconButton(onClick = { onCopyUsername(login) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Person,
                                            contentDescription = "Salin Username",
                                            modifier = Modifier.size(20.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { onCopyPassword(login) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Key,
                                        contentDescription = "Salin Sandi",
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultSecurityTab(
    entries: List<Login>,
    warnings: List<Set<PasswordWarning>>,
    positiveColor: androidx.compose.ui.graphics.Color,
    warningColor: androidx.compose.ui.graphics.Color,
    dangerColor: androidx.compose.ui.graphics.Color,
    onFixEntry: (Int, Login) -> Unit
) {
    val flagged = remember(entries, warnings) {
        entries.mapIndexedNotNull { idx, login ->
            val w = warnings.getOrNull(idx).orEmpty()
            if (w.isEmpty()) null else Triple(idx, login, w)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Pusat Keamanan Lokal", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        entries.isEmpty() -> "Belum ada akun login untuk diperiksa."
                        flagged.isEmpty() -> "Semua ${entries.size} akun lulus pemeriksaan lokal (panjang ≥15 karakter, unik, dan tidak umum)."
                        else -> "Ditemukan ${flagged.size} dari ${entries.size} akun yang disarankan segera diperkuat sandinya."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        entries.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                        flagged.isEmpty() -> positiveColor
                        else -> warningColor
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Pemeriksaan berjalan 100% lokal di perangkat (tidak mengirim sandi ke internet).",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        items(flagged, key = { (idx, login, _) -> "sec_${idx}_${login.label}" }) { (idx, login, findings) ->
            VaultCleanCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onFixEntry(idx, login) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = login.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        if (login.username.isNotBlank()) {
                            Text(
                                text = login.username,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = findings.joinToString(" · ") {
                                when (it) {
                                    PasswordWarning.SHORT -> "Kurang dari 15 karakter"
                                    PasswordWarning.COMMON -> "Sandi umum"
                                    PasswordWarning.REUSED -> "Dipakai ulang"
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (PasswordWarning.COMMON in findings) dangerColor else warningColor
                        )
                    }
                    OutlinedButton(onClick = { onFixEntry(idx, login) }) {
                        Text("Perbaiki")
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultSettingsTab(
    hasEntries: Boolean,
    onOpenAutofillSettings: () -> Unit,
    onExportBackup: () -> Unit,
    onOpenTransfer: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Autofill Android Native", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Aktifkan Life OS sebagai layanan Isi Otomatis Android agar akun yang ditautkan bisa diisi langsung di aplikasi native secara aman.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onOpenAutofillSettings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aktifkan Autofill Android")
                }
            }
        }

        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Cadangan Terenkripsi (.lov)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Ekspor seluruh isi brankas ke berkas .lov terenkripsi dengan kode pemulihan acak untuk disimpan secara offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    enabled = hasEntries,
                    onClick = onExportBackup,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Buat Cadangan Terenkripsi")
                }
            }
        }

        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Transfer Antarperangkat (X-Wing)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pindahkan isi brankas satu kali lewat berkas terenkripsi pascakuantum (HPKE X-Wing: ML-KEM-768 + X25519).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenTransfer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buka Transfer Antarperangkat")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginEditorSheet(
    entry: Login,
    isEditing: Boolean,
    targetPackage: String,
    revealPassword: Boolean,
    showTotpCode: Boolean,
    savedSeedForLiveTotp: String?,
    confirmDelete: Boolean,
    onEntryChange: (Login) -> Unit,
    onTargetPackageChange: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onGeneratePassword: () -> Unit,
    onCopyField: (label: String, value: String, sensitive: Boolean) -> Unit,
    onToggleTotp: () -> Unit,
    onDismiss: () -> Unit,
    onDeleteClick: () -> Unit,
    onSave: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isEditing) "Edit Login" else "Login Baru",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = entry.label,
                onValueChange = { onEntryChange(entry.copy(label = it.take(120))) },
                label = { Text("Nama Layanan") },
                placeholder = { Text("Misal: GitHub, BCA, Akun Kerja") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = entry.username,
                onValueChange = { onEntryChange(entry.copy(username = it.take(256))) },
                label = { Text("Nama Pengguna / Email") },
                singleLine = true,
                trailingIcon = {
                    if (entry.username.isNotBlank()) {
                        IconButton(onClick = { onCopyField("Username", entry.username, false) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin Username", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = entry.password,
                onValueChange = { onEntryChange(entry.copy(password = it.take(512))) },
                label = { Text("Sandi") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Row {
                        IconButton(onClick = onToggleReveal) {
                            Icon(
                                imageVector = if (revealPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (revealPassword) "Sembunyikan" else "Tampilkan",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (entry.password.isNotEmpty()) {
                            IconButton(onClick = { onCopyField("Sandi", entry.password, true) }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin Sandi", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedButton(
                onClick = onGeneratePassword,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Buat Sandi Acak 24 Karakter")
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            OutlinedTextField(
                value = entry.totpSeed.orEmpty(),
                onValueChange = { onEntryChange(entry.copy(totpSeed = it.take(256))) },
                label = { Text("Kunci Autentikator 2FA Base32 (Opsional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            if (savedSeedForLiveTotp != null && savedSeedForLiveTotp == entry.totpSeed) {
                if (!showTotpCode) {
                    OutlinedButton(onClick = onToggleTotp, modifier = Modifier.fillMaxWidth()) {
                        Text("Tampilkan Kode Autentikator (6 Digit)")
                    }
                } else {
                    var now by remember(savedSeedForLiveTotp) { mutableLongStateOf(System.currentTimeMillis() / 1000) }
                    LaunchedEffect(savedSeedForLiveTotp) {
                        while (true) {
                            delay(250)
                            now = System.currentTimeMillis() / 1000
                        }
                    }
                    val code = remember(savedSeedForLiveTotp, now / TOTP_PERIOD) { totp(savedSeedForLiveTotp, now) }
                    val remaining = (TOTP_PERIOD - now % TOTP_PERIOD).toInt()
                    VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Kode 2FA · ${remaining}d",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = code.chunked(3).joinToString(" "),
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                            Row {
                                IconButton(onClick = { onCopyField("Kode 2FA", code, true) }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin Kode 2FA")
                                }
                                TextButton(onClick = onToggleTotp) {
                                    Text("Tutup")
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (remaining.toFloat() / TOTP_PERIOD.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            strokeCap = StrokeCap.Round
                        )
                    }
                }
            }

            OutlinedTextField(
                value = targetPackage,
                onValueChange = { onTargetPackageChange(it.take(255)) },
                label = { Text("Paket Android Autofill (Opsional)") },
                placeholder = { Text("Contoh: com.contoh.app") },
                supportingText = {
                    val certInfo = entry.androidTarget?.let { "Sertifikat tertaut: …${it.signingSha256.takeLast(12)}" }
                        ?: "Isi hanya untuk aplikasi native yang Anda kenal."
                    Text(certInfo)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isEditing) {
                    OutlinedButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (confirmDelete) "Yakin Hapus?" else "Hapus",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Batal")
                    }
                }

                Button(
                    enabled = entry.label.isNotBlank() && entry.password.isNotEmpty(),
                    onClick = onSave,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
