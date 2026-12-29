package com.personal.lifeos.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.personal.lifeos.ai.ScanDocMode
import com.personal.lifeos.ai.ScannedReceiptItem
import com.personal.lifeos.ai.SmartScanResult
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.AiUiState
import com.personal.lifeos.ui.util.Formatters
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartScannerSheet(
    aiState: AiUiState,
    wallets: List<WalletEntity>,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSelectScanMode: (ScanDocMode) -> Unit,
    onAnalyzeUri: (Uri, ScanDocMode) -> Unit,
    onRetryWithCloudVision: () -> Unit,
    onSaveReceipt: (
        merchant: String,
        totalAmount: Long,
        walletId: String,
        categoryId: String,
        note: String,
        items: List<ScannedReceiptItem>,
        sendToPendingQueue: Boolean
    ) -> Unit,
    onSaveHuaweiWorkout: (SmartScanResult.HuaweiWorkout) -> Unit,
    onSaveHuaweiDashboard: (SmartScanResult.HuaweiDashboard) -> Unit = {},
    onSaveIdCardToVault: (
        templateCode: String,
        cardTitle: String,
        issuerName: String,
        validUntilIso: String,
        claims: List<Pair<String, String>>,
        photoCachePath: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    onSaveBankCardToVault: (
        bankName: String,
        cardNetwork: String,
        cardNumber: String,
        expiryMmYy: String,
        holderName: String,
        createFinanceWallet: Boolean
    ) -> Unit = { _, _, _, _, _, _ -> }
) {
    val context = LocalContext.current
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val activeMode = aiState.selectedScanMode

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onAnalyzeUri(uri, activeMode)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) onAnalyzeUri(uri, activeMode)
    }

    fun launchCamera() {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "scan_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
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
            Text(
                text = "Hybrid AI OCR Scanner",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // Pemilih 3 Mode Dokumen
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ScanDocMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeMode == mode,
                        onClick = { onSelectScanMode(mode) },
                        leadingIcon = {
                            Icon(
                                imageVector = when (mode) {
                                    ScanDocMode.AUTO_RECEIPT_HEALTH -> Icons.Outlined.ReceiptLong
                                    ScanDocMode.ID_CARD -> Icons.Outlined.Badge
                                    ScanDocMode.BANK_CARD -> Icons.Outlined.CreditCard
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(mode.label) }
                    )
                }
            }

            if (aiState.isScanningImage) {
                Text(
                    text = aiState.scanStatusLabel.ifBlank { "Menganalisis gambar..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(20.dp))
                return@Column
            }

            if (aiState.scanError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = aiState.scanError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            when (val res = aiState.pendingScanResult) {
                null -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (activeMode == ScanDocMode.AUTO_RECEIPT_HEALTH) Icons.Outlined.AutoAwesome else Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when (activeMode) {
                                        ScanDocMode.AUTO_RECEIPT_HEALTH -> "Jalur OpenRouter Vision"
                                        ScanDocMode.ID_CARD -> "Mode Privat: ML Kit 100% Offline di HP"
                                        ScanDocMode.BANK_CARD -> "Mode Privat: ML Kit 100% Offline di HP"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = when (activeMode) {
                                    ScanDocMode.AUTO_RECEIPT_HEALTH ->
                                        "Pindai struk belanja (pecah per item), resi QRIS/bank (masuk Antrean Konfirmasi), atau screenshot Huawei Health."
                                    ScanDocMode.ID_CARD ->
                                        "Pindai KTP, Kartu ASN, SIM, BPJS/KIS, NPWP, atau Paspor. Teks dibaca 100% offline di HP lalu langsung siap ditandatangani ke Vault → Dompet ID + foto terenkripsi AES-256-GCM."
                                    ScanDocMode.BANK_CARD ->
                                        "Pindai sisi depan Kartu ATM / Debit / Kredit secara offline di HP (Luhn Check). CVV/PIN tidak dipindai demi keamanan. Simpan ke Vault → Brankas Kartu + opsi buat Kantong Dompet."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = ::launchCamera, modifier = Modifier.weight(1f)) {
                            Text("Ambil Foto")
                        }
                        OutlinedButton(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pilih Galeri")
                        }
                    }
                    if (activeMode == ScanDocMode.AUTO_RECEIPT_HEALTH) {
                        Text(
                            text = "Tips: Anda juga bisa klik 'Bagikan / Share' langsung dari Huawei Health, myBCA, atau BRImo → pilih Life OS.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // ===== 1. HASIL SCAN STRUK / RESI QRIS =====
                is SmartScanResult.Receipt -> {
                    var description by remember(res) { mutableStateOf(res.merchant) }
                    var totalDigits by remember(res) { mutableStateOf(res.totalAmount.toString()) }
                    var selectedWalletId by remember(res) {
                        val matched = wallets.firstOrNull { it.id == res.walletId }?.id
                            ?: wallets.firstOrNull()?.id ?: "cash"
                        mutableStateOf(matched)
                    }
                    val expenseCats = remember(categories) {
                        categories.filter {
                            it.type == TxType.EXPENSE && it.id !in FinanceCategoryCatalog.REMOVED_EXPENSE_IDS
                        }
                    }
                    var selectedCatId by remember(res) {
                        val norm = FinanceCategoryCatalog.normalizeCategoryId(res.categoryId)
                        val matched = expenseCats.firstOrNull { it.id == norm }?.id
                            ?: expenseCats.firstOrNull()?.id ?: "cat_food"
                        mutableStateOf(matched)
                    }

                    Text("Hasil Scan Struk / Resi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Keterangan Pembelian (bukan nama bank)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val parsedTotal = totalDigits.toLongOrNull() ?: 0L
                    OutlinedTextField(
                        value = totalDigits,
                        onValueChange = { totalDigits = it.filter { c -> c.isDigit() }.take(13) },
                        label = { Text("Total Nominal (Rp)") },
                        supportingText = { Text(Formatters.rupiah(parsedTotal)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (res.items.isNotEmpty()) {
                        Text(
                            text = "Rincian Per Item (${res.items.size} barang)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CleanCard(modifier = Modifier.fillMaxWidth()) {
                            res.items.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${item.name} (${item.quantity}x)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = Formatters.rupiah(item.subtotal),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                                if (idx < res.items.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }

                    Text("Sumber Dompet", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        wallets.forEach { w ->
                            FilterChip(
                                selected = selectedWalletId == w.id,
                                onClick = { selectedWalletId = w.id },
                                label = { Text(w.name) }
                            )
                        }
                    }

                    Text("Kategori", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        expenseCats.forEach { c ->
                            FilterChip(
                                selected = selectedCatId == c.id,
                                onClick = { selectedCatId = c.id },
                                label = { Text(c.name) }
                            )
                        }
                    }

                    Button(
                        enabled = parsedTotal > 0L,
                        onClick = {
                            onSaveReceipt(description, parsedTotal, selectedWalletId, selectedCatId, res.note, res.items, true)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Masuk Antrean Konfirmasi Keuangan")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Batal") }
                        OutlinedButton(
                            enabled = parsedTotal > 0L,
                            onClick = {
                                onSaveReceipt(description, parsedTotal, selectedWalletId, selectedCatId, res.note, res.items, false)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.4f)
                        ) {
                            Text("Catat Langsung ke Mutasi")
                        }
                    }
                }

                // ===== 2. HASIL SCAN ID CARD (KTP / ASN / SIM / BPJS / NPWP / PASPOR) =====
                is SmartScanResult.IdentityCard -> {
                    var selectedTpl by remember(res) { mutableStateOf(res.templateCode) }
                    var cardTitle by remember(res) { mutableStateOf(res.cardTitle) }
                    var issuerName by remember(res) { mutableStateOf(res.issuerName) }
                    var validUntilIso by remember(res) { mutableStateOf(res.validUntilIso) }
                    val editableClaims = remember(res) {
                        mutableStateListOf<Pair<String, String>>().apply {
                            addAll(res.claims)
                            if (isEmpty()) add("id_number" to "")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Hasil Scan ID Card", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = res.ocrEngineLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (aiState.canRetryWithCloudVision) {
                        OutlinedButton(
                            onClick = onRetryWithCloudVision,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Foto buram? Baca ulang pakai OpenRouter Vision")
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("KTP", "KARTU_ASN", "SIM", "BPJS_KIS", "NPWP", "PASPOR", "CUSTOM_VC").forEach { code ->
                            FilterChip(
                                selected = selectedTpl == code,
                                onClick = { selectedTpl = code },
                                label = { Text(code.replace('_', ' ')) }
                            )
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
                            label = { Text("Penerbit") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = validUntilIso,
                            onValueChange = { validUntilIso = it.take(10) },
                            label = { Text("Berlaku s/d") },
                            placeholder = { Text("Seumur Hidup") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    editableClaims.forEachIndexed { idx, (k, v) ->
                        OutlinedTextField(
                            value = v,
                            onValueChange = { editableClaims[idx] = k to it },
                            label = { Text(k.replace('_', ' ').uppercase()) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (res.photoCachePath.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Foto fisik kartu akan otomatis dienkripsi AES-256-GCM ke Dompet ID.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(0.8f)) { Text("Batal") }
                        Button(
                            enabled = cardTitle.isNotBlank(),
                            onClick = {
                                onSaveIdCardToVault(
                                    selectedTpl,
                                    cardTitle.trim(),
                                    issuerName.trim(),
                                    validUntilIso.trim(),
                                    editableClaims.toList(),
                                    res.photoCachePath
                                )
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.7f)
                        ) {
                            Text("Simpan ke Dompet ID (Vault)")
                        }
                    }
                }

                // ===== 3. HASIL SCAN KARTU ATM / DEBIT / KREDIT =====
                is SmartScanResult.BankCard -> {
                    var bankName by remember(res) { mutableStateOf(res.bankName) }
                    var cardNetwork by remember(res) { mutableStateOf(res.cardNetwork) }
                    var cardNumber by remember(res) { mutableStateOf(res.cardNumber) }
                    var expiry by remember(res) { mutableStateOf(res.expiryMmYy) }
                    var holderName by remember(res) { mutableStateOf(res.holderName) }
                    val alreadyHasWallet = remember(wallets, bankName) {
                        wallets.any {
                            it.name.equals(bankName.trim(), ignoreCase = true) ||
                                (bankName.length >= 3 && it.name.contains(bankName.trim(), ignoreCase = true))
                        }
                    }
                    var createFinanceWallet by remember(res) { mutableStateOf(!alreadyHasWallet) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Hasil Scan Kartu ATM", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = res.ocrEngineLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (aiState.canRetryWithCloudVision) {
                        OutlinedButton(
                            onClick = onRetryWithCloudVision,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Angka kurang jelas? Baca ulang pakai OpenRouter Vision")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = bankName,
                            onValueChange = { bankName = it },
                            label = { Text("Nama Bank") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = cardNetwork,
                            onValueChange = { cardNetwork = it },
                            label = { Text("Jaringan") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = cardNumber,
                        onValueChange = { cardNumber = it.take(24) },
                        label = { Text("Nomor Kartu (16 Digit)") },
                        supportingText = {
                            Text(
                                if (res.luhnValid) "Validasi Luhn: Nomor kartu valid"
                                else "Periksa kembali 16 digit kartu sebelum disimpan"
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = expiry,
                            onValueChange = { expiry = it.take(7) },
                            label = { Text("Berlaku (MM/YY)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = holderName,
                            onValueChange = { holderName = it },
                            label = { Text("Nama Pemegang") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = createFinanceWallet,
                                onCheckedChange = { createFinanceWallet = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sekalian buat Kantong Dompet Bank di Keuangan",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (alreadyHasWallet) "Dompet bank serupa sudah ada (tidak akan diduplikasi)." else "Membuat kantong '$bankName' otomatis di tab Keuangan.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Text(
                        text = "Keamanan: CVV & PIN tidak pernah dipindai. Anda dapat menambahkannya secara manual di dalam Brankas Vault.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(0.8f)) { Text("Batal") }
                        Button(
                            enabled = bankName.isNotBlank() && cardNumber.isNotBlank(),
                            onClick = {
                                onSaveBankCardToVault(
                                    bankName.trim(),
                                    cardNetwork.trim(),
                                    cardNumber.trim(),
                                    expiry.trim(),
                                    holderName.trim(),
                                    createFinanceWallet
                                )
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.7f)
                        ) {
                            Text("Simpan ke Brankas Kartu")
                        }
                    }
                }

                // ===== 4. HUAWEI WORKOUT & DASHBOARD =====
                is SmartScanResult.HuaweiWorkout -> {
                    Text("Hasil Scan Huawei Health (Watch Fit 4)", style = MaterialTheme.typography.titleMedium)
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text(res.title, style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        val distLine = if (res.distanceKm > 0.05) " · Jarak ${"%.2f".format(java.util.Locale.US, res.distanceKm)} km" else ""
                        val hrLine = res.avgHeartRateBpm?.let { avg ->
                            val maxP = res.maxHeartRateBpm?.let { "/$it" }.orEmpty()
                            "\nDetak Jantung: $avg$maxP bpm"
                        }.orEmpty()
                        Text(
                            text = "Jenis: ${res.sportType}\nDurasi: ${res.durationMinutes} menit · Kalori: ${res.caloriesKcal} kkal$distLine$hrLine",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Batal") }
                        Button(
                            onClick = {
                                onSaveHuaweiWorkout(res)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.5f)
                        ) {
                            Text("Simpan ke Gym")
                        }
                    }
                }

                is SmartScanResult.HuaweiDashboard -> {
                    Text("Hasil Scan Kesehatan Harian (Huawei Health)", style = MaterialTheme.typography.titleMedium)
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        val lines = buildList {
                            res.steps?.let { add("Langkah: ${"%,d".format(java.util.Locale("id", "ID"), it)}") }
                            res.caloriesKcal?.let { add("Kalori Aktif: $it kkal") }
                            res.distanceKm?.let { add("Jarak: ${"%.2f".format(java.util.Locale.US, it)} km") }
                            res.sleepMinutes?.let {
                                val h = it / 60
                                val m = it % 60
                                val sc = res.sleepScore?.let { s -> " (Skor $s)" }.orEmpty()
                                add("Tidur: ${h}j ${m}m$sc")
                            }
                            res.restingHrBpm?.let { add("Resting HR: $it bpm") }
                            res.avgHrBpm?.let { add("Detak Jantung: $it bpm") }
                            res.spo2Percent?.let { add("SpO2 (Oksigen): $it%") }
                            res.stressScore?.let { add("Tingkat Stres: $it") }
                            res.weightKg?.let { add("Berat Badan: $it kg") }
                        }
                        Text(
                            text = if (lines.isEmpty()) "Tidak ada angka kesehatan yang terbaca jelas." else lines.joinToString("\n"),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Batal") }
                        Button(
                            onClick = {
                                onSaveHuaweiDashboard(res)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.5f)
                        ) {
                            Text("Sinkronkan ke Kesehatan")
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
