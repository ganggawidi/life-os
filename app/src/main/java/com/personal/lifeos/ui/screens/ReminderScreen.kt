package com.personal.lifeos.ui.screens

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.Recurrence
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.CleanDatePickerModal
import com.personal.lifeos.ui.components.CleanTimePickerModal
import com.personal.lifeos.ui.components.combineLocalDateTimeToEpochMs
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderScreen(
    state: ProductivityUiState,
    wallets: List<WalletEntity>,
    hideBalances: Boolean,
    canScheduleExactAlarms: Boolean,
    onOpenExactAlarmSettings: () -> Unit,
    onCompleteReminder: (ReminderEntity) -> Unit,
    onSnooze30m: (ReminderEntity) -> Unit,
    onPayBill: (ReminderEntity) -> Unit,
    onEditReminder: (ReminderEntity) -> Unit
) {
    var onlyBills by remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negativeColor = if (dark) RedNegativeDark else RedNegativeLight

    val walletById = remember(wallets) { wallets.associateBy { it.id } }
    val displayed = if (onlyBills) state.activeBills else state.activeReminders
    val totalUpcomingBills = state.activeBills.sumOf { it.billAmount ?: 0L }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !onlyBills,
                    onClick = { onlyBills = false },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Semua (${state.activeReminders.size})") }
                SegmentedButton(
                    selected = onlyBills,
                    onClick = { onlyBills = true },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Bill Radar (${state.activeBills.size})") }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!canScheduleExactAlarms) {
                item {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Izin Alarm Presisi", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Aktifkan izin Alarm & Pengingat agar Mode Alarm Penting berbunyi tepat di detik yang dijadwalkan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onOpenExactAlarmSettings) {
                            Text("Izinkan Alarm Presisi")
                        }
                    }
                }
            }

            if (onlyBills && state.activeBills.isNotEmpty()) {
                item {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Total Tagihan Mendatang",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = Formatters.rupiah(totalUpcomingBills, hide = hideBalances),
                            style = MaterialTheme.typography.headlineLarge
                        )
                    }
                }
            }

            if (displayed.isEmpty()) {
                item {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (onlyBills) {
                                "Belum ada tagihan terjadwal di Bill Radar. Tekan tombol + untuk menambah pengingat tagihan bulanan."
                            } else {
                                "Belum ada pengingat aktif. Tekan tombol + untuk membuat pengingat atau Alarm Penting."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(displayed, key = { it.id }) { rem ->
                    val linkedWallet = rem.billWalletId?.let { walletById[it] }
                    val billAmt = rem.billAmount ?: 0L
                    val balanceSufficient = linkedWallet == null || linkedWallet.balance >= billAmt

                    CleanCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onEditReminder(rem) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val modeTag = buildString {
                                    if (rem.isHighPriorityAlarm) append("ALARM PENTING · ")
                                    if (rem.recurrence != Recurrence.NONE) append("${rem.recurrence} · ")
                                }
                                Text(
                                    text = rem.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "$modeTag${Formatters.dateTime(rem.triggerAtEpochMs)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (rem.isHighPriorityAlarm) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            if (rem.isBill && rem.billAmount != null) {
                                Text(
                                    text = Formatters.rupiah(rem.billAmount, hide = hideBalances),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }

                        if (rem.isBill && rem.billAmount != null && linkedWallet != null) {
                            Spacer(Modifier.height(6.dp))
                            val diff = linkedWallet.balance - rem.billAmount
                            Text(
                                text = if (balanceSufficient) {
                                    "Dompet ${linkedWallet.name}: saldo mencukupi (${Formatters.rupiah(linkedWallet.balance, hide = hideBalances)})"
                                } else {
                                    "Dompet ${linkedWallet.name}: saldo kurang ${Formatters.rupiah(-diff, hide = hideBalances)}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (balanceSufficient) positiveColor else negativeColor
                            )
                        }

                        if (rem.notes.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = rem.notes,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (rem.isBill && rem.billAmount != null) {
                                Button(onClick = { onPayBill(rem) }) {
                                    Text("Catat Bayar")
                                }
                            } else {
                                Button(onClick = { onCompleteReminder(rem) }) {
                                    Text("Selesai")
                                }
                            }
                            OutlinedButton(onClick = { onSnooze30m(rem) }) {
                                Text("Tunda 30m")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReminderEditorSheet(
    existing: ReminderEntity?,
    wallets: List<WalletEntity>,
    onDismiss: () -> Unit,
    onSave: (
        existingId: String?,
        title: String,
        notes: String,
        triggerAtEpochMs: Long,
        recurrence: String,
        isHighPriorityAlarm: Boolean,
        isBill: Boolean,
        billAmount: Long?,
        billWalletId: String?
    ) -> Unit,
    onDelete: (String) -> Unit
) {
    val zone = ZoneId.systemDefault()
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID")) }

    val defaultTrigger = existing?.triggerAtEpochMs ?: (System.currentTimeMillis() + 3_600_000L)
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }
    var selectedDate by remember(existing) {
        mutableStateOf(Instant.ofEpochMilli(defaultTrigger).atZone(zone).toLocalDate())
    }
    var selectedTime by remember(existing) {
        mutableStateOf(Instant.ofEpochMilli(defaultTrigger).atZone(zone).toLocalTime().withSecond(0))
    }
    var recurrence by remember(existing) { mutableStateOf(existing?.recurrence ?: Recurrence.NONE) }
    var isHighAlarm by remember(existing) { mutableStateOf(existing?.isHighPriorityAlarm ?: false) }
    var isBill by remember(existing) { mutableStateOf(existing?.isBill ?: false) }
    var billAmountDigits by remember(existing) { mutableStateOf(existing?.billAmount?.toString() ?: "") }
    var billWalletId by remember(existing) {
        mutableStateOf(existing?.billWalletId ?: wallets.firstOrNull()?.id)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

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
                .imePadding()
        ) {
            Text(
                text = if (existing == null) "Pengingat / Tagihan Baru" else "Edit Pengingat",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Judul Pengingat / Tagihan") },
                placeholder = { Text("Bayar Listrik, Rapat, Servis...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.weight(1f)) {
                    Text(selectedDate.format(dateFmt))
                }
                OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.weight(1f)) {
                    Text("%02d:%02d WIB".format(selectedTime.hour, selectedTime.minute))
                }
            }

            Spacer(Modifier.height(10.dp))

            Text("Pengulangan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Recurrence.NONE to "Sekali",
                    Recurrence.DAILY to "Harian",
                    Recurrence.WEEKLY to "Mingguan",
                    Recurrence.MONTHLY to "Bulanan"
                ).forEach { (rec, label) ->
                    FilterChip(
                        selected = recurrence == rec,
                        onClick = { recurrence = rec },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mode Alarm Penting", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Bunyi nada alarm & getar prioritas tinggi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = isHighAlarm, onCheckedChange = { isHighAlarm = it })
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Bill Radar (Tagihan)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Cek otomatis kecukupan saldo dompet pembayaran",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isBill,
                    onCheckedChange = {
                        isBill = it
                        if (it && recurrence == Recurrence.NONE) recurrence = Recurrence.MONTHLY
                    }
                )
            }

            if (isBill) {
                Spacer(Modifier.height(10.dp))
                val parsedBill = billAmountDigits.toLongOrNull() ?: 0L
                OutlinedTextField(
                    value = billAmountDigits,
                    onValueChange = { billAmountDigits = it.filter { c -> c.isDigit() }.take(13) },
                    label = { Text("Nominal Tagihan (Rp)") },
                    supportingText = { if (parsedBill > 0L) Text(Formatters.rupiah(parsedBill)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text("Dompet Pembayaran", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wallets.forEach { w ->
                        FilterChip(
                            selected = billWalletId == w.id,
                            onClick = { billWalletId = w.id },
                            label = { Text(w.name) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Catatan (Opsional)") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            onDelete(existing.id)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Hapus", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Batal")
                    }
                }

                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val triggerMs = combineLocalDateTimeToEpochMs(selectedDate, selectedTime)
                        onSave(
                            existing?.id,
                            title,
                            notes,
                            triggerMs,
                            recurrence,
                            isHighAlarm,
                            isBill,
                            if (isBill) billAmountDigits.toLongOrNull() else null,
                            if (isBill) billWalletId else null
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Jadwalkan")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        CleanDatePickerModal(
            initialDate = selectedDate,
            onDismiss = { showDatePicker = false },
            onDateSelected = { selectedDate = it }
        )
    }

    if (showTimePicker) {
        CleanTimePickerModal(
            initialTime = selectedTime,
            onDismiss = { showTimePicker = false },
            onTimeSelected = { selectedTime = it }
        )
    }
}
