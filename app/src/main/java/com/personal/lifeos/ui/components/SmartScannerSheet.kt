package com.personal.lifeos.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.personal.lifeos.ai.ScannedReceiptItem
import com.personal.lifeos.ai.SmartScanResult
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
    onAnalyzeUri: (Uri) -> Unit,
    onSaveReceipt: (
        merchant: String,
        totalAmount: Long,
        walletId: String,
        categoryId: String,
        note: String,
        items: List<ScannedReceiptItem>
    ) -> Unit,
    onSaveHuaweiWorkout: (SmartScanResult.HuaweiWorkout) -> Unit,
    onSaveHuaweiDashboard: (SmartScanResult.HuaweiDashboard) -> Unit = {}
) {
    val context = LocalContext.current
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onAnalyzeUri(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) onAnalyzeUri(uri)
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
            Text("Scanner AI (Struk & Huawei Health)", style = MaterialTheme.typography.titleLarge)

            if (aiState.isScanningImage) {
                Text(
                    text = "Menganalisis gambar dengan Gemini 2.5 Flash Vision...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(20.dp))
                return@Column
            }

            if (aiState.scanError != null) {
                Text(
                    text = aiState.scanError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            when (val res = aiState.pendingScanResult) {
                null -> {
                    Text(
                        text = "Foto struk belanja fisik (pecah per item), bukti transfer bank, atau pilih screenshot Beranda / Olahraga Huawei Health (Langkah, Tidur, HR, SpO2, Stres).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                    Text(
                        text = "Tips: Anda juga bisa klik tombol 'Bagikan / Share' langsung dari Huawei Health, myBCA, atau BRImo -> pilih Life OS.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is SmartScanResult.Receipt -> {
                    var merchant by remember(res) { mutableStateOf(res.merchant) }
                    var totalDigits by remember(res) { mutableStateOf(res.totalAmount.toString()) }
                    var selectedWalletId by remember(res) {
                        val matched = wallets.firstOrNull { it.id == res.walletId }?.id
                            ?: wallets.firstOrNull()?.id ?: "cash"
                        mutableStateOf(matched)
                    }
                    val expenseCats = remember(categories) { categories.filter { it.type == TxType.EXPENSE } }
                    var selectedCatId by remember(res) {
                        val matched = expenseCats.firstOrNull { it.id == res.categoryId }?.id ?: "cat_other"
                        mutableStateOf(matched)
                    }

                    Text("Hasil Scan Struk", style = MaterialTheme.typography.titleMedium)

                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text("Merchant / Toko") },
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

                    Text("Dompet", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Batal") }
                        Button(
                            enabled = parsedTotal > 0L,
                            onClick = {
                                onSaveReceipt(merchant, parsedTotal, selectedWalletId, selectedCatId, res.note, res.items)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.5f)
                        ) {
                            Text("Simpan ke Keuangan")
                        }
                    }
                }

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
