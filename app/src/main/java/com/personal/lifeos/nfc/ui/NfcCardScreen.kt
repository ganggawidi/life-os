package com.personal.lifeos.nfc.ui

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.nfc.NfcCardCategory
import com.personal.lifeos.nfc.NfcCardReader
import com.personal.lifeos.nfc.NfcCardStore
import com.personal.lifeos.nfc.SavedNfcCard
import com.personal.lifeos.nfc.ScannedNfcCard
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters

@Composable
fun NfcCardScreen(
    wallets: List<WalletEntity>,
    onUpdateWalletBalance: (walletId: String, newBalance: Long) -> Unit,
    onCreateEmoneyWallet: (name: String, initialBalance: Long) -> Unit,
    onSaveCardToVault: (label: String, number: String, expiry: String, notes: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val haptic = LocalHapticFeedback.current
    val cardStore = remember(context) { NfcCardStore(context) }

    val nfcAdapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val isNfcSupported = nfcAdapter != null
    var isNfcEnabled by remember { mutableStateOf(nfcAdapter?.isEnabled == true) }

    var savedCards by remember { mutableStateOf(cardStore.loadAll()) }
    var scannedCard by remember { mutableStateOf<ScannedNfcCard?>(null) }
    var revealFullNumber by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }

    DisposableEffect(activity, nfcAdapter) {
        isNfcEnabled = nfcAdapter?.isEnabled == true
        if (activity != null && nfcAdapter != null && nfcAdapter.isEnabled) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            nfcAdapter.enableReaderMode(
                activity,
                { tag ->
                    val parsed = NfcCardReader.readTag(tag)
                    activity.runOnUiThread {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scannedCard = parsed
                        revealFullNumber = false
                        // Auto-update saved card's last tapped time & chip balance if already saved
                        val existing = cardStore.findByUid(parsed.uidHex)
                        if (existing != null) {
                            val updated = existing.copy(
                                lastBalanceRupiah = parsed.balanceRupiah ?: existing.lastBalanceRupiah,
                                lastTappedAtMs = System.currentTimeMillis()
                            )
                            savedCards = cardStore.upsert(updated)
                            if (parsed.balanceRupiah != null && existing.linkedWalletId.isNotBlank()) {
                                onUpdateWalletBalance(existing.linkedWalletId, parsed.balanceRupiah)
                            }
                        }
                    }
                },
                flags,
                null
            )
        }
        onDispose {
            if (activity != null && nfcAdapter != null) {
                runCatching { nfcAdapter.disableReaderMode(activity) }
            }
        }
    }

    val emerald = Color(0xFF059669)
    val amber = Color(0xFFD97706)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. HERO TAP ZONE
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = CircleShape,
                        color = when {
                            !isNfcSupported -> MaterialTheme.colorScheme.surfaceVariant
                            !isNfcEnabled -> amber.copy(alpha = 0.14f)
                            else -> emerald.copy(alpha = 0.14f)
                        },
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isNfcEnabled) Icons.Outlined.Contactless else Icons.Outlined.Nfc,
                                contentDescription = "NFC",
                                tint = when {
                                    !isNfcSupported -> MaterialTheme.colorScheme.onSurfaceVariant
                                    !isNfcEnabled -> amber
                                    else -> emerald
                                },
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = when {
                            !isNfcSupported -> "Perangkat Tidak Mendukung NFC"
                            !isNfcEnabled -> "NFC HP Belum Aktif"
                            else -> "Siap Memindai Kartu NFC"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = when {
                            !isNfcSupported -> "Sensor NFC tidak ditemukan pada perangkat ini."
                            !isNfcEnabled -> "Aktifkan NFC di pengaturan HP Samsung Anda untuk men-tap kartu e-Money & ATM."
                            else -> "Tempelkan kartu Mandiri e-Money, BNI TapCash, BRI Brizzi, BCA Flazz, KMT, atau kartu ATM/Debit Contactless di belakang HP selama 1–2 detik."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    if (isNfcSupported && !isNfcEnabled) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Aktifkan NFC Sekarang")
                        }
                    }
                }
            }
        }

        // 2. SCANNED CARD RESULT
        scannedCard?.let { card ->
            val savedMatch = savedCards.firstOrNull { it.uidHex.equals(card.uidHex, ignoreCase = true) }
            val linkedWallet = wallets.firstOrNull { it.id == savedMatch?.linkedWalletId }

            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = savedMatch?.alias?.ifBlank { card.issuerName } ?: card.issuerName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${card.category.label}${if (card.networkLabel.isNotBlank()) " · ${card.networkLabel}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (revealFullNumber && card.cardNumberFull.isNotBlank()) {
                                    card.cardNumberFull
                                } else {
                                    card.cardNumberMasked.ifBlank { card.uidHex }
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (card.cardNumberFull.isNotBlank()) {
                                IconButton(
                                    onClick = { revealFullNumber = !revealFullNumber },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (revealFullNumber) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Tampilkan nomor",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        if (card.expiryMmYy.isNotBlank() || card.cardholderName.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (card.expiryMmYy.isNotBlank()) {
                                    Text(
                                        text = "Berlaku: ${card.expiryMmYy}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f)
                                    )
                                }
                                if (card.cardholderName.isNotBlank()) {
                                    Text(
                                        text = card.cardholderName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f))

                        val displayBalance = card.balanceRupiah
                            ?: linkedWallet?.balance
                            ?: savedMatch?.lastBalanceRupiah
                        val balanceSubtitle = when {
                            card.balanceRupiah != null -> "Saldo dibaca langsung dari chip NFC"
                            linkedWallet != null -> "Saldo Dompet ${linkedWallet.name} (Life OS)"
                            savedMatch?.lastBalanceRupiah != null -> "Saldo terakhir tersimpan di aplikasi"
                            else -> "Saldo chip tidak terbuka / tersimpan di server bank"
                        }

                        Text(
                            text = balanceSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                        )
                        Text(
                            text = if (displayBalance != null) Formatters.rupiah(displayBalance) else "—",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    if (card.statusNote.isNotBlank()) {
                        Text(
                            text = card.statusNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    Button(
                        onClick = { showSaveDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (savedMatch != null) "Perbarui Info / Saldo Kartu" else "Simpan Kartu ke Aplikasi")
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val lbl = savedMatch?.alias?.ifBlank { card.issuerName } ?: card.issuerName
                                val num = card.cardNumberFull.ifBlank { card.uidHex }
                                val notes = buildString {
                                    append("Jenis: ${card.category.label}")
                                    if (card.networkLabel.isNotBlank()) append(" (${card.networkLabel})")
                                    if (card.cardholderName.isNotBlank()) append("\nPemegang: ${card.cardholderName}")
                                    append("\nUID NFC: ${card.uidHex}")
                                }
                                onSaveCardToVault(lbl, num, card.expiryMmYy, notes)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Simpan Nomor Kartu Aman ke Vault")
                        }
                    }
                }
            }
        }

        // 3. SAVED CARDS LIST
        item {
            Text(
                text = "Kartu Tersimpan (${savedCards.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (savedCards.isEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Belum ada kartu yang tersimpan. Tempelkan kartu e-Money atau ATM di belakang HP lalu ketuk 'Simpan Kartu ke Aplikasi'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(savedCards, key = { it.uidHex }) { saved ->
                val linkedWallet = wallets.firstOrNull { it.id == saved.linkedWalletId }
                val shownBalance = linkedWallet?.balance ?: saved.lastBalanceRupiah
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = saved.alias.ifBlank { saved.issuerName },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = buildString {
                                    append(saved.cardNumberMasked.ifBlank { saved.uidHex })
                                    if (saved.expiryMmYy.isNotBlank()) append(" · Exp ${saved.expiryMmYy}")
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = when {
                                    linkedWallet != null -> "Terhubung: Dompet ${linkedWallet.name} · ${Formatters.rupiah(linkedWallet.balance)}"
                                    shownBalance != null -> "Saldo terakhir: ${Formatters.rupiah(shownBalance)}"
                                    else -> "${saved.category.label} · UID ${saved.uidHex}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = emerald
                            )
                        }
                        IconButton(
                            onClick = {
                                savedCards = cardStore.delete(saved.uidHex)
                                Toast.makeText(context, "Kartu dihapus dari daftar.", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus kartu",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // SAVE / LINK CARD DIALOG
    if (showSaveDialog && scannedCard != null) {
        val card = scannedCard!!
        val existing = savedCards.firstOrNull { it.uidHex.equals(card.uidHex, ignoreCase = true) }
        var alias by remember(card.uidHex) { mutableStateOf(existing?.alias?.ifBlank { card.issuerName } ?: card.issuerName) }
        var manualBalance by remember(card.uidHex) {
            mutableStateOf((card.balanceRupiah ?: existing?.lastBalanceRupiah)?.toString().orEmpty())
        }
        var selectedWalletId by remember(card.uidHex) { mutableStateOf(existing?.linkedWalletId.orEmpty()) }
        var createNewEmoneyWallet by remember(card.uidHex) {
            mutableStateOf(card.category == NfcCardCategory.EMONEY && existing == null)
        }

        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Simpan Info Kartu NFC") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = alias,
                        onValueChange = { alias = it.take(40) },
                        label = { Text("Nama Kartu (mis. e-Money Tol / ATM BCA)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (card.category != NfcCardCategory.BANK_CARD) {
                        OutlinedTextField(
                            value = manualBalance,
                            onValueChange = { manualBalance = it.filter(Char::isDigit).take(10) },
                            label = { Text("Saldo Kartu (Rp)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text(
                        text = if (card.category == NfcCardCategory.BANK_CARD) {
                            "Tautkan ke Dompet Bank Life OS (agar saldo tabungan tampil saat kartu di-tap):"
                        } else {
                            "Sinkronkan saldo dengan Dompet Keuangan:"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (card.category == NfcCardCategory.EMONEY) {
                            FilterChip(
                                selected = createNewEmoneyWallet && selectedWalletId.isBlank(),
                                onClick = {
                                    createNewEmoneyWallet = !createNewEmoneyWallet
                                    if (createNewEmoneyWallet) selectedWalletId = ""
                                },
                                label = { Text("+ Buat Dompet E-Money Baru di Keuangan") }
                            )
                        }
                        wallets.take(6).forEach { w ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selectedWalletId == w.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        selectedWalletId = if (selectedWalletId == w.id) "" else w.id
                                        if (selectedWalletId.isNotBlank()) createNewEmoneyWallet = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(w.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        Formatters.rupiah(w.balance),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = alias.isNotBlank(),
                    onClick = {
                        val balLong = manualBalance.toLongOrNull()
                        val toSave = SavedNfcCard(
                            uidHex = card.uidHex,
                            alias = alias.trim(),
                            category = card.category,
                            issuerName = card.issuerName,
                            networkLabel = card.networkLabel,
                            cardNumberMasked = card.cardNumberMasked.ifBlank { card.uidHex },
                            expiryMmYy = card.expiryMmYy,
                            lastBalanceRupiah = balLong,
                            linkedWalletId = selectedWalletId,
                            lastTappedAtMs = System.currentTimeMillis()
                        )
                        savedCards = cardStore.upsert(toSave)
                        if (selectedWalletId.isNotBlank() && balLong != null && card.category != NfcCardCategory.BANK_CARD) {
                            onUpdateWalletBalance(selectedWalletId, balLong)
                        } else if (createNewEmoneyWallet && card.category == NfcCardCategory.EMONEY) {
                            onCreateEmoneyWallet(alias.trim(), balLong ?: 0L)
                        }
                        showSaveDialog = false
                        Toast.makeText(context, "Kartu '${alias.trim()}' tersimpan.", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}
