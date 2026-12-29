package com.personal.lifeos.vault

import android.content.Context
import android.net.Uri
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class VaultScannedCardResult(
    val templateCode: String,
    val cardTitle: String,
    val issuerName: String,
    val validUntilIso: String,
    val claims: List<Pair<String, String>>,
    val photoBase64: String,
    val engineLabel: String
)

/**
 * Metadata pratinjau aman kartu bank untuk ditampilkan di Pocket Dompet tab Keuangan.
 * Hanya menyimpan 4 digit terakhir (tersamar), jaringan, expiry, dan nama bank.
 * Nomor kartu penuh, CVV, PIN, dan foto fisik TETAP terkunci AES-256-GCM di VaultStore.
 */
data class WalletCardPreview(
    val cardId: String,
    val bankName: String,
    val linkedWalletId: String,
    val maskedNumber: String,
    val network: String,
    val expiry: String,
    val holderName: String,
    val accentHex: Long = 0xFF0F172A
)

/**
 * Bridge ringan agar modul :vault tetap standalone (tanpa dependensi :app / ML Kit),
 * namun dapat memanggil Hybrid AI OCR Scanner, NFC Reader, dan menyinkronkan pratinjau
 * kartu bank ke tab Keuangan saat dijalankan di dalam Life OS.
 */
object VaultOcrBridge {
    private const val PREFS_NAME = "lifeos_wallet_card_previews"
    private const val KEY_PREVIEWS_JSON = "card_previews_v1"

    @Volatile
    var scanCardImage: (suspend (Context, Uri, String) -> VaultScannedCardResult?)? = null

    @Volatile
    var openNfcReader: ((Context) -> Unit)? = null

    /**
     * Daftar dompet dari tab Keuangan (id -> nama) agar kartu ATM di Vault
     * bisa ditautkan secara manual dengan 1 ketuk chip dompet.
     */
    @Volatile
    var availableFinanceWallets: List<Pair<String, String>> = listOf(
        "mybca" to "myBCA",
        "brimo" to "BRImo",
        "jago" to "Bank Jago",
        "seabank" to "SeaBank",
        "wondr" to "wondr BNI",
        "gopay" to "GoPay",
        "ovo" to "OVO",
        "dana" to "DANA",
        "cash" to "Tunai"
    )

    fun syncCardPreview(context: Context, preview: WalletCardPreview) {
        val current = loadAllCardPreviews(context).toMutableList()
        val idx = current.indexOfFirst { it.cardId == preview.cardId }
        if (idx >= 0) current[idx] = preview else current.add(0, preview)
        saveAll(context, current)
    }

    fun removeCardPreview(context: Context, cardId: String) {
        val filtered = loadAllCardPreviews(context).filterNot { it.cardId == cardId }
        saveAll(context, filtered)
    }

    fun loadAllCardPreviews(context: Context): List<WalletCardPreview> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PREVIEWS_JSON, "[]")
            .orEmpty()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        WalletCardPreview(
                            cardId = o.optString("cardId"),
                            bankName = o.optString("bankName"),
                            linkedWalletId = o.optString("linkedWalletId"),
                            maskedNumber = o.optString("maskedNumber"),
                            network = o.optString("network"),
                            expiry = o.optString("expiry"),
                            holderName = o.optString("holderName"),
                            accentHex = o.optLong("accentHex", 0xFF0F172A)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun findPreviewForWallet(context: Context, walletId: String, walletName: String): WalletCardPreview? {
        val all = loadAllCardPreviews(context)
        if (all.isEmpty()) return null
        val wId = walletId.trim().lowercase(Locale.ROOT)
        val wName = walletName.trim().lowercase(Locale.ROOT)

        // 1. Cocokkan linkedWalletId persis
        all.firstOrNull { it.linkedWalletId.equals(wId, ignoreCase = true) }?.let { return it }

        // 2. Cocokkan alias bank Indonesia (mybca <-> BCA, brimo <-> BRI, wondr <-> BNI, dll.)
        val walletTokens = expandBankAliases(wId, wName)
        return all.firstOrNull { preview ->
            val bankTokens = expandBankAliases(preview.linkedWalletId, preview.bankName)
            walletTokens.any { wt -> bankTokens.any { bt -> wt == bt || (wt.length >= 3 && bt.contains(wt)) || (bt.length >= 3 && wt.contains(bt)) } }
        }
    }

    private fun expandBankAliases(id: String, name: String): Set<String> {
        val raw = "${id.lowercase(Locale.ROOT)} ${name.lowercase(Locale.ROOT)}"
        val tokens = mutableSetOf<String>()
        raw.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.forEach { tokens.add(it) }
        if (raw.contains("bca") || raw.contains("mybca")) tokens.add("bca")
        if (raw.contains("bri") || raw.contains("brimo")) tokens.add("bri")
        if (raw.contains("bni") || raw.contains("wondr")) tokens.add("bni")
        if (raw.contains("mandiri") || raw.contains("livin")) tokens.add("mandiri")
        if (raw.contains("jago")) tokens.add("jago")
        if (raw.contains("seabank") || raw.contains("sea")) tokens.add("seabank")
        if (raw.contains("bsi")) tokens.add("bsi")
        if (raw.contains("cimb")) tokens.add("cimb")
        if (raw.contains("permata")) tokens.add("permata")
        if (raw.contains("ocbc")) tokens.add("ocbc")
        if (raw.contains("danamon")) tokens.add("danamon")
        if (raw.contains("jenius")) tokens.add("jenius")
        return tokens
    }

    private fun saveAll(context: Context, list: List<WalletCardPreview>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("cardId", p.cardId)
                    .put("bankName", p.bankName)
                    .put("linkedWalletId", p.linkedWalletId)
                    .put("maskedNumber", p.maskedNumber)
                    .put("network", p.network)
                    .put("expiry", p.expiry)
                    .put("holderName", p.holderName)
                    .put("accentHex", p.accentHex)
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREVIEWS_JSON, arr.toString())
            .apply()
    }
}
