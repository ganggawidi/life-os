package com.personal.lifeos.ui.components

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.ReceiptLineItemEntity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionEditorSheet(
    existing: TransactionEntity?,
    wallets: List<WalletEntity>,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSaveNew: (walletId: String, targetWalletId: String?, categoryId: String, amount: Long, type: String, merchant: String, note: String, occurredAt: Long) -> Unit,
    onUpdateExisting: (TransactionEntity) -> Unit,
    onDeleteExisting: (String) -> Unit,
    loadReceiptItems: (suspend (String) -> List<ReceiptLineItemEntity>)? = null
) {
    if (wallets.isEmpty()) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zone = ZoneId.systemDefault()
    val initInstant = Instant.ofEpochMilli(existing?.occurredAt ?: System.currentTimeMillis()).atZone(zone)

    var pickedDate by remember(existing) { mutableStateOf(initInstant.toLocalDate()) }
    var pickedTime by remember(existing) { mutableStateOf(initInstant.toLocalTime().withSecond(0).withNano(0)) }
    var showDateModal by remember { mutableStateOf(false) }
    var showTimeModal by remember { mutableStateOf(false) }
    var receiptItems by remember(existing) { mutableStateOf<List<ReceiptLineItemEntity>>(emptyList()) }

    LaunchedEffect(existing?.id) {
        val txId = existing?.id
        if (txId != null && loadReceiptItems != null) {
            receiptItems = runCatching { loadReceiptItems(txId) }.getOrDefault(emptyList())
        } else {
            receiptItems = emptyList()
        }
    }

    var selectedType by remember(existing) { mutableStateOf(existing?.type ?: TxType.EXPENSE) }
    var selectedWalletId by remember(existing) { mutableStateOf(existing?.walletId ?: wallets.first().id) }
    var selectedTargetWalletId by remember(existing) {
        mutableStateOf(
            existing?.targetWalletId
                ?: wallets.firstOrNull { it.id != (existing?.walletId ?: wallets.first().id) }?.id
                ?: wallets.first().id
        )
    }

    val expenseCategories = remember(categories) {
        com.personal.lifeos.data.FinanceCategoryCatalog.activeExpenseCategories(categories)
    }
    val incomeCategories = remember(categories) { categories.filter { it.type == TxType.INCOME } }

    var selectedCategoryId by remember(existing, selectedType) {
        val defaultCat = when (selectedType) {
            TxType.INCOME -> incomeCategories.firstOrNull()?.id ?: "cat_income"
            TxType.TRANSFER -> "cat_transfer"
            else -> expenseCategories.firstOrNull()?.id ?: "cat_food"
        }
        val normExisting = existing?.categoryId?.let { com.personal.lifeos.data.FinanceCategoryCatalog.normalizeCategoryId(it) }
        mutableStateOf(normExisting?.takeIf { existing.type == selectedType } ?: defaultCat)
    }

    var amountDigits by remember(existing) { mutableStateOf(existing?.amount?.toString() ?: "") }
    var merchant by remember(existing) { mutableStateOf(existing?.merchant ?: "") }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }

    val parsedAmount = amountDigits.filter { it.isDigit() }.toLongOrNull() ?: 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Text(
                text = if (existing == null) "Catat Transaksi" else "Edit Transaksi",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(14.dp))

            val types = listOf(
                TxType.EXPENSE to "Keluar",
                TxType.INCOME to "Masuk",
                TxType.TRANSFER to "Transfer",
                TxType.RECEIVABLE to "Talangan"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                types.forEachIndexed { idx, (typeVal, label) ->
                    SegmentedButton(
                        selected = selectedType == typeVal,
                        onClick = { selectedType = typeVal },
                        shape = SegmentedButtonDefaults.itemShape(idx, types.size)
                    ) {
                        Text(label)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = amountDigits,
                onValueChange = { raw -> amountDigits = raw.filter { it.isDigit() }.take(13) },
                label = { Text("Nominal (Rp)") },
                supportingText = {
                    if (parsedAmount > 0L) {
                        Text(Formatters.rupiah(parsedAmount))
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, dd MMM yyyy", Locale("id", "ID")) }
            val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showDateModal = true },
                    modifier = Modifier.weight(1.3f)
                ) {
                    Text(pickedDate.format(dateFmt))
                }
                OutlinedButton(
                    onClick = { showTimeModal = true },
                    modifier = Modifier.weight(0.9f)
                ) {
                    Text(pickedTime.format(timeFmt))
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = if (selectedType == TxType.TRANSFER) "Dompet Sumber" else "Dompet",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                wallets.forEach { w ->
                    FilterChip(
                        selected = selectedWalletId == w.id,
                        onClick = {
                            selectedWalletId = w.id
                            if (selectedTargetWalletId == w.id) {
                                wallets.firstOrNull { it.id != w.id }?.let { selectedTargetWalletId = it.id }
                            }
                        },
                        label = { Text(w.name) }
                    )
                }
            }

            if (selectedType == TxType.TRANSFER) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Dompet Tujuan",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wallets.filter { it.id != selectedWalletId }.forEach { w ->
                        FilterChip(
                            selected = selectedTargetWalletId == w.id,
                            onClick = { selectedTargetWalletId = w.id },
                            label = { Text(w.name) }
                        )
                    }
                }
            } else if (selectedType == TxType.RECEIVABLE) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Mode Talangan / Split Bill: Memotong saldo dompet secara akurat, tetapi TIDAK mengurangi kuota pengeluaran pribadi mingguan/bulanan Anda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Kategori",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val catList = if (selectedType == TxType.INCOME) incomeCategories else expenseCategories
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    catList.forEach { c ->
                        FilterChip(
                            selected = selectedCategoryId == c.id,
                            onClick = { selectedCategoryId = c.id },
                            label = { Text(c.name) }
                        )
                    }
                }
                val quickDescs = remember(selectedCategoryId) {
                    com.personal.lifeos.data.FinanceCategoryCatalog.quickDescriptionsForCategory(selectedCategoryId)
                }
                if (quickDescs.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Pilih Cepat Keterangan",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickDescs.forEach { preset ->
                            FilterChip(
                                selected = merchant.equals(preset, ignoreCase = true),
                                onClick = { merchant = preset },
                                label = { Text(preset) }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = {
                    Text(
                        when (selectedType) {
                            TxType.TRANSFER -> "Catatan Pindah Saldo (opsional)"
                            TxType.RECEIVABLE -> "Nama Orang / Kantor yang Ditalangi"
                            else -> "Keterangan Pembelian (misal: Sarapan, Bensin, Gojek)"
                        }
                    )
                },
                placeholder = {
                    Text(
                        when (selectedType) {
                            TxType.TRANSFER -> "Top Up GoPay"
                            TxType.RECEIVABLE -> "Misal: Mba Dessy / Teman Kantor"
                            else -> "Kopi, Bensin, Gaji..."
                        }
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Catatan Tambahan (Opsional)") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            if (receiptItems.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Rincian Barang Struk (${receiptItems.size} item)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    receiptItems.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${item.itemName} (${item.quantity}x)",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = Formatters.rupiah(item.subtotal),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (idx < receiptItems.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }

            if (existing?.rawNotification != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Teks Notifikasi Asli: ${existing.rawNotification}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (existing != null) {
                    if (!confirmDelete) {
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Hapus", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                onDeleteExisting(existing.id)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Konfirmasi Hapus", color = MaterialTheme.colorScheme.error)
                        }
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
                    onClick = {
                        if (parsedAmount <= 0L) return@Button
                        val cleanMerchant = merchant.trim().ifBlank {
                            if (selectedType == TxType.TRANSFER) "Transfer Internal" else "Transaksi"
                        }
                        val chosenEpochMs = combineLocalDateTimeToEpochMs(pickedDate, pickedTime)
                        if (existing == null) {
                            onSaveNew(
                                selectedWalletId,
                                if (selectedType == TxType.TRANSFER) selectedTargetWalletId else null,
                                if (selectedType == TxType.TRANSFER) "cat_transfer" else selectedCategoryId,
                                parsedAmount,
                                selectedType,
                                cleanMerchant,
                                note.trim(),
                                chosenEpochMs
                            )
                        } else {
                            onUpdateExisting(
                                existing.copy(
                                    walletId = selectedWalletId,
                                    targetWalletId = if (selectedType == TxType.TRANSFER) selectedTargetWalletId else null,
                                    categoryId = if (selectedType == TxType.TRANSFER) "cat_transfer" else selectedCategoryId,
                                    amount = parsedAmount,
                                    type = selectedType,
                                    merchant = cleanMerchant,
                                    note = note.trim(),
                                    occurredAt = chosenEpochMs
                                )
                            )
                        }
                        onDismiss()
                    },
                    enabled = parsedAmount > 0L,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDateModal) {
        CleanDatePickerModal(
            initialDate = pickedDate,
            onDismiss = { showDateModal = false },
            onDateSelected = { pickedDate = it }
        )
    }
    if (showTimeModal) {
        CleanTimePickerModal(
            initialTime = pickedTime,
            onDismiss = { showTimeModal = false },
            onTimeSelected = { pickedTime = it }
        )
    }
}
