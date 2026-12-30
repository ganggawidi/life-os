package com.personal.lifeos.vault

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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

private val DEFAULT_VAULT_FOLDERS = listOf("Pribadi", "Kerja", "Keuangan", "Sosial Media", "Belanja")

@androidx.annotation.RequiresApi(30)
class VaultActivity : ComponentActivity() {
    private val store by lazy { VaultStore(applicationContext) }
    private var items by mutableStateOf<List<Login>?>(null)
    private var selected by mutableStateOf<Int?>(null)
    private var draft by mutableStateOf<Login?>(null)
    private var activeTab by mutableIntStateOf(0) // 0=Brankas, 1=Dompet ID, 2=Keamanan, 3=Pengaturan
    private var initialTabFromIntent by mutableIntStateOf(0)
    private var suppressNextStopLock = false
    private var searchQuery by mutableStateOf("")
    private var typeFilter by mutableStateOf("ALL") // ALL, FAVORITE, LOGIN, CARD, NOTE, IDENTITY, WIFI
    private var folderFilter by mutableStateOf("ALL")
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
    private var pendingMigrationPreview by mutableStateOf<VaultImportParseResult?>(null)
    private var recoveryCode by mutableStateOf("")
    private var restoreMasterPassword by mutableStateOf("")
    private var restoreSecretKey by mutableStateOf("")
    private var showEmergencyKitSetup by mutableStateOf(false)
    private var emergencyKitResult by mutableStateOf<EmergencyKitBackup?>(null)
    private var showCloudSyncDialog by mutableStateOf<String?>(null) // "PUSH" or "PULL"
    private var pendingKitTextExport: String? = null
    private var breachCounts by mutableStateOf<Map<Int, Int>>(emptyMap())
    private var breachChecked by mutableStateOf(false)
    private var checkingBreach by mutableStateOf(false)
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

    private val createEmergencyKitDoc = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val txt = pendingKitTextExport
        pendingKitTextExport = null
        if (uri != null && txt != null) transfer("Dokumen Emergency Kit tersimpan.") {
            val stream = contentResolver.openOutputStream(uri, "wt")
                ?: error("Kit output unavailable")
            stream.use { it.write(txt.toByteArray(Charsets.UTF_8)) }
        }
    }

    private val scanQrFromCamera = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            val seed = TotpQrDecoder.decodeTotpSeedFromBitmap(bitmap)
            bitmap.recycle()
            if (seed != null) {
                draft = draft?.copy(totpSeed = seed)
                showTotp = false
                message = "Kode QR 2FA berhasil dipindai."
            } else {
                message = "QR Code 2FA (otpauth) tidak terdeteksi di foto. Coba lebih dekat atau gunakan Galeri."
            }
        }
    }

    private val scanQrFromGallery = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val seed = withContext(Dispatchers.IO) {
                    TotpQrDecoder.decodeTotpSeedFromUri(applicationContext, uri)
                }
                if (seed != null) {
                    draft = draft?.copy(totpSeed = seed)
                    showTotp = false
                    message = "Kode QR 2FA berhasil dibaca dari gambar."
                } else {
                    message = "Tidak ditemukan QR Code 2FA yang valid pada gambar tersebut."
                }
            }
        }
    }

    private val openBackupFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer("") {
            val stream = contentResolver.openInputStream(uri) ?: error("Backup input unavailable")
            val bytes = stream.use(::readBackup)
            withContext(Dispatchers.Main) { pendingImport = bytes }
        }
    }

    private val openMigrationFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            transferring = true
            lifecycleScope.launch {
                try {
                    val parsed = withContext(Dispatchers.IO) {
                        val rawBytes = contentResolver.openInputStream(uri)?.use(::readBackup)
                            ?: error("Berkas tidak dapat dibuka.")
                        val text = rawBytes.toString(Charsets.UTF_8)
                        rawBytes.fill(0)
                        VaultImporter.parseExportText(text)
                    }
                    if (parsed.items.isEmpty()) {
                        message = "Tidak ada item valid ditemukan di berkas tersebut."
                    } else {
                        pendingMigrationPreview = parsed
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Exception) {
                    message = err.message ?: "Berkas ekspor tidak dikenali. Gunakan Bitwarden JSON/CSV, Chrome CSV, atau 1Password CSV."
                } finally {
                    transferring = false
                }
            }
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
        initialTabFromIntent = (intent?.getIntExtra(EXTRA_INITIAL_TAB, 0) ?: 0).coerceIn(0, 3)
        activeTab = initialTabFromIntent
        // Jika sesi Vault masih aktif dalam rentang waktu kunci, langsung masuk tanpa kunci ulang!
        VaultSessionCache.getValidEntries(applicationContext)?.let { cached ->
            items = cached
            VaultOcrBridge.syncAllCardsFromEntries(applicationContext, cached)
        }
        val cloudConfig = VaultCloudConfig(
            url = intent?.getStringExtra(EXTRA_CLOUD_URL).orEmpty(),
            anonKey = intent?.getStringExtra(EXTRA_CLOUD_ANON_KEY).orEmpty(),
            email = intent?.getStringExtra(EXTRA_CLOUD_EMAIL).orEmpty(),
            password = intent?.getStringExtra(EXTRA_CLOUD_PASSWORD).orEmpty()
        )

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
                var prefillCardConsumed by remember { mutableStateOf(false) }
                var prefillVcConsumed by remember { mutableStateOf(false) }
                var pendingPrefillVc by remember { mutableStateOf<PersonalVerifiableCredential?>(null) }
                var autoPromptedOnce by remember { mutableStateOf(false) }
                var lockTimeoutMinutes by remember { mutableIntStateOf(VaultSessionCache.getTimeoutMinutes(applicationContext)) }
                var showVaultInfoDialog by remember { mutableStateOf(false) }

                BackHandler(enabled = entries != null && activeTab != 0) {
                    activeTab = 0
                }

                // Klik Vault -> langsung minta biometrik sekali -> langsung masuk ke tab Brankas / Dompet ID
                LaunchedEffect(Unit) {
                    if (items == null && !autoPromptedOnce) {
                        autoPromptedOnce = true
                        authenticate {
                            val loaded = store.read()
                            VaultSessionCache.putEntries(loaded)
                            VaultOcrBridge.syncAllCardsFromEntries(applicationContext, loaded)
                            items = loaded
                            activeTab = initialTabFromIntent
                        }
                    }
                }

                LaunchedEffect(entries != null, activeTab, lockTimeoutMinutes) {
                    if (entries != null) {
                        VaultSessionCache.touch()
                        val prefillLabel = intent?.getStringExtra(EXTRA_PREFILL_CARD_LABEL).orEmpty()
                        if (!prefillCardConsumed && prefillLabel.isNotBlank() && draft == null) {
                            prefillCardConsumed = true
                            activeTab = 1
                            val did = PersonalVcWallet.getOrCreateHolderDid().did
                            val cardNum = intent?.getStringExtra(EXTRA_PREFILL_CARD_NUMBER).orEmpty()
                            val cardExp = intent?.getStringExtra(EXTRA_PREFILL_CARD_EXPIRY).orEmpty()
                            val cardNotes = intent?.getStringExtra(EXTRA_PREFILL_CARD_NOTES).orEmpty()
                            val atmClaims = VcCardTemplate.KARTU_ATM.defaultClaims.map { (k, lbl, sens) ->
                                val v = when (k) {
                                    "no_kartu" -> cardNum
                                    "nama_bank" -> prefillLabel.substringBefore("(").trim()
                                    "jaringan" -> prefillLabel.substringAfter("(", "").substringBefore(")").trim()
                                    "berlaku" -> cardExp
                                    else -> ""
                                }
                                VcClaim(key = k, label = lbl, value = v, sensitive = sens)
                            } + if (cardNotes.isNotBlank()) listOf(VcClaim("catatan", "Catatan", cardNotes, false)) else emptyList()
                            pendingPrefillVc = PersonalVerifiableCredential(
                                template = VcCardTemplate.KARTU_ATM,
                                cardTitle = prefillLabel,
                                issuerName = prefillLabel.substringBefore("(").trim().ifBlank { "Bank Penerbit" },
                                issuerDid = did,
                                holderDid = did,
                                validFromIso = java.time.LocalDate.now().toString(),
                                validUntilIso = "",
                                claims = atmClaims
                            )
                        }
                        val prefillVcTpl = intent?.getStringExtra(EXTRA_PREFILL_VC_TEMPLATE).orEmpty()
                        if (!prefillVcConsumed && prefillVcTpl.isNotBlank()) {
                            prefillVcConsumed = true
                            activeTab = 1
                            val tpl = VcCardTemplate.fromCode(prefillVcTpl)
                            val vcTitle = intent?.getStringExtra(EXTRA_PREFILL_VC_TITLE).orEmpty().ifBlank { tpl.displayName }
                            val vcIssuer = intent?.getStringExtra(EXTRA_PREFILL_VC_ISSUER).orEmpty().ifBlank { tpl.defaultIssuer }
                            val vcValidUntil = intent?.getStringExtra(EXTRA_PREFILL_VC_VALID_UNTIL).orEmpty().take(10)
                            val claimsJson = intent?.getStringExtra(EXTRA_PREFILL_VC_CLAIMS_JSON).orEmpty()
                            val photoPath = intent?.getStringExtra(EXTRA_PREFILL_VC_PHOTO_PATH).orEmpty()

                            val parsedMap = linkedMapOf<String, String>()
                            runCatching {
                                if (claimsJson.isNotBlank()) {
                                    val arr = org.json.JSONArray(claimsJson)
                                    for (i in 0 until arr.length()) {
                                        val o = arr.optJSONObject(i) ?: continue
                                        val k = o.optString("key").trim()
                                        val v = o.optString("value").trim()
                                        if (k.isNotBlank() && v.isNotBlank()) parsedMap[k] = v
                                    }
                                }
                            }
                            val mergedClaims = mutableListOf<VcClaim>()
                            tpl.defaultClaims.forEach { (k, lbl, sens) ->
                                mergedClaims.add(VcClaim(key = k, label = lbl, value = parsedMap.remove(k).orEmpty(), sensitive = sens))
                            }
                            parsedMap.forEach { (k, v) ->
                                mergedClaims.add(
                                    VcClaim(
                                        key = k,
                                        label = k.replace('_', ' ').replaceFirstChar { it.uppercase() },
                                        value = v,
                                        sensitive = k.lowercase() in setOf("nik", "nip", "no_kartu", "cvv", "pin", "no_sim", "npwp", "no_paspor", "alamat")
                                    )
                                )
                            }

                            var photoB64 = ""
                            if (photoPath.isNotBlank()) {
                                val tempPhoto = java.io.File(photoPath)
                                if (tempPhoto.exists()) {
                                    runCatching {
                                        val bmp = BitmapFactory.decodeFile(tempPhoto.absolutePath)
                                        if (bmp != null) {
                                            photoB64 = PersonalVcWallet.compressBitmapToBase64(bmp)
                                            bmp.recycle()
                                        }
                                    }
                                    runCatching { tempPhoto.delete() }
                                }
                            }

                            val did = PersonalVcWallet.getOrCreateHolderDid().did
                            pendingPrefillVc = PersonalVerifiableCredential(
                                template = tpl,
                                cardTitle = vcTitle,
                                issuerName = vcIssuer,
                                issuerDid = did,
                                holderDid = did,
                                validFromIso = java.time.LocalDate.now().toString(),
                                validUntilIso = vcValidUntil,
                                claims = mergedClaims,
                                photoJpegBase64 = photoB64
                            )
                        }
                        if (lockTimeoutMinutes > 0) {
                            delay(lockTimeoutMinutes * 60_000L)
                            lock()
                        }
                    }
                }

                LaunchedEffect(message) {
                    if (message.isNotEmpty()) {
                        snackbarHostState.showSnackbar(message)
                        message = ""
                    }
                }

                val warnings = remember(entries) {
                    if (entries == null) emptyList() else checkPasswords(entries)
                }
                val issueCount = remember(warnings) { warnings.count { it.isNotEmpty() } }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                TextButton(
                                    onClick = { finish() },
                                    modifier = Modifier.padding(start = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = "Kembali ke Life OS",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Life OS", fontWeight = FontWeight.SemiBold)
                                }
                            },
                            title = {
                                Text(
                                    text = when {
                                        entries == null -> "Vault"
                                        activeTab == 0 -> "Sandi"
                                        activeTab == 1 -> "Dompet Kartu"
                                        activeTab == 2 -> "Keamanan"
                                        else -> "Pengaturan"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            actions = {
                                IconButton(onClick = { showVaultInfoDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = "Informasi Keamanan Vault",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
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
                                Icon(Icons.Outlined.Add, contentDescription = "Tambah Item")
                            }
                        }
                    },
                    bottomBar = {
                        if (entries != null) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                NavigationBarItem(
                                    selected = activeTab == 0,
                                    onClick = { activeTab = 0 },
                                    icon = { Icon(Icons.Outlined.Key, contentDescription = "Sandi") },
                                    label = { Text("Sandi", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                                NavigationBarItem(
                                    selected = activeTab == 1,
                                    onClick = { activeTab = 1 },
                                    icon = { Icon(Icons.Outlined.Badge, contentDescription = "Kartu & ID") },
                                    label = { Text("Kartu & ID", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                                NavigationBarItem(
                                    selected = activeTab == 2,
                                    onClick = { activeTab = 2 },
                                    icon = { Icon(Icons.Outlined.Shield, contentDescription = "Keamanan") },
                                    label = {
                                        Text(
                                            text = if (issueCount > 0) "Keamanan ($issueCount)" else "Keamanan",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                                NavigationBarItem(
                                    selected = activeTab == 3,
                                    onClick = { activeTab = 3 },
                                    icon = { Icon(Icons.Outlined.Tune, contentDescription = "Pengaturan") },
                                    label = { Text("Pengaturan", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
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
                                onUnlock = {
                                    authenticate {
                                        val loaded = store.read()
                                        VaultSessionCache.putEntries(loaded)
                                        VaultOcrBridge.syncAllCardsFromEntries(applicationContext, loaded)
                                        items = loaded
                                        activeTab = initialTabFromIntent
                                    }
                                }
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                when (activeTab) {
                                    0 -> VaultEntriesTab(
                                        entries = entries,
                                        warnings = warnings,
                                        searchQuery = searchQuery,
                                        typeFilter = typeFilter,
                                        folderFilter = folderFilter,
                                        onSearchChange = { searchQuery = it },
                                        onTypeFilterChange = { typeFilter = it },
                                        onFolderFilterChange = { folderFilter = it },
                                        onOpenDompetId = { activeTab = 1 },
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
                                        onToggleFavorite = { index, login ->
                                            val updatedList = entries.toMutableList().apply {
                                                set(index, login.copy(isFavorite = !login.isFavorite))
                                            }
                                            persistSmart(updatedList)
                                        },
                                        onCopyPrimary = { login ->
                                            if (login.username.isNotBlank()) {
                                                val lbl = when (login.itemType) {
                                                    VaultItemType.CARD -> "Nomor Kartu"
                                                    VaultItemType.IDENTITY -> "Nomor Identitas"
                                                    else -> "Username"
                                                }
                                                copyToClipboard(lbl, login.username, sensitive = login.itemType == VaultItemType.CARD)
                                            }
                                        },
                                        onCopySecret = { login ->
                                            val secretVal = if (login.itemType == VaultItemType.NOTE) login.notes else login.password
                                            if (secretVal.isNotBlank()) {
                                                val lbl = when (login.itemType) {
                                                    VaultItemType.CARD -> "CVV / PIN"
                                                    VaultItemType.NOTE -> "Catatan Rahasia"
                                                    VaultItemType.WIFI -> "Sandi Wi-Fi"
                                                    else -> "Sandi"
                                                }
                                                copyToClipboard(lbl, secretVal, sensitive = true)
                                            }
                                        }
                                    )
                                    1 -> IdentityWalletTab(
                                        allEntries = entries,
                                        onSaveIdentityLogin = { existingIdx, identityLogin, auditOnly ->
                                            val updatedList = entries.toMutableList().apply {
                                                if (existingIdx != null && existingIdx in indices) {
                                                    set(existingIdx, identityLogin)
                                                } else {
                                                    add(identityLogin)
                                                }
                                            }
                                            if (auditOnly) {
                                                items = updatedList
                                                runCatching { store.write(updatedList) }
                                            } else {
                                                persistSmart(
                                                    entries = updatedList,
                                                    customMessage = "Kartu '${identityLogin.label}' tersimpan di Dompet ID."
                                                )
                                            }
                                        },
                                        onDeleteIdentityAt = { idx ->
                                            if (idx in entries.indices) {
                                                persistSmart(
                                                    entries = entries.filterIndexed { i, _ -> i != idx },
                                                    customMessage = "Kartu identitas dihapus dari Dompet ID."
                                                )
                                            }
                                        },
                                        onCopySensitive = { lbl, v -> copyToClipboard(lbl, v, sensitive = true) },
                                        onShowMessage = { message = it },
                                        onPrepareExternalLauncher = { suppressNextStopLock = true },
                                        prefillVcDraft = pendingPrefillVc,
                                        onPrefillConsumed = { pendingPrefillVc = null }
                                    )
                                    2 -> VaultSecurityTab(
                                        entries = entries,
                                        warnings = warnings,
                                        breachCounts = breachCounts,
                                        breachChecked = breachChecked,
                                        checkingBreach = checkingBreach,
                                        positiveColor = positiveColor,
                                        warningColor = warningColor,
                                        dangerColor = dangerColor,
                                        onRunBreachCheck = {
                                            if (checkingBreach) return@VaultSecurityTab
                                            checkingBreach = true
                                            lifecycleScope.launch {
                                                try {
                                                    val res = withContext(Dispatchers.IO) {
                                                        BreachChecker.auditAllLogins(entries)
                                                    }
                                                    breachCounts = res
                                                    breachChecked = true
                                                    message = if (res.isEmpty()) {
                                                        "Aman! Tidak ada sandi yang ditemukan pada database kebocoran."
                                                    } else {
                                                        "Ditemukan ${res.size} akun dengan sandi yang pernah bocor!"
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (_: Exception) {
                                                    message = "Gagal memeriksa kebocoran. Pastikan koneksi internet aktif."
                                                } finally {
                                                    checkingBreach = false
                                                }
                                            }
                                        },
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
                                        itemCount = entries.size,
                                        lockTimeoutMinutes = lockTimeoutMinutes,
                                        cloudConfigured = cloudConfig.isConfigured,
                                        transferring = transferring,
                                        onChangeLockTimeout = { mins ->
                                            lockTimeoutMinutes = mins
                                            VaultSessionCache.setTimeoutMinutes(applicationContext, mins)
                                            message = "Rentang kunci otomatis diatur: ${VaultSessionCache.timeoutLabel(mins)}."
                                        },
                                        onOpenCloudPush = { showCloudSyncDialog = "PUSH" },
                                        onOpenCloudPull = { showCloudSyncDialog = "PULL" },
                                        onOpenMigrationImport = {
                                            suppressNextStopLock = true
                                            openMigrationFile.launch(arrayOf("application/json", "text/*", "application/octet-stream", "*/*"))
                                        },
                                        onOpenEmergencyKit = { showEmergencyKitSetup = true },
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
                                        onRestoreBackup = {
                                            suppressNextStopLock = true
                                            openBackupFile.launch(arrayOf("application/octet-stream", "application/*"))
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

                // Bottom Sheet Editor Item Multi-Tipe (Login, Kartu, Catatan Rahasia, Identitas, Wi-Fi)
                if (entries != null && entry != null) {
                    val origEntry = selected?.let { entries.getOrNull(it) }
                    val savedSeed = origEntry?.totpSeed
                    val allFolders = remember(entries) {
                        (DEFAULT_VAULT_FOLDERS + entries.map { it.folder }.filter { it.isNotBlank() }).distinct()
                    }
                    LoginEditorSheet(
                        entry = entry,
                        isEditing = selected != null,
                        availableFolders = allFolders,
                        targetPackage = targetPackage,
                        revealPassword = reveal,
                        showTotpCode = showTotp,
                        savedSeedForLiveTotp = savedSeed,
                        confirmDelete = confirmDelete,
                        onEntryChange = { draft = it },
                        onTargetPackageChange = { targetPackage = it },
                        onToggleReveal = { reveal = !reveal },
                        onApplyGeneratedPassword = { generated ->
                            draft = entry.copy(password = generated)
                            reveal = true
                        },
                        onCopyField = { label, value, sensitive ->
                            copyToClipboard(label, value, sensitive)
                        },
                        onScanQrCamera = {
                            suppressNextStopLock = true
                            scanQrFromCamera.launch(null)
                        },
                        onScanQrGallery = {
                            suppressNextStopLock = true
                            scanQrFromGallery.launch("image/*")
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
                            val saved = if (entry.itemType != VaultItemType.LOGIN || targetName.isEmpty()) {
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
                            val seed = if (entry.itemType == VaultItemType.LOGIN) {
                                val rawSeed = entry.totpSeed.orEmpty().trim()
                                if (rawSeed.isEmpty()) "" else VaultImporter.extractTotpSeed(rawSeed)
                            } else ""
                            if (seed == null) {
                                message = "Masukkan kunci Base32 autentikator yang valid."
                                return@LoginEditorSheet
                            }
                            // Simpan riwayat sandi lama otomatis jika sandi berubah
                            val prevPw = origEntry?.password.orEmpty()
                            val nextHistory = if (prevPw.isNotEmpty() && prevPw != saved.password) {
                                (listOf(prevPw) + saved.passwordHistory).distinct().take(5)
                            } else {
                                saved.passwordHistory
                            }
                            val updated = saved.copy(
                                totpSeed = seed.takeIf(String::isNotEmpty),
                                folder = saved.folder.trim().ifBlank { "Pribadi" },
                                passwordHistory = nextHistory
                            )
                            persist(entries.toMutableList().apply {
                                if (index == null) add(updated) else set(index, updated)
                            })
                        }
                    )
                }

                // Dialog Konfirmasi Migrasi dari Bitwarden / Chrome / 1Password
                pendingMigrationPreview?.let { preview ->
                    val currentItems = entries.orEmpty()
                    val sim = remember(preview, currentItems) {
                        VaultImporter.mergeImportedLogins(currentItems, preview.items)
                    }
                    AlertDialog(
                        onDismissRequest = { pendingMigrationPreview = null },
                        title = { Text("Impor ${preview.sourceFormat}") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Ditemukan ${preview.items.size} item valid (${sim.addedCount} item baru, ${sim.duplicateCount} duplikat dilewati).",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (sim.truncatedCount > 0) {
                                    Text(
                                        text = "${sim.truncatedCount} item melewati batas maksimum ${VaultStore.MAX_ITEMS} item.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = warningColor
                                    )
                                }
                                Text(
                                    text = "Seluruh data langsung dienkripsi lokal AES-256-GCM ke Android Keystore. Demi keamanan, segera hapus berkas ekspor .json/.csv dari penyimpanan HP setelah impor selesai.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = sim.addedCount > 0,
                                onClick = {
                                    pendingMigrationPreview = null
                                    persist(
                                        entries = sim.merged,
                                        customMessage = "Berhasil mengimpor ${sim.addedCount} item dari ${preview.sourceFormat}."
                                    )
                                }
                            ) {
                                Text("Impor ${sim.addedCount} Item")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingMigrationPreview = null }) { Text("Batal") }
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

                // Dialog Informasi Arsitektur Keamanan (disembunyikan di balik ikon (i))
                if (showVaultInfoDialog) {
                    AlertDialog(
                        onDismissRequest = { showVaultInfoDialog = false },
                        title = { Text("Tentang Keamanan Vault") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "• Penyimpanan Lokal: Seluruh sandi, kode 2FA, kartu identitas, kartu ATM, dan foto fisik dienkripsi lokal menggunakan AES-256-GCM di Android Keystore (terisolasi 100% dari AI).",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "• Dompet Kartu & Identitas: Mengikuti arsitektur Verifiable Credential (W3C VC v2 + SD-JWT) dengan tanda tangan kriptografi perangkat (StrongBox / TEE ECDSA P-256) dan fitur Bagikan Seperlunya.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "• Sinkronisasi Ekstensi & PC: Cukup menggunakan 1 Password Vault Anda (PBKDF2 600.000 iterasi + AES-256-GCM Zero-Knowledge) — server cloud tidak pernah tahu sandi maupun isi brankas Anda.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showVaultInfoDialog = false }) { Text("Mengerti") }
                        }
                    )
                }

                // Dialog Sinkronisasi Cloud 1-Password (HP <-> Ekstensi Browser & PC Web)
                showCloudSyncDialog?.let { mode ->
                    val currentItems = entries.orEmpty()
                    var mp by remember(mode) { mutableStateOf("") }
                    var useLegacySk by remember(mode) { mutableStateOf(false) }
                    var sk by remember(mode) { mutableStateOf("") }
                    val isPush = mode == "PUSH"
                    AlertDialog(
                        onDismissRequest = { showCloudSyncDialog = null },
                        title = {
                            Text(if (isPush) "Sinkronkan ke Cloud" else "Tarik Vault dari Cloud")
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (isPush) {
                                        "Masukkan Password Vault Anda. Di Ekstensi Browser dan PC Web nanti Anda cukup mengetik password ini saja untuk langsung membuka seluruh sandi & kartu."
                                    } else {
                                        "Masukkan Password Vault yang Anda pakai saat mengunggah ke Cloud."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = mp,
                                    onValueChange = { mp = it.take(128) },
                                    label = { Text("Password Vault (min 8 karakter)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!isPush) {
                                    TextButton(onClick = { useLegacySk = !useLegacySk }) {
                                        Text(
                                            text = if (useLegacySk) "Sembunyikan Secret Key lama" else "Cadangan lama pakai Secret Key?",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (useLegacySk) {
                                        OutlinedTextField(
                                            value = sk,
                                            onValueChange = { sk = it.take(80) },
                                            label = { Text("Secret Key Lama (LO-XXXXXX-...)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = !transferring && mp.length >= 8 && (!useLegacySk || sk.trim().length >= 32),
                                onClick = {
                                    val chosenMp = mp
                                    val chosenSk = if (useLegacySk) sk.trim() else ""
                                    showCloudSyncDialog = null
                                    transferring = true
                                    lifecycleScope.launch {
                                        try {
                                            if (isPush) {
                                                withContext(Dispatchers.IO) {
                                                    VaultCloudSync.pushEncryptedVault(cloudConfig, currentItems, chosenMp)
                                                }
                                                message = "Vault (${currentItems.size} item) tersinkron ke Cloud. Buka di PC/Ekstensi cukup dengan Password ini."
                                            } else {
                                                val pulled = withContext(Dispatchers.IO) {
                                                    VaultCloudSync.pullEncryptedVault(cloudConfig, chosenMp, chosenSk)
                                                }
                                                val merged = VaultImporter.mergeImportedLogins(currentItems, pulled.items)
                                                if (merged.addedCount > 0) {
                                                    persist(
                                                        entries = merged.merged,
                                                        customMessage = "Berhasil menarik ${merged.addedCount} item baru dari Cloud."
                                                    )
                                                } else {
                                                    message = "Vault sudah sinkron dengan Cloud (${pulled.items.size} item)."
                                                }
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (err: Exception) {
                                            message = err.message ?: "Sinkronisasi Cloud gagal. Periksa Password Vault & koneksi."
                                        } finally {
                                            transferring = false
                                        }
                                    }
                                }
                            ) {
                                Text(if (isPush) "Sinkronkan" else "Tarik Data")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCloudSyncDialog = null }) { Text("Batal") }
                        }
                    )
                }

                // Dialog Buat Emergency Kit (Master Password + Secret Key 256-bit .lov2)
                if (showEmergencyKitSetup && entries != null) {
                    var mp1 by remember { mutableStateOf("") }
                    var mp2 by remember { mutableStateOf("") }
                    val validMp = mp1.length >= 8 && mp1 == mp2
                    AlertDialog(
                        onDismissRequest = { showEmergencyKitSetup = false },
                        title = { Text("Emergency Kit (Gaya 1Password)") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Buat cadangan .lov2 yang dikunci dengan Master Password (minimal 8 karakter) + Secret Key 256-bit acak (PBKDF2 600.000 iterasi + AES-256-GCM).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = mp1,
                                    onValueChange = { mp1 = it.take(128) },
                                    label = { Text("Master Password (min 8 kar)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = mp2,
                                    onValueChange = { mp2 = it.take(128) },
                                    label = { Text("Ulangi Master Password") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = validMp && !transferring,
                                onClick = {
                                    val chosenMp = mp1
                                    showEmergencyKitSetup = false
                                    authenticate {
                                        transferring = true
                                        lifecycleScope.launch {
                                            try {
                                                val kit = withContext(Dispatchers.IO) {
                                                    VaultRecoveryKit.exportWithMasterAndSecretKey(entries, chosenMp)
                                                }
                                                emergencyKitResult = kit
                                            } catch (_: Exception) {
                                                message = "Gagal membuat Emergency Kit."
                                            } finally {
                                                transferring = false
                                            }
                                        }
                                    }
                                }
                            ) { Text("Buat Emergency Kit") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showEmergencyKitSetup = false }) { Text("Batal") }
                        }
                    )
                }

                // Dialog Hasil Emergency Kit (Simpan Secret Key + Berkas .lov2)
                emergencyKitResult?.let { kit ->
                    AlertDialog(
                        onDismissRequest = { emergencyKitResult = null },
                        title = { Text("Secret Key Emergency Kit") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Simpan Secret Key 256-bit ini dan berkas .lov2 secara terpisah. Master Password Anda TIDAK pernah ditulis ke file.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = kit.secretKey,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                OutlinedButton(
                                    onClick = { copyToClipboard("Secret Key", kit.secretKey, true) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Salin Secret Key")
                                }
                                OutlinedButton(
                                    onClick = {
                                        suppressNextStopLock = true
                                        pendingKitTextExport = kit.emergencyKitText
                                        createEmergencyKitDoc.launch("LifeOS-Emergency-Kit.txt")
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Simpan Dokumen Kit (.txt)")
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    pendingExport = kit.fileBytes
                                    emergencyKitResult = null
                                    lock()
                                    createBackupFile.launch("life-os-vault.lov2")
                                }
                            ) { Text("Simpan Cadangan .lov2") }
                        },
                        dismissButton = {
                            TextButton(onClick = { emergencyKitResult = null }) { Text("Tutup") }
                        }
                    )
                }

                // Dialog Pemulihan Cadangan (.lov v1, .lov2 Emergency Kit, atau .lov3 Password-Only)
                pendingImport?.let { chosenBackup ->
                    val isLov2 = remember(chosenBackup) { VaultRecoveryKit.isLov2Backup(chosenBackup) }
                    val isLov3 = remember(chosenBackup) { VaultRecoveryKit.isLov3Backup(chosenBackup) }
                    AlertDialog(
                        onDismissRequest = { lock() },
                        title = { Text("Pulihkan Cadangan Vault") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Pemulihan hanya tersedia saat Vault masih kosong.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isLov3) {
                                    OutlinedTextField(
                                        value = restoreMasterPassword,
                                        onValueChange = { restoreMasterPassword = it.take(128) },
                                        label = { Text("Password Vault") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (isLov2) {
                                    OutlinedTextField(
                                        value = restoreMasterPassword,
                                        onValueChange = { restoreMasterPassword = it.take(128) },
                                        label = { Text("Master Password") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = restoreSecretKey,
                                        onValueChange = { restoreSecretKey = it.take(80) },
                                        label = { Text("Secret Key (LO-XXXXXX-...)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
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
                            }
                        },
                        confirmButton = {
                            val canRestore = when {
                                isLov3 -> restoreMasterPassword.length >= 8
                                isLov2 -> restoreMasterPassword.length >= 8 && restoreSecretKey.trim().length >= 32
                                else -> recoveryCode.trim().length == 43
                            }
                            Button(
                                enabled = canRestore && !transferring,
                                onClick = {
                                    val mp = restoreMasterPassword
                                    val sk = restoreSecretKey
                                    val rc = recoveryCode
                                    authenticate {
                                        transferring = true
                                        lifecycleScope.launch {
                                            try {
                                                val restored = withContext(Dispatchers.IO) {
                                                    when {
                                                        isLov3 -> VaultRecoveryKit.importWithPasswordOnly(chosenBackup, mp)
                                                        isLov2 -> VaultRecoveryKit.importWithMasterAndSecretKey(chosenBackup, mp, sk)
                                                        else -> importBackup(chosenBackup, rc)
                                                    }
                                                }
                                                store.restore(restored)
                                                lock()
                                                message = "Cadangan dipulihkan (${restored.size} item). Buka Vault untuk melihat."
                                            } catch (_: Exception) {
                                                recoveryCode = ""
                                                restoreMasterPassword = ""
                                                message = "Pemulihan gagal. Pastikan Vault kosong, berkas utuh, dan kunci benar."
                                            } finally {
                                                transferring = false
                                            }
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

    private fun persist(entries: List<Login>, customMessage: String = "Perubahan brankas tersimpan.") {
        authenticate {
            store.write(entries)
            VaultSessionCache.putEntries(entries)
            VaultOcrBridge.syncAllCardsFromEntries(applicationContext, entries)
            items = entries
            clearEditor()
            message = customMessage
        }
    }

    private fun persistSmart(entries: List<Login>, customMessage: String = "Perubahan brankas tersimpan.") {
        val directWrite = runCatching { store.write(entries) }
        if (directWrite.isSuccess) {
            VaultSessionCache.putEntries(entries)
            VaultOcrBridge.syncAllCardsFromEntries(applicationContext, entries)
            items = entries
            clearEditor()
            message = customMessage
        } else {
            persist(entries, customMessage)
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
        VaultSessionCache.clear()
        items = null
        activeTab = 0
        searchQuery = ""
        typeFilter = "ALL"
        folderFilter = "ALL"
        backup = null
        pendingImport = null
        pendingMigrationPreview = null
        recoveryCode = ""
        restoreMasterPassword = ""
        restoreSecretKey = ""
        showEmergencyKitSetup = false
        emergencyKitResult = null
        showCloudSyncDialog = null
        breachCounts = emptyMap()
        breachChecked = false
        checkingBreach = false
        clearEditor()
    }

    override fun onStop() {
        if (suppressNextStopLock) {
            suppressNextStopLock = false
        } else {
            VaultSessionCache.touch()
        }
        super.onStop()
    }

    companion object {
        const val EXTRA_THEME_MODE = EXTRA_VAULT_THEME_MODE
        const val EXTRA_INITIAL_TAB = "extra_vault_initial_tab"
        const val EXTRA_CLOUD_URL = "extra_vault_cloud_url"
        const val EXTRA_CLOUD_ANON_KEY = "extra_vault_cloud_anon_key"
        const val EXTRA_CLOUD_EMAIL = "extra_vault_cloud_email"
        const val EXTRA_CLOUD_PASSWORD = "extra_vault_cloud_password"
        const val EXTRA_PREFILL_CARD_LABEL = "extra_vault_prefill_card_label"
        const val EXTRA_PREFILL_CARD_NUMBER = "extra_vault_prefill_card_number"
        const val EXTRA_PREFILL_CARD_EXPIRY = "extra_vault_prefill_card_expiry"
        const val EXTRA_PREFILL_CARD_NOTES = "extra_vault_prefill_card_notes"
        const val EXTRA_PREFILL_VC_TEMPLATE = "extra_vault_prefill_vc_template"
        const val EXTRA_PREFILL_VC_TITLE = "extra_vault_prefill_vc_title"
        const val EXTRA_PREFILL_VC_ISSUER = "extra_vault_prefill_vc_issuer"
        const val EXTRA_PREFILL_VC_VALID_UNTIL = "extra_vault_prefill_vc_valid_until"
        const val EXTRA_PREFILL_VC_CLAIMS_JSON = "extra_vault_prefill_vc_claims_json"
        const val EXTRA_PREFILL_VC_PHOTO_PATH = "extra_vault_prefill_vc_photo_path"
    }
}

@Composable
private fun LockedVaultContent(
    transferring: Boolean,
    onUnlock: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Vault & Dompet Identitas",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Autentikasi biometrik sekali untuk mengakses Brankas Sandi, Dompet ID (KTP/ASN/SIM), dan Kartu ATM Anda.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Button(
            enabled = !transferring,
            onClick = onUnlock,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Buka dengan Biometrik")
        }
    }
}

@Composable
private fun VaultEntriesTab(
    entries: List<Login>,
    warnings: List<Set<PasswordWarning>>,
    searchQuery: String,
    typeFilter: String,
    folderFilter: String,
    onSearchChange: (String) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onFolderFilterChange: (String) -> Unit,
    onOpenDompetId: () -> Unit,
    warningColor: androidx.compose.ui.graphics.Color,
    positiveColor: androidx.compose.ui.graphics.Color,
    onOpenEntry: (Int, Login) -> Unit,
    onToggleFavorite: (Int, Login) -> Unit,
    onCopyPrimary: (Login) -> Unit,
    onCopySecret: (Login) -> Unit
) {
    val nonIdentityEntries = remember(entries) {
        entries.filter { it.itemType != VaultItemType.IDENTITY && it.itemType != VaultItemType.CARD }
    }
    val identityCount = remember(entries) {
        entries.count { it.itemType == VaultItemType.IDENTITY || it.itemType == VaultItemType.CARD }
    }
    val folders = remember(nonIdentityEntries) {
        nonIdentityEntries.map { it.folder.ifBlank { "Pribadi" } }.distinct().sorted()
    }

    val indexedFiltered = remember(entries, searchQuery, typeFilter, folderFilter) {
        val q = searchQuery.trim().lowercase()
        entries.mapIndexed { idx, login -> idx to login }
            .filter { (_, login) ->
                if (login.itemType == VaultItemType.IDENTITY || login.itemType == VaultItemType.CARD) return@filter false
                val matchType = when (typeFilter) {
                    "ALL" -> true
                    "FAVORITE" -> login.isFavorite
                    else -> login.itemType.key == typeFilter
                }
                val matchFolder = folderFilter == "ALL" || login.folder.equals(folderFilter, ignoreCase = true)
                val matchQuery = q.isEmpty() ||
                    login.label.lowercase().contains(q) ||
                    login.username.lowercase().contains(q) ||
                    login.url.lowercase().contains(q) ||
                    login.folder.lowercase().contains(q) ||
                    login.notes.lowercase().contains(q) ||
                    (login.androidTarget?.packageName?.lowercase()?.contains(q) == true)
                matchType && matchFolder && matchQuery
            }
            .sortedWith(compareByDescending<Pair<Int, Login>> { it.second.isFavorite }.thenBy { it.second.label.lowercase() })
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Cari layanan, email, URL, kartu bank, atau catatan...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val typeOptions = listOf("ALL" to "Semua", "FAVORITE" to "Favorit") +
                    VaultItemType.entries.filter { it != VaultItemType.IDENTITY && it != VaultItemType.CARD }.map { it.key to it.label }
                items(typeOptions) { (key, label) ->
                    FilterChip(
                        selected = typeFilter == key,
                        onClick = { onTypeFilterChange(key) },
                        label = { Text(label) }
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenDompetId,
                        leadingIcon = {
                            Icon(Icons.Outlined.Badge, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text(if (identityCount > 0) "Dompet ID & ATM ($identityCount) →" else "Dompet ID & ATM →") }
                    )
                }
            }
            if (folders.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = folderFilter == "ALL",
                            onClick = { onFolderFilterChange("ALL") },
                            label = { Text("Semua Folder") }
                        )
                    }
                    items(folders) { folder ->
                        FilterChip(
                            selected = folderFilter.equals(folder, ignoreCase = true),
                            onClick = { onFolderFilterChange(folder) },
                            label = { Text(folder) }
                        )
                    }
                }
            }
        }

        if (indexedFiltered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (nonIdentityEntries.isEmpty()) "Brankas Sandi Masih Kosong" else "Tidak Ada Hasil",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (nonIdentityEntries.isEmpty()) {
                        "Ketuk tombol + di kanan bawah untuk menyimpan sandi/kartu bank, buka tab Dompet ID untuk menyimpan KTP/ASN/VC, atau tab Pengaturan untuk impor Bitwarden."
                    } else {
                        "Coba ubah filter atau kata kunci pencarian."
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
                items(indexedFiltered, key = { (idx, login) -> "${idx}_${login.itemType.key}_${login.label}" }) { (origIdx, login) ->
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
                            Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                                Text(
                                    text = login.label,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when (login.itemType) {
                                    VaultItemType.NOTE -> login.notes.lines().firstOrNull().orEmpty()
                                    else -> login.username.ifBlank { login.url }
                                }
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val metaParts = buildList {
                                    if (login.itemType != VaultItemType.LOGIN) add(login.itemType.label)
                                    if (login.folder.isNotBlank()) add(login.folder)
                                    if (login.totpSeed != null) add("2FA")
                                    if (login.androidTarget != null) add("Autofill")
                                }
                                if (metaParts.isNotEmpty() || entryWarnings.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (metaParts.isNotEmpty()) {
                                            Text(
                                                text = metaParts.joinToString(" · "),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = positiveColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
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
                                IconButton(onClick = { onToggleFavorite(origIdx, login) }) {
                                    Icon(
                                        imageVector = if (login.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                        contentDescription = "Favorit",
                                        modifier = Modifier.size(19.dp),
                                        tint = if (login.isFavorite) warningColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (login.username.isNotBlank()) {
                                    IconButton(onClick = { onCopyPrimary(login) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Person,
                                            contentDescription = "Salin Username",
                                            modifier = Modifier.size(19.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                val hasSecret = if (login.itemType == VaultItemType.NOTE) login.notes.isNotBlank() else login.password.isNotBlank()
                                if (hasSecret) {
                                    IconButton(onClick = { onCopySecret(login) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Key,
                                            contentDescription = "Salin Sandi",
                                            modifier = Modifier.size(19.dp),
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
}

@Composable
private fun VaultSecurityTab(
    entries: List<Login>,
    warnings: List<Set<PasswordWarning>>,
    breachCounts: Map<Int, Int>,
    breachChecked: Boolean,
    checkingBreach: Boolean,
    positiveColor: androidx.compose.ui.graphics.Color,
    warningColor: androidx.compose.ui.graphics.Color,
    dangerColor: androidx.compose.ui.graphics.Color,
    onRunBreachCheck: () -> Unit,
    onFixEntry: (Int, Login) -> Unit
) {
    val loginCount = remember(entries) { entries.count { it.itemType == VaultItemType.LOGIN && it.password.isNotEmpty() } }
    val flagged = remember(entries, warnings, breachCounts) {
        entries.mapIndexedNotNull { idx, login ->
            val w = warnings.getOrNull(idx).orEmpty()
            val b = breachCounts[idx] ?: 0
            if (w.isEmpty() && b == 0) null else Triple(idx, login, w to b)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Pusat Keamanan & Audit Kebocoran", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        loginCount == 0 -> "Belum ada akun login untuk diperiksa."
                        flagged.isEmpty() -> "Semua $loginCount akun login lulus pemeriksaan lokal (panjang ≥15 karakter, unik, tidak umum)."
                        else -> "Ditemukan ${flagged.size} dari $loginCount akun yang disarankan segera diperkuat sandinya."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        loginCount == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                        flagged.isEmpty() -> positiveColor
                        else -> warningColor
                    }
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = loginCount > 0 && !checkingBreach,
                    onClick = onRunBreachCheck,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (checkingBreach) "Memeriksa via HIBP k-Anonymity..."
                        else if (breachChecked) "Periksa Ulang Kebocoran Sandi (HIBP)"
                        else "Cek Kebocoran Sandi (HIBP k-Anonymity)"
                    )
                }
                if (checkingBreach) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Privasi k-Anonymity: hanya 5 huruf awal hash SHA-1 yang dikirim ke Have I Been Pwned; sandi asli tidak pernah keluar dari HP.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        items(flagged, key = { (idx, login, _) -> "sec_${idx}_${login.label}" }) { (idx, login, pair) ->
            val (findings, breaches) = pair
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
                        val labels = buildList {
                            if (breaches > 0) add("BOCOR ${"%,d".format(java.util.Locale("id", "ID"), breaches)}x di internet")
                            findings.forEach {
                                add(
                                    when (it) {
                                        PasswordWarning.SHORT -> "Kurang dari 15 karakter"
                                        PasswordWarning.COMMON -> "Sandi umum"
                                        PasswordWarning.REUSED -> "Dipakai ulang"
                                    }
                                )
                            }
                        }
                        Text(
                            text = labels.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (breaches > 0 || PasswordWarning.COMMON in findings) dangerColor else warningColor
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultSettingsTab(
    itemCount: Int,
    lockTimeoutMinutes: Int,
    cloudConfigured: Boolean,
    transferring: Boolean,
    onChangeLockTimeout: (Int) -> Unit,
    onOpenCloudPush: () -> Unit,
    onOpenCloudPull: () -> Unit,
    onOpenMigrationImport: () -> Unit,
    onOpenEmergencyKit: () -> Unit,
    onOpenAutofillSettings: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onOpenTransfer: () -> Unit
) {
    var infoTopic by remember { mutableStateOf<Pair<String, String>?>(null) }

    infoTopic?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { infoTopic = null },
            title = { Text(title) },
            text = { Text(body, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { infoTopic = null }) { Text("Tutup") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Durasi Kunci Otomatis", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 5, 15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = lockTimeoutMinutes == mins,
                            onClick = { onChangeLockTimeout(mins) },
                            label = { Text(VaultSessionCache.timeoutLabel(mins)) }
                        )
                    }
                }
            }
        }
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sinkronisasi Ekstensi & PC", style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        onClick = {
                            infoTopic = "Sinkronisasi Cloud Zero-Knowledge" to
                                "Seluruh sandi & kartu dienkripsi lokal di HP dengan Password Vault Anda (PBKDF2 600.000 iterasi + AES-256-GCM) sebelum dikirim ke Supabase. Di Ekstensi Browser & PC Web Anda cukup memasukkan Password Vault yang sama — tanpa token tambahan."
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = "Info Cloud", modifier = Modifier.size(18.dp))
                    }
                }
                if (!cloudConfigured) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Hubungkan akun Supabase terlebih dahulu di menu Pengaturan Life OS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = cloudConfigured && itemCount > 0 && !transferring,
                        onClick = onOpenCloudPush,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sinkronkan")
                    }
                    OutlinedButton(
                        enabled = cloudConfigured && !transferring,
                        onClick = onOpenCloudPull,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Tarik Cloud")
                    }
                }
            }
        }
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Autofill Android", style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        onClick = {
                            infoTopic = "Autofill Aplikasi & Browser" to
                                "Mengisi otomatis username & sandi di aplikasi Android dan browser (Chrome, Samsung Internet, Brave, Edge, Firefox) serta menawarkan simpan sandi baru."
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = "Info Autofill", modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAutofillSettings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aktifkan Layanan Autofill")
                }
            }
        }
        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Impor dari Bitwarden / Chrome", style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        onClick = {
                            infoTopic = "Migrasi Password Manager" to
                                "Mendukung file ekspor Bitwarden (.json / .csv), Chrome / Edge (.csv), dan 1Password (.csv) hingga ${VaultStore.MAX_ITEMS} item (saat ini terisi $itemCount)."
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = "Info Migrasi", modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !transferring,
                    onClick = onOpenMigrationImport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pilih File Ekspor (.json / .csv)")
                }
            }
        }

        item {
            VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Cadangan & Transfer Perangkat", style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        onClick = {
                            infoTopic = "Cadangan Offline & Transfer Kuantum" to
                                "• Cadangan File: Menyimpan berkas cadangan terenkripsi offline untuk dipulihkan di HP baru.\n• Emergency Kit: Cadangan dengan Secret Key cetak untuk darurat.\n• Transfer Perangkat: Pemindahan satu kali antar HP dengan enkripsi tahan kuantum (X-Wing)."
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = "Info Cadangan", modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = itemCount > 0 && !transferring,
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Ekspor File")
                    }
                    OutlinedButton(
                        enabled = !transferring,
                        onClick = onRestoreBackup,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Pulihkan File")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = itemCount > 0 && !transferring,
                        onClick = onOpenEmergencyKit,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Emergency Kit")
                    }
                    OutlinedButton(
                        onClick = onOpenTransfer,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Transfer HP")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LoginEditorSheet(
    entry: Login,
    isEditing: Boolean,
    availableFolders: List<String>,
    targetPackage: String,
    revealPassword: Boolean,
    showTotpCode: Boolean,
    savedSeedForLiveTotp: String?,
    confirmDelete: Boolean,
    onEntryChange: (Login) -> Unit,
    onTargetPackageChange: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onApplyGeneratedPassword: (String) -> Unit,
    onCopyField: (label: String, value: String, sensitive: Boolean) -> Unit,
    onScanQrCamera: () -> Unit,
    onScanQrGallery: () -> Unit,
    onToggleTotp: () -> Unit,
    onDismiss: () -> Unit,
    onDeleteClick: () -> Unit,
    onSave: () -> Unit
) {
    var showGeneratorPanel by remember { mutableStateOf(false) }
    var genLength by remember { mutableIntStateOf(24) }
    var genSymbols by remember { mutableStateOf(true) }
    var showHistory by remember { mutableStateOf(false) }

    val canSave = when (entry.itemType) {
        VaultItemType.NOTE -> entry.label.isNotBlank() && entry.notes.isNotBlank()
        VaultItemType.IDENTITY -> entry.label.isNotBlank() && (entry.username.isNotBlank() || entry.notes.isNotBlank())
        else -> entry.label.isNotBlank() && entry.password.isNotEmpty()
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEditing) "Edit ${entry.itemType.label}" else "Item Baru",
                    style = MaterialTheme.typography.titleLarge
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Favorit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = entry.isFavorite,
                        onCheckedChange = { onEntryChange(entry.copy(isFavorite = it)) }
                    )
                }
            }

            // Pilih Tipe Item (Kartu Identitas dibuat di tab Dompet ID)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(VaultItemType.entries.filter { it != VaultItemType.IDENTITY || entry.itemType == VaultItemType.IDENTITY }) { t ->
                    FilterChip(
                        selected = entry.itemType == t,
                        onClick = { onEntryChange(entry.copy(itemType = t)) },
                        label = { Text(t.label) }
                    )
                }
            }

            val labelTitle = when (entry.itemType) {
                VaultItemType.CARD -> "Nama Kartu / Bank"
                VaultItemType.NOTE -> "Judul Catatan Rahasia"
                VaultItemType.IDENTITY -> "Nama Dokumen (misal: KTP / Paspor)"
                VaultItemType.WIFI -> "Nama Jaringan Wi-Fi (SSID)"
                VaultItemType.LOGIN -> "Nama Layanan"
            }
            OutlinedTextField(
                value = entry.label,
                onValueChange = { onEntryChange(entry.copy(label = it.take(120))) },
                label = { Text(labelTitle) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (entry.itemType != VaultItemType.NOTE && entry.itemType != VaultItemType.WIFI) {
                val userLabel = when (entry.itemType) {
                    VaultItemType.CARD -> "Nomor Kartu"
                    VaultItemType.IDENTITY -> "Nomor Identitas / NIK / NPWP"
                    else -> "Nama Pengguna / Email"
                }
                OutlinedTextField(
                    value = entry.username,
                    onValueChange = { onEntryChange(entry.copy(username = it.take(256))) },
                    label = { Text(userLabel) },
                    singleLine = true,
                    trailingIcon = {
                        if (entry.username.isNotBlank()) {
                            IconButton(onClick = { onCopyField(userLabel, entry.username, entry.itemType == VaultItemType.CARD) }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (entry.itemType != VaultItemType.NOTE && entry.itemType != VaultItemType.IDENTITY) {
                val pwLabel = when (entry.itemType) {
                    VaultItemType.CARD -> "CVV / PIN Kartu"
                    VaultItemType.WIFI -> "Sandi Wi-Fi"
                    else -> "Sandi"
                }
                OutlinedTextField(
                    value = entry.password,
                    onValueChange = { onEntryChange(entry.copy(password = it.take(512))) },
                    label = { Text(pwLabel) },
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
                                IconButton(onClick = { onCopyField(pwLabel, entry.password, true) }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (entry.itemType == VaultItemType.LOGIN || entry.itemType == VaultItemType.WIFI) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                onApplyGeneratedPassword(
                                    generateCustomPassword(length = genLength, includeSymbols = genSymbols)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sandi Acak")
                        }
                        OutlinedButton(
                            onClick = { onApplyGeneratedPassword(generatePassphrase()) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Passphrase")
                        }
                    }

                    TextButton(onClick = { showGeneratorPanel = !showGeneratorPanel }) {
                        Text(if (showGeneratorPanel) "Tutup Opsi Generator" else "Atur Panjang & Simbol Generator")
                    }
                    if (showGeneratorPanel) {
                        VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                            Text("Panjang Sandi Acak", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(16, 20, 24, 32).forEach { len ->
                                    FilterChip(
                                        selected = genLength == len,
                                        onClick = {
                                            genLength = len
                                            onApplyGeneratedPassword(generateCustomPassword(length = len, includeSymbols = genSymbols))
                                        },
                                        label = { Text("$len kar") }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Sertakan Simbol (!@#%)", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = genSymbols,
                                    onCheckedChange = {
                                        genSymbols = it
                                        onApplyGeneratedPassword(generateCustomPassword(length = genLength, includeSymbols = it))
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (entry.itemType == VaultItemType.LOGIN || entry.itemType == VaultItemType.CARD) {
                OutlinedTextField(
                    value = entry.url,
                    onValueChange = { onEntryChange(entry.copy(url = it.take(256))) },
                    label = { Text(if (entry.itemType == VaultItemType.CARD) "Jaringan / Bank (misal: Visa / BCA)" else "URL Situs Web (Opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = entry.notes,
                onValueChange = { onEntryChange(entry.copy(notes = it.take(1500))) },
                label = { Text(if (entry.itemType == VaultItemType.NOTE) "Isi Catatan Rahasia" else "Catatan Tambahan (Opsional)") },
                minLines = if (entry.itemType == VaultItemType.NOTE) 5 else 2,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth()
            )

            // Folder
            Text("Folder", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                availableFolders.forEach { f ->
                    FilterChip(
                        selected = entry.folder.equals(f, ignoreCase = true),
                        onClick = { onEntryChange(entry.copy(folder = f)) },
                        label = { Text(f) }
                    )
                }
            }

            if (entry.itemType == VaultItemType.LOGIN) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                OutlinedTextField(
                    value = entry.totpSeed.orEmpty(),
                    onValueChange = { onEntryChange(entry.copy(totpSeed = it.take(256))) },
                    label = { Text("Kunci 2FA Base32 / otpauth:// (Opsional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onScanQrCamera, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Foto QR 2FA")
                    }
                    OutlinedButton(onClick = onScanQrGallery, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("QR dari Galeri")
                    }
                }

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
            }

            // Riwayat Sandi Lama (jika pernah diganti)
            if (entry.passwordHistory.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Sembunyikan Riwayat Sandi" else "Lihat Riwayat Sandi Lama (${entry.passwordHistory.size})")
                }
                if (showHistory) {
                    VaultCleanCard(modifier = Modifier.fillMaxWidth()) {
                        entry.passwordHistory.forEachIndexed { idx, oldPw ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. •••••••• (${oldPw.length} kar)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                TextButton(onClick = { onCopyField("Sandi lama", oldPw, true) }) {
                                    Text("Salin")
                                }
                            }
                        }
                    }
                }
            }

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
                    enabled = canSave,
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
