package com.personal.lifeos.nfc

enum class NfcCardCategory(val label: String) {
    EMONEY("E-Money"),
    BANK_CARD("Kartu ATM / Debit / Kredit"),
    TRANSIT_OR_ACCESS("Kartu Akses / KMT")
}

data class ScannedNfcCard(
    val uidHex: String,
    val category: NfcCardCategory,
    val issuerName: String,
    val networkLabel: String = "",
    val cardNumberFull: String = "",
    val cardNumberMasked: String = "",
    val expiryMmYy: String = "",
    val cardholderName: String = "",
    val balanceRupiah: Long? = null,
    val balanceReadable: Boolean = false,
    val statusNote: String = "",
    val scannedAtMs: Long = System.currentTimeMillis()
)

data class SavedNfcCard(
    val uidHex: String,
    val alias: String,
    val category: NfcCardCategory,
    val issuerName: String,
    val networkLabel: String = "",
    val cardNumberMasked: String = "",
    val expiryMmYy: String = "",
    val lastBalanceRupiah: Long? = null,
    val linkedWalletId: String = "",
    val lastTappedAtMs: Long = System.currentTimeMillis()
)
