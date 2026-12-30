package com.personal.lifeos.vault

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun IdentityWalletTab(
    allEntries: List<Login>,
    onSaveIdentityLogin: (existingIndex: Int?, login: Login, auditOnly: Boolean) -> Unit,
    onDeleteIdentityAt: (Int) -> Unit,
    onCopySensitive: (label: String, value: String) -> Unit,
    onShowMessage: (String) -> Unit,
    onPrepareExternalLauncher: () -> Unit = {},
    prefillVcDraft: PersonalVerifiableCredential? = null,
    onPrefillConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val holderDid = remember { PersonalVcWallet.getOrCreateHolderDid() }

    val identityPairs = remember(allEntries) {
        allEntries.mapIndexedNotNull { index, login ->
            if (login.itemType == VaultItemType.IDENTITY || login.itemType == VaultItemType.CARD) {
                index to PersonalVcWallet.decodeFromJsonOrMigrateLegacy(login)
            } else null
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var cardCategoryFilter by remember { mutableStateOf("ALL") } // ALL, ID, ATM
    var showVcInfoDialog by remember { mutableStateOf(false) }
    var activeDetailPair by remember { mutableStateOf<Pair<Int, PersonalVerifiableCredential>?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingPair by remember { mutableStateOf<Pair<Int?, PersonalVerifiableCredential>?>(null) }
    var showImportVcDialog by remember { mutableStateOf(false) }
    var selectiveDisclosureTarget by remember { mutableStateOf<Pair<Int, PersonalVerifiableCredential>?>(null) }
    val financeSnapshots by VaultOcrBridge.financeWalletsFlow.collectAsState()

    LaunchedEffect(prefillVcDraft) {
        val draft = prefillVcDraft ?: return@LaunchedEffect
        editingPair = null to draft
        showEditorSheet = true
        onPrefillConsumed()
    }

    val filteredCards = remember(identityPairs, searchQuery, cardCategoryFilter) {
        val q = searchQuery.trim().lowercase()
        identityPairs.filter { (_, vc) ->
            val catOk = when (cardCategoryFilter) {
                "ID" -> vc.template != VcCardTemplate.KARTU_ATM
                "ATM" -> vc.template == VcCardTemplate.KARTU_ATM
                else -> true
            }
            val qOk = q.isEmpty() ||
                vc.cardTitle.lowercase().contains(q) ||
                vc.issuerName.lowercase().contains(q) ||
                vc.template.displayName.lowercase().contains(q) ||
                vc.claims.any { it.label.lowercase().contains(q) || it.value.lowercase().contains(q) }
            catOk && qOk
        }
    }

    if (showVcInfoDialog) {
        AlertDialog(
            onDismissRequest = { showVcInfoDialog = false },
            title = { Text("Tentang Dompet Kartu & Identitas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Menyimpan kartu identitas resmi (e-KTP, SIM, Kartu ASN, BPJS/KIS, NPWP, Paspor, Ijazah) sekaligus Kartu Bank/ATM dalam satu dompet terpadu.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "• Kartu Bank/ATM otomatis tersambung 2 arah dengan saldo Pocket Dompet di tab Keuangan.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "• Arsitektur teknis: ${holderDid.securityHardwareLabel}, Holder DID ${holderDid.did.take(28)}…, mendukung Bagikan Seperlunya (Selective Disclosure QR) & lampiran foto fisik terenkripsi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showVcInfoDialog = false }) { Text("Mengerti") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Baris Aksi Minimalis: + Tambah Kartu, Impor QR, & Ikon (i)
        item(key = "vc_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        editingPair = null
                        showEditorSheet = true
                    },
                    modifier = Modifier.weight(1.2f)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tambah Kartu")
                }
                OutlinedButton(
                    onClick = { showImportVcDialog = true },
                    modifier = Modifier.weight(0.9f)
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor QR")
                }
                IconButton(onClick = { showVcInfoDialog = true }) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = "Informasi Dompet Kartu",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Filter Kategori Kartu (Semua · Identitas · Kartu Bank) & Pencarian
        item(key = "vc_filters") {
            val idCount = identityPairs.count { it.second.template != VcCardTemplate.KARTU_ATM }
            val atmCount = identityPairs.count { it.second.template == VcCardTemplate.KARTU_ATM }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = cardCategoryFilter == "ALL",
                    onClick = { cardCategoryFilter = "ALL" },
                    label = { Text("Semua (${identityPairs.size})") }
                )
                FilterChip(
                    selected = cardCategoryFilter == "ID",
                    onClick = { cardCategoryFilter = "ID" },
                    label = { Text("Identitas ($idCount)") }
                )
                FilterChip(
                    selected = cardCategoryFilter == "ATM",
                    onClick = { cardCategoryFilter = "ATM" },
                    label = { Text("Kartu Bank ($atmCount)") }
                )
            }
        }

        if (identityPairs.size > 2) {
            item(key = "vc_search") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cari kartu...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 3. Tumpukan Kartu Visual Minimalis
        if (filteredCards.isEmpty()) {
            item(key = "vc_empty") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Badge,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Belum Ada Kartu Tersimpan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Ketuk 'Tambah Kartu' lalu foto KTP, SIM, Kartu ASN, BPJS, atau Kartu ATM Anda untuk mengisi kolom secara otomatis.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredCards, key = { (idx, vc) -> "${idx}_${vc.id}" }) { pair ->
                val (_, vc) = pair
                val linkedFinance = if (vc.template == VcCardTemplate.KARTU_ATM) {
                    val linkId = vc.claims.firstOrNull { it.key == "linked_wallet_id" }?.value.orEmpty()
                    val bank = vc.claims.firstOrNull { it.key == "nama_bank" }?.value.orEmpty().ifBlank { vc.issuerName }
                    VaultOcrBridge.findFinanceWalletForCard(linkId, bank)
                } else null
                VisualVcIdentityCard(
                    vc = vc,
                    linkedFinance = linkedFinance,
                    dark = dark,
                    onClick = { activeDetailPair = pair }
                )
            }
        }
    }

    // ===== DETAIL KARTU IDENTITAS (ATRIBUT / PENGGUNAAN / BUKTI VC — HAL. 17 & 22) =====
    activeDetailPair?.let { (vaultIdx, vc) ->
        var subTab by remember(vc.id) { mutableIntStateOf(0) } // 0=Data Kartu, 1=Riwayat
        var showTechnicalProofDialog by remember(vc.id) { mutableStateOf(false) }
        val revealedKeys = remember(vc.id) { mutableStateListOf<String>() }
        var showEncryptedPhotoDialog by remember(vc.id) { mutableStateOf(false) }
        val isIntegrityValid = remember(vc) { PersonalVcWallet.verifyCredentialIntegrity(vc) }
        val (validityText, isCardActive) = remember(vc) {
            PersonalVcWallet.evaluateValidityBadge(vc.validUntilIso, vc.status)
        }
        val detailLinkedFinance = if (vc.template == VcCardTemplate.KARTU_ATM) {
            val linkId = vc.claims.firstOrNull { it.key == "linked_wallet_id" }?.value.orEmpty()
            val bank = vc.claims.firstOrNull { it.key == "nama_bank" }?.value.orEmpty().ifBlank { vc.issuerName }
            VaultOcrBridge.findFinanceWalletForCard(linkId, bank)
        } else null

        fun appendAuditAndPersist(action: String, note: String, disclosed: List<String>) {
            val newLog = VcAuditLog(
                timestampMs = System.currentTimeMillis(),
                action = action,
                recipientOrNote = note,
                disclosedLabels = disclosed
            )
            val updatedVc = vc.copy(auditTrail = listOf(newLog) + vc.auditTrail)
            onSaveIdentityLogin(vaultIdx, PersonalVcWallet.toVaultLogin(updatedVc), true)
            activeDetailPair = vaultIdx to updatedVc
        }

        ModalBottomSheet(
            onDismissRequest = { activeDetailPair = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                VisualVcIdentityCard(vc = vc, linkedFinance = detailLinkedFinance, dark = dark, onClick = {})
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isIntegrityValid && isCardActive) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = if (isIntegrityValid && isCardActive) Color(0xFF059669) else Color(0xFFD97706),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = validityText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row {
                        IconButton(onClick = { showTechnicalProofDialog = true }) {
                            Icon(Icons.Outlined.Info, contentDescription = "Bukti Teknis Kartu", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                editingPair = vaultIdx to vc
                                activeDetailPair = null
                                showEditorSheet = true
                            }
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit Kartu", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                VaultOcrBridge.removeCardPreview(context, vc.id)
                                onDeleteIdentityAt(vaultIdx)
                                activeDetailPair = null
                            }
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus Kartu",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("Data Kartu", "Riwayat (${vc.auditTrail.size})").forEachIndexed { idx, title ->
                        SegmentedButton(
                            selected = subTab == idx,
                            onClick = { subTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(idx, 2)
                        ) {
                            Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (subTab) {
                        // TAB 0: DAFTAR ATRIBUT / CLAIM + FOTO TERENKRIPSI + BAGIKAN SEPERLUNYA
                        0 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { selectiveDisclosureTarget = vaultIdx to vc },
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Bagikan Seperlunya")
                                }
                                if (vc.photoJpegBase64.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            appendAuditAndPersist("VIEW_PHOTO", "Lihat Foto Fisik Terenkripsi", listOf("Foto Dokumen"))
                                            showEncryptedPhotoDialog = true
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Foto Fisik")
                                    }
                                }
                            }

                            if (vc.template == VcCardTemplate.KARTU_ATM) {
                                val currentLinkedWallet = vc.claims.firstOrNull { it.key == "linked_wallet_id" }?.value.orEmpty()
                                val bankNameForWallet = vc.claims.firstOrNull { it.key == "nama_bank" }?.value.orEmpty().ifBlank { vc.issuerName.ifBlank { vc.cardTitle } }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Dompet Keuangan Terhubung",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (detailLinkedFinance != null) {
                                                Text(
                                                    text = "${detailLinkedFinance.name} · ${VaultOcrBridge.formatRupiahCompact(detailLinkedFinance.balance, detailLinkedFinance.hideBalances)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            financeSnapshots.forEach { snap ->
                                                val wId = snap.id
                                                val wName = snap.name
                                                val selected = currentLinkedWallet.equals(wId, ignoreCase = true) ||
                                                    (currentLinkedWallet.isBlank() && detailLinkedFinance?.id == wId)
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = {
                                                        val newWalletId = if (currentLinkedWallet.equals(wId, ignoreCase = true)) "" else wId
                                                        val newClaims = vc.claims.filterNot { it.key == "linked_wallet_id" } +
                                                            if (newWalletId.isNotBlank()) listOf(VcClaim("linked_wallet_id", "Dompet Keuangan", newWalletId, false)) else emptyList()
                                                        val updatedVc = PersonalVcWallet.signCredential(vc.copy(claims = newClaims))
                                                        val numVal = updatedVc.claims.firstOrNull { it.key == "no_kartu" }?.value.orEmpty()
                                                        val bankVal = updatedVc.claims.firstOrNull { it.key == "nama_bank" }?.value.orEmpty().ifBlank { updatedVc.issuerName }
                                                        val netVal = updatedVc.claims.firstOrNull { it.key == "jaringan" }?.value.orEmpty().ifBlank { "Debit" }
                                                        val expVal = updatedVc.claims.firstOrNull { it.key == "berlaku" }?.value.orEmpty()
                                                        val holderVal = updatedVc.claims.firstOrNull { it.key == "nama_pemegang" }?.value.orEmpty()
                                                        VaultOcrBridge.syncCardPreview(
                                                            context,
                                                            WalletCardPreview(
                                                                cardId = updatedVc.id,
                                                                bankName = bankVal,
                                                                linkedWalletId = newWalletId,
                                                                maskedNumber = PersonalVcWallet.maskIdentifier(numVal.filter(Char::isDigit)),
                                                                network = netVal,
                                                                expiry = expVal,
                                                                holderName = holderVal,
                                                                accentHex = updatedVc.template.accentHexLight
                                                            )
                                                        )
                                                        onSaveIdentityLogin(vaultIdx, PersonalVcWallet.toVaultLogin(updatedVc), false)
                                                        activeDetailPair = vaultIdx to updatedVc
                                                        onShowMessage(if (newWalletId.isNotBlank()) "Terhubung ke dompet $wName." else "Tautan dompet dilepas.")
                                                    },
                                                    label = { Text(wName, style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                            if (detailLinkedFinance == null && VaultOcrBridge.createFinanceWalletFromVault != null) {
                                                FilterChip(
                                                    selected = false,
                                                    onClick = {
                                                        VaultOcrBridge.createFinanceWalletFromVault?.invoke(bankNameForWallet, "BANK")
                                                        onShowMessage("Dompet '$bankNameForWallet' dibuat di tab Keuangan.")
                                                    },
                                                    label = { Text("+ Buat Dompet $bankNameForWallet", style = MaterialTheme.typography.labelSmall) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            vc.claims.filterNot { it.key == "linked_wallet_id" }.forEach { claim ->
                                val isRevealed = !claim.sensitive || claim.key in revealedKeys
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = claim.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = if (isRevealed) claim.value.ifBlank { "-" } else PersonalVcWallet.maskIdentifier(claim.value),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        Row {
                                            if (claim.sensitive) {
                                                IconButton(
                                                    onClick = {
                                                        if (claim.key in revealedKeys) revealedKeys.remove(claim.key)
                                                        else revealedKeys.add(claim.key)
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = if (isRevealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = "Tampilkan/Sembunyikan",
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    onCopySensitive(claim.label, claim.value)
                                                    appendAuditAndPersist("COPY_CLAIM", "Salin atribut ke clipboard", listOf(claim.label))
                                                }
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // TAB 1: RIWAYAT PENGGUNAAN LOKAL (AUDIT TRAIL — HAL. 15 & 17)
                        1 -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Catatan penggunaan ini 100% hanya tersimpan terenkripsi di ponsel ini.",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            if (vc.auditTrail.isEmpty()) {
                                Text(
                                    text = "Belum ada riwayat penggunaan pada kartu ini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 16.dp)
                                )
                            } else {
                                vc.auditTrail.forEach { log ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = log.recipientOrNote.ifBlank { log.action },
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = PersonalVcWallet.formatAuditTimestamp(log.timestampMs),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (log.disclosedLabels.isNotEmpty()) {
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = "Atribut dibuka: ${log.disclosedLabels.joinToString(", ")}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // TAB 2: BUKTI KRIPTOGRAFI W3C VC JSON (HAL. 22)
                        else -> {
                            val prettyJson = remember(vc) {
                                runCatching { org.json.JSONObject(PersonalVcWallet.encodeToJson(vc.copy(photoJpegBase64 = if (vc.photoJpegBase64.isNotBlank()) "<ENCRYPTED_JPEG_${vc.photoJpegBase64.length}_CHARS>" else ""))).toString(2) }
                                    .getOrDefault("{}")
                            }
                            Text(
                                text = "Standar W3C Verifiable Credential v2 + SD-JWT Digest · Cryptosuite: ${vc.cryptosuite}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedButton(
                                onClick = {
                                    onCopySensitive("W3C VC JSON", PersonalVcWallet.encodeToJson(vc))
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Salin Dokumen W3C VC JSON")
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = prettyJson,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        if (showTechnicalProofDialog) {
            val prettyJson = remember(vc) {
                runCatching {
                    org.json.JSONObject(
                        PersonalVcWallet.encodeToJson(
                            vc.copy(photoJpegBase64 = if (vc.photoJpegBase64.isNotBlank()) "<FOTO_TERENKRIPSI>" else "")
                        )
                    ).toString(2)
                }.getOrDefault("{}")
            }
            AlertDialog(
                onDismissRequest = { showTechnicalProofDialog = false },
                title = { Text("Detail Kriptografi & Bukti VC") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Status Tanda Tangan: ${if (isIntegrityValid) "Valid (Tamper-Verified)" else "Perlu diperbarui"} · Suite: ${vc.cryptosuite}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = prettyJson,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onCopySensitive("VC JSON", PersonalVcWallet.encodeToJson(vc))
                            showTechnicalProofDialog = false
                        }
                    ) { Text("Salin JSON") }
                },
                dismissButton = {
                    TextButton(onClick = { showTechnicalProofDialog = false }) { Text("Tutup") }
                }
            )
        }

        if (showEncryptedPhotoDialog) {
            val bmp = remember(vc.photoJpegBase64) { PersonalVcWallet.decodePhotoBitmap(vc.photoJpegBase64) }
            AlertDialog(
                onDismissRequest = { showEncryptedPhotoDialog = false },
                title = { Text("Foto Fisik Terenkripsi (${vc.cardTitle})") },
                text = {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Foto Fisik Kartu",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Text("Gagal mendekode gambar kartu.")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showEncryptedPhotoDialog = false }) { Text("Tutup") }
                }
            )
        }
    }

    // ===== SELECTIVE DISCLOSURE ("BAGIKAN SEPERLUNYA" — HAL. 18 & 22) =====
    selectiveDisclosureTarget?.let { (vaultIdx, vc) ->
        val selectedKeys = remember(vc.id) {
            mutableStateListOf<String>().apply {
                vc.claims.filter { !it.sensitive && it.value.isNotBlank() }.forEach { add(it.key) }
                if (isEmpty()) vc.claims.firstOrNull()?.key?.let { add(it) }
            }
        }
        var purposeNote by remember(vc.id) { mutableStateOf("") }
        var generatedVpJson by remember(vc.id) { mutableStateOf<String?>(null) }

        ModalBottomSheet(
            onDismissRequest = { selectiveDisclosureTarget = null },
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
                    text = "Bagikan Seperlunya",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Centang hanya data yang diperlukan. Data lain tetap disembunyikan dan tidak ikut dibagikan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (generatedVpJson == null) {
                    OutlinedTextField(
                        value = purposeNote,
                        onValueChange = { purposeNote = it },
                        label = { Text("Penerima / Keperluan (opsional, misal: Resepsionis Gedung)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    vc.claims.filter { it.value.isNotBlank() }.forEach { claim ->
                        val checked = claim.key in selectedKeys
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedKeys.remove(claim.key) else selectedKeys.add(claim.key)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (it) {
                                            if (claim.key !in selectedKeys) selectedKeys.add(claim.key)
                                        } else {
                                            selectedKeys.remove(claim.key)
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(claim.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (checked) claim.value else "Disembunyikan",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        enabled = selectedKeys.isNotEmpty(),
                        onClick = {
                            val vp = PersonalVcWallet.buildSelectivePresentationJson(
                                vc = vc,
                                selectedKeys = selectedKeys.toSet(),
                                verifierOrPurpose = purposeNote.trim()
                            )
                            val disclosedLabels = vc.claims.filter { it.key in selectedKeys }.map { it.label }
                            val log = VcAuditLog(
                                timestampMs = System.currentTimeMillis(),
                                action = "SELECTIVE_VP",
                                recipientOrNote = purposeNote.trim().ifBlank { "Presentasi Selective Disclosure" },
                                disclosedLabels = disclosedLabels
                            )
                            val updatedVc = vc.copy(auditTrail = listOf(log) + vc.auditTrail)
                            onSaveIdentityLogin(vaultIdx, PersonalVcWallet.toVaultLogin(updatedVc), true)
                            activeDetailPair = vaultIdx to updatedVc
                            generatedVpJson = vp
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tampilkan Kartu & QR Verifiable Presentation")
                    }
                } else {
                    val vpText = generatedVpJson.orEmpty()
                    val qrBmp = remember(vpText) { PersonalVcWallet.generateQrBitmap(vpText, 620) }
                    val disclosedClaims = remember(vc, selectedKeys) {
                        vc.claims.filter { it.key in selectedKeys }
                    }
                    val hiddenCount = vc.claims.count { it.value.isNotBlank() } - disclosedClaims.size

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(vc.cardTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (qrBmp != null) {
                                Image(
                                    bitmap = qrBmp.asImageBitmap(),
                                    contentDescription = "QR Verifiable Presentation",
                                    modifier = Modifier
                                        .size(210.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White)
                                        .padding(8.dp)
                                )
                            }
                            disclosedClaims.forEach { c ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(c.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(c.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Text(
                                text = "$hiddenCount atribut lain di kartu ini dikunci & tidak ikut keluar.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val summary = disclosedClaims.joinToString("\n") { "${it.label}: ${it.value}" }
                                onCopySensitive("Data Identitas Terpilih", summary)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Salin Teks")
                        }
                        Button(
                            onClick = { selectiveDisclosureTarget = null },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Selesai")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ===== EDITOR TAMBAH / UBAH KARTU IDENTITAS & ATM + SCAN OCR + FOTO TERENKRIPSI =====
    if (showEditorSheet) {
        val existingIdx = editingPair?.first
        val exVc = editingPair?.second
        val isNewCard = existingIdx == null
        val editorScope = rememberCoroutineScope()
        var selectedTemplate by remember(exVc) { mutableStateOf(exVc?.template ?: VcCardTemplate.KTP) }
        var cardTitle by remember(exVc) { mutableStateOf(exVc?.cardTitle ?: VcCardTemplate.KTP.displayName) }
        var issuerName by remember(exVc) { mutableStateOf(exVc?.issuerName ?: VcCardTemplate.KTP.defaultIssuer) }
        var validUntilIso by remember(exVc) { mutableStateOf(exVc?.validUntilIso ?: "") }
        var photoB64 by remember(exVc) { mutableStateOf(exVc?.photoJpegBase64 ?: "") }
        var isScanningOcr by remember { mutableStateOf(false) }
        var pendingOcrCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }
        var linkedWalletId by remember(exVc) {
            mutableStateOf(exVc?.claims?.firstOrNull { it.key == "linked_wallet_id" }?.value.orEmpty())
        }

        // PENTING: Hanya di-key pada exVc (BUKAN selectedTemplate!) agar saat OCR selesai & mengubah
        // selectedTemplate, nilai kolom yang baru diisi AI TIDAK ter-reset ulang menjadi kosong!
        val editableClaims = remember(exVc) {
            mutableStateListOf<VcClaim>().apply {
                if (exVc != null) {
                    val existingMap = exVc.claims.associateBy { it.key }
                    exVc.template.defaultClaims.forEach { (k, lbl, sens) ->
                        if (k != "linked_wallet_id") {
                            val prev = existingMap[k]
                            add(VcClaim(key = k, label = lbl, value = prev?.value.orEmpty(), sensitive = prev?.sensitive ?: sens))
                        }
                    }
                    exVc.claims.forEach { c ->
                        if (c.key != "linked_wallet_id" && none { it.key == c.key }) add(c)
                    }
                } else {
                    selectedTemplate.defaultClaims.forEach { (k, lbl, sens) ->
                        if (k != "linked_wallet_id") {
                            add(VcClaim(key = k, label = lbl, value = "", sensitive = sens))
                        }
                    }
                }
            }
        }

        fun resetClaimsForTemplate(tpl: VcCardTemplate) {
            val prevValues = editableClaims.associate { it.key to it.value }
            editableClaims.clear()
            tpl.defaultClaims.forEach { (k, lbl, sens) ->
                if (k != "linked_wallet_id") {
                    editableClaims.add(VcClaim(key = k, label = lbl, value = prevValues[k].orEmpty(), sensitive = sens))
                }
            }
        }

        fun applyOcrScannedUri(uri: android.net.Uri) {
            val scanner = VaultOcrBridge.scanCardImage
            if (scanner == null) {
                onShowMessage("Mesin Scan AI belum tersedia.")
                return
            }
            isScanningOcr = true
            editorScope.launch {
                val res = runCatching {
                    scanner(context, uri, selectedTemplate.code)
                }.getOrNull()
                isScanningOcr = false
                if (res != null) {
                    val detectedTpl = VcCardTemplate.fromCode(res.templateCode)
                    selectedTemplate = detectedTpl
                    if (res.cardTitle.isNotBlank()) cardTitle = res.cardTitle
                    if (res.issuerName.isNotBlank()) issuerName = res.issuerName
                    if (res.validUntilIso.isNotBlank()) validUntilIso = res.validUntilIso
                    if (res.photoBase64.isNotBlank()) photoB64 = res.photoBase64

                    val scannedMap = res.claims.associate { (k, v) -> k.lowercase() to v }
                    editableClaims.clear()
                    detectedTpl.defaultClaims.forEach { (k, lbl, sens) ->
                        if (k != "linked_wallet_id") {
                            editableClaims.add(VcClaim(key = k, label = lbl, value = scannedMap[k.lowercase()].orEmpty(), sensitive = sens))
                        }
                    }
                    res.claims.forEach { (k, v) ->
                        val lk = k.lowercase()
                        if (lk != "linked_wallet_id" && editableClaims.none { it.key.equals(lk, ignoreCase = true) } && v.isNotBlank()) {
                            editableClaims.add(
                                VcClaim(
                                    key = lk,
                                    label = lk.replace('_', ' ').replaceFirstChar { it.uppercase() },
                                    value = v,
                                    sensitive = lk in setOf("nik", "nip", "no_kartu", "cvv", "pin", "alamat")
                                )
                            )
                        }
                    }
                    val filledCount = editableClaims.count { it.value.isNotBlank() }
                    onShowMessage("AI mengisi $filledCount kolom otomatis (${res.engineLabel}) + foto dienkripsi.")
                } else {
                    onShowMessage("Gagal menganalisis foto kartu. Pastikan OpenRouter API Key aktif atau pencahayaan jelas.")
                }
            }
        }

        val ocrCameraLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicture()
        ) { ok ->
            val uStr = pendingOcrCameraUriStr
            if (ok && !uStr.isNullOrBlank()) {
                applyOcrScannedUri(android.net.Uri.parse(uStr))
            }
        }

        val ocrGalleryLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) applyOcrScannedUri(uri)
        }

        val cameraPhotoLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicturePreview()
        ) { bmp ->
            if (bmp != null) {
                photoB64 = PersonalVcWallet.compressBitmapToBase64(bmp)
                onShowMessage("Foto kartu dienkripsi ke memori brankas.")
            }
        }

        val galleryPhotoLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) {
                val encoded = PersonalVcWallet.compressDocumentPhotoToBase64(context, uri)
                if (!encoded.isNullOrBlank()) {
                    photoB64 = encoded
                    onShowMessage("Foto dokumen berhasil dilampirkan secara terenkripsi.")
                }
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showEditorSheet = false },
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
                    text = if (isNewCard) "Tambah Kartu Identitas / ATM" else "Edit Kartu Identitas / ATM",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                // Fitur Scan Kartu (OCR Offline + Foto Terenkripsi) & Tap NFC langsung di editor manual!
                if (VaultOcrBridge.scanCardImage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (isScanningOcr) "AI sedang memindai & mengisi seluruh kolom kartu..." else "Isi Otomatis via Scan AI (Foto/Galeri) / Tap NFC",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (isScanningOcr) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    enabled = !isScanningOcr,
                                    onClick = {
                                        onPrepareExternalLauncher()
                                        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                                        val file = File(dir, "vault_ocr_${System.currentTimeMillis()}.jpg")
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                        pendingOcrCameraUriStr = uri.toString()
                                        ocrCameraLauncher.launch(uri)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Scan Kamera", maxLines = 1)
                                }
                                OutlinedButton(
                                    enabled = !isScanningOcr,
                                    onClick = {
                                        onPrepareExternalLauncher()
                                        ocrGalleryLauncher.launch("image/*")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Scan Galeri", maxLines = 1)
                                }
                                if (VaultOcrBridge.openNfcReader != null) {
                                    OutlinedButton(
                                        enabled = !isScanningOcr,
                                        onClick = { VaultOcrBridge.openNfcReader?.invoke(context) },
                                        modifier = Modifier.weight(0.85f)
                                    ) {
                                        Text("Tap NFC", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                if (isNewCard) {
                    Text("Pilih Jenis Kartu", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VcCardTemplate.entries.forEach { tpl ->
                            FilterChip(
                                selected = selectedTemplate == tpl,
                                onClick = {
                                    selectedTemplate = tpl
                                    cardTitle = tpl.displayName
                                    issuerName = tpl.defaultIssuer
                                    resetClaimsForTemplate(tpl)
                                },
                                label = { Text(tpl.code.replace('_', ' ')) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = cardTitle,
                    onValueChange = { cardTitle = it },
                    label = { Text("Judul Kartu Identitas") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = issuerName,
                        onValueChange = { issuerName = it },
                        label = { Text("Instansi Penerbit") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = validUntilIso,
                        onValueChange = { validUntilIso = it.take(10) },
                        label = { Text("Berlaku s/d (YYYY-MM-DD)") },
                        placeholder = { Text("Seumur Hidup") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()
                if (selectedTemplate == VcCardTemplate.KARTU_ATM) {
                    Text(
                        text = "Tautkan Manual ke Dompet di Tab Keuangan (Opsional)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val financeWallets = remember { VaultOcrBridge.availableFinanceWallets }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        financeWallets.forEach { (wId, wName) ->
                            val isChosen = linkedWalletId.equals(wId, ignoreCase = true)
                            FilterChip(
                                selected = isChosen,
                                onClick = { linkedWalletId = if (isChosen) "" else wId },
                                label = { Text(wName, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    HorizontalDivider()
                }
                Text("Atribut / Claim Identitas", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                editableClaims.forEachIndexed { idx, claim ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = claim.value,
                            onValueChange = { newVal ->
                                editableClaims[idx] = claim.copy(value = newVal)
                            },
                            label = { Text(if (claim.sensitive) "${claim.label} (Tersamar)" else claim.label) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = claim.sensitive,
                            onCheckedChange = { sens ->
                                editableClaims[idx] = claim.copy(sensitive = sens)
                            }
                        )
                    }
                }

                // Tambah atribut kustom bebas
                var newAttrLabel by remember { mutableStateOf("") }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = newAttrLabel,
                        onValueChange = { newAttrLabel = it },
                        label = { Text("+ Nama Atribut Tambahan") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = newAttrLabel.isNotBlank(),
                        onClick = {
                            val lbl = newAttrLabel.trim()
                            val key = lbl.lowercase().replace(Regex("[^a-z0-9]+"), "_")
                            editableClaims.add(VcClaim(key = key, label = lbl, value = "", sensitive = false))
                            newAttrLabel = ""
                        }
                    ) { Text("Tambah") }
                }

                HorizontalDivider()
                Text(
                    text = "Lampiran Foto Fisik Dokumen (Terenkripsi AES-256-GCM, Tidak Masuk Galeri)",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            onPrepareExternalLauncher()
                            cameraPhotoLauncher.launch(null)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Kamera")
                    }
                    OutlinedButton(
                        onClick = {
                            onPrepareExternalLauncher()
                            galleryPhotoLauncher.launch("image/*")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (photoB64.isNotBlank()) "Ganti Foto" else "Pilih Foto")
                    }
                    if (photoB64.isNotBlank()) {
                        TextButton(onClick = { photoB64 = "" }) {
                            Text("Hapus", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                Button(
                    enabled = cardTitle.isNotBlank() && editableClaims.any { it.value.isNotBlank() },
                    onClick = {
                        val nonBlankClaims = editableClaims.filter { it.value.isNotBlank() }.toMutableList()
                        if (selectedTemplate == VcCardTemplate.KARTU_ATM && linkedWalletId.isNotBlank()) {
                            nonBlankClaims.removeAll { it.key == "linked_wallet_id" }
                            nonBlankClaims.add(VcClaim("linked_wallet_id", "Tautan Dompet Keuangan", linkedWalletId, sensitive = false))
                        }
                        val audit = if (exVc == null) {
                            listOf(
                                VcAuditLog(
                                    timestampMs = System.currentTimeMillis(),
                                    action = "CREATED",
                                    recipientOrNote = "Kartu diterbitkan & ditandatangani di dompet pribadi",
                                    disclosedLabels = emptyList()
                                )
                            )
                        } else exVc.auditTrail

                        val unsigned = PersonalVerifiableCredential(
                            id = exVc?.id ?: "urn:uuid:${java.util.UUID.randomUUID()}",
                            template = selectedTemplate,
                            cardTitle = cardTitle.trim(),
                            issuerName = issuerName.trim().ifBlank { selectedTemplate.defaultIssuer },
                            issuerDid = holderDid.did,
                            holderDid = holderDid.did,
                            validFromIso = exVc?.validFromIso ?: LocalDate.now().toString(),
                            validUntilIso = validUntilIso.trim(),
                            claims = nonBlankClaims,
                            photoJpegBase64 = photoB64,
                            auditTrail = audit
                        )
                        val signed = PersonalVcWallet.signCredential(unsigned)
                        if (signed.template == VcCardTemplate.KARTU_ATM) {
                            val numVal = signed.claims.firstOrNull { it.key == "no_kartu" }?.value.orEmpty()
                            val bankVal = signed.claims.firstOrNull { it.key == "nama_bank" }?.value.orEmpty().ifBlank { signed.issuerName }
                            val netVal = signed.claims.firstOrNull { it.key == "jaringan" }?.value.orEmpty().ifBlank { "Debit" }
                            val expVal = signed.claims.firstOrNull { it.key == "berlaku" }?.value.orEmpty()
                            val holderVal = signed.claims.firstOrNull { it.key == "nama_pemegang" }?.value.orEmpty()
                            val walletLink = signed.claims.firstOrNull { it.key == "linked_wallet_id" }?.value.orEmpty()
                            VaultOcrBridge.syncCardPreview(
                                context,
                                WalletCardPreview(
                                    cardId = signed.id,
                                    bankName = bankVal,
                                    linkedWalletId = walletLink,
                                    maskedNumber = PersonalVcWallet.maskIdentifier(numVal.filter(Char::isDigit)),
                                    network = netVal,
                                    expiry = expVal,
                                    holderName = holderVal,
                                    accentHex = signed.template.accentHexLight
                                )
                            )
                        }
                        onSaveIdentityLogin(existingIdx, PersonalVcWallet.toVaultLogin(signed), false)
                        showEditorSheet = false
                        onShowMessage("Kartu '${signed.cardTitle}' ditandatangani StrongBox/TEE & disimpan.")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tandatangani & Simpan ke Dompet ID")
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        if (showTechnicalProofDialog) {
            val prettyJson = remember(vc) {
                runCatching {
                    org.json.JSONObject(
                        PersonalVcWallet.encodeToJson(
                            vc.copy(photoJpegBase64 = if (vc.photoJpegBase64.isNotBlank()) "<FOTO_TERENKRIPSI>" else "")
                        )
                    ).toString(2)
                }.getOrDefault("{}")
            }
            AlertDialog(
                onDismissRequest = { showTechnicalProofDialog = false },
                title = { Text("Detail Kriptografi & Bukti VC") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Status Tanda Tangan: ${if (isIntegrityValid) "Valid (Tamper-Verified)" else "Perlu diperbarui"} · Suite: ${vc.cryptosuite}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = prettyJson,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onCopySensitive("VC JSON", PersonalVcWallet.encodeToJson(vc))
                            showTechnicalProofDialog = false
                        }
                    ) { Text("Salin JSON") }
                },
                dismissButton = {
                    TextButton(onClick = { showTechnicalProofDialog = false }) { Text("Tutup") }
                }
            )
        }
    }

    // ===== DIALOG IMPOR QR / W3C VERIFIABLE CREDENTIAL JSON =====
    if (showImportVcDialog) {
        var rawVcText by remember { mutableStateOf("") }

        val qrImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    val decoded = TotpQrDecoder.decodeQrTextFromBitmap(bmp)
                    bmp.recycle()
                    if (!decoded.isNullOrBlank()) {
                        rawVcText = decoded
                    } else {
                        onShowMessage("QR VC tidak terbaca dari gambar.")
                    }
                }
            }
        }

        val qrCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) {
                val decoded = TotpQrDecoder.decodeQrTextFromBitmap(bmp)
                if (!decoded.isNullOrBlank()) {
                    rawVcText = decoded
                } else {
                    onShowMessage("QR VC belum terbaca. Coba dari gambar jelas atau tempel JSON.")
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showImportVcDialog = false },
            title = { Text("Impor Verifiable Credential (QR / JSON)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mendukung format standar W3C Verifiable Credential JSON (seperti contoh KartuPegawaiASN pada ekosistem VC).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onPrepareExternalLauncher()
                                qrCameraLauncher.launch(null)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pindai Kamera")
                        }
                        OutlinedButton(
                            onClick = {
                                onPrepareExternalLauncher()
                                qrImagePicker.launch("image/*")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Gambar QR")
                        }
                    }
                    OutlinedTextField(
                        value = rawVcText,
                        onValueChange = { rawVcText = it },
                        label = { Text("Atau Tempel W3C VC JSON di Sini") },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = rawVcText.isNotBlank(),
                    onClick = {
                        runCatching {
                            val parsed = PersonalVcWallet.parseStandardOrInternalVcJson(rawVcText)
                            val signed = if (parsed.proofValueB64.isNotBlank()) parsed else PersonalVcWallet.signCredential(parsed)
                            onSaveIdentityLogin(null, PersonalVcWallet.toVaultLogin(signed), false)
                            showImportVcDialog = false
                            onShowMessage("Verifiable Credential '${signed.cardTitle}' berhasil diimpor.")
                        }.onFailure { err ->
                            onShowMessage("Format JSON VC tidak valid: ${err.message}")
                        }
                    }
                ) { Text("Impor ke Dompet ID") }
            },
            dismissButton = {
                TextButton(onClick = { showImportVcDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun VisualVcIdentityCard(
    vc: PersonalVerifiableCredential,
    linkedFinance: FinanceWalletSnapshot? = null,
    dark: Boolean,
    onClick: () -> Unit
) {
    val bgColor = Color(if (dark) vc.template.accentHexDark else vc.template.accentHexLight)
    val visibleClaimsCount = vc.claims.count { it.key != "linked_wallet_id" && it.value.isNotBlank() }
    val primaryNumber = vc.claims.firstOrNull { it.key != "linked_wallet_id" && it.sensitive && it.value.isNotBlank() }
    val holderName = vc.claims.firstOrNull {
        it.key.contains("nama", ignoreCase = true) && it.value.isNotBlank()
    }?.value ?: vc.claims.firstOrNull { it.key != "linked_wallet_id" && !it.sensitive && it.value.isNotBlank() }?.value.orEmpty()
    val (validityLabel, _) = PersonalVcWallet.evaluateValidityBadge(vc.validUntilIso, vc.status)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = vc.issuerName.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = vc.cardTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (linkedFinance != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = "${linkedFinance.name} · ${VaultOcrBridge.formatRupiahCompact(linkedFinance.balance, linkedFinance.hideBalances)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (primaryNumber != null) {
                Text(
                    text = primaryNumber.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
                Text(
                    text = PersonalVcWallet.maskIdentifier(primaryNumber.value),
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (holderName.isNotBlank()) {
                        Text(
                            text = holderName.uppercase(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "$visibleClaimsCount data${if (vc.photoJpegBase64.isNotBlank()) " · Foto Tersimpan" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                Text(
                    text = validityLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.9f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
