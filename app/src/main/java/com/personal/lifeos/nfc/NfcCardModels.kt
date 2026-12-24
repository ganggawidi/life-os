package com.personal.lifeos.nfc

enum class NfcCardCategory(val label: String) {
    EMONEY("E-Money"),
    BANK_CARD("Kartu ATM / Debit / Kredit"),
    TRANSIT_OR_ACCESS("Kartu Akses / KMT")
}

enum class NfcBalanceDeltaKind {
    SPENT,
    TOP_UP,
    UNCHANGED
}

data class NfcBalanceDelta(
    val kind: NfcBalanceDeltaKind,
    val previousBalance: Long,
    val newBalance: Long,
    val absoluteDelta: Long
)

object NfcBalanceDeltaCalculator {
    fun compute(previousBalance: Long?, newBalance: Long?): NfcBalanceDelta? {
        if (previousBalance == null || newBalance == null) return null
        val diff = newBalance - previousBalance
        return when {
            diff < 0L -> NfcBalanceDelta(
                kind = NfcBalanceDeltaKind.SPENT,
                previousBalance = previousBalance,
                newBalance = newBalance,
                absoluteDelta = -diff
            )
            diff > 0L -> NfcBalanceDelta(
                kind = NfcBalanceDeltaKind.TOP_UP,
                previousBalance = previousBalance,
                newBalance = newBalance,
                absoluteDelta = diff
            )
            else -> NfcBalanceDelta(
                kind = NfcBalanceDeltaKind.UNCHANGED,
                previousBalance = previousBalance,
                newBalance = newBalance,
                absoluteDelta = 0L
            )
        }
    }
}

data class NfcTapHistoryEntry(
    val timestampMs: Long,
    val previousBalance: Long,
    val newBalance: Long,
    val signedDelta: Long,
    val note: String = ""
)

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
    val autoLogExpense: Boolean = false,
    val tapHistory: List<NfcTapHistoryEntry> = emptyList(),
    val lastTappedAtMs: Long = System.currentTimeMillis()
)
