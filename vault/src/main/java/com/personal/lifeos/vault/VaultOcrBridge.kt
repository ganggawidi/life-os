package com.personal.lifeos.vault

import android.content.Context
import android.net.Uri
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

data class FinanceWalletSnapshot(
    val id: String,
    val name: String,
    val type: String,
    val balance: Long,
    val hideBalances: Boolean = false
)

/**
 * Metadata pratinjau aman kartu bank untuk ditampilkan & ditautkan 2 arah dengan Pocket Dompet Keuangan.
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
 * Bridge reaktif 2-arah agar modul :vault tetap standalone (tanpa dependensi :app),
 * sekaligus menyinkronkan live dompet Keuangan <-> kartu Vault secara instan.
 */
object VaultOcrBridge {
    private const val PREFS_NAME = "lifeos_wallet_card_previews"
    private const val KEY_PREVIEWS_JSON = "card_previews_v1"

    @Volatile
    var scanCardImage: (suspend (Context, Uri, String) -> VaultScannedCardResult?)? = null

    @Volatile
    var openNfcReader: ((Context) -> Unit)? = null

    @Volatile
    var createFinanceWalletFromVault: ((name: String, type: String) -> Unit)? = null

    private val _cardPreviewsFlow = MutableStateFlow<List<WalletCardPreview>>(emptyList())
    val cardPreviewsFlow: StateFlow<List<WalletCardPreview>> = _cardPreviewsFlow.asStateFlow()

    private val _financeWalletsFlow = MutableStateFlow(
        listOf(
            FinanceWalletSnapshot("mybca", "myBCA", "BANK", 0L),
            FinanceWalletSnapshot("brimo", "BRImo", "BANK", 0L),
            FinanceWalletSnapshot("jago", "Bank Jago", "BANK", 0L),
            FinanceWalletSnapshot("seabank", "SeaBank", "BANK", 0L),
            FinanceWalletSnapshot("wondr", "wondr BNI", "BANK", 0L),
            FinanceWalletSnapshot("gopay", "GoPay", "EWALLET", 0L),
            FinanceWalletSnapshot("ovo", "OVO", "EWALLET", 0L),
            FinanceWalletSnapshot("dana", "DANA", "EWALLET", 0L),
            FinanceWalletSnapshot("cash", "Tunai", "CASH", 0L)
        )
    )
    val financeWalletsFlow: StateFlow<List<FinanceWalletSnapshot>> = _financeWalletsFlow.asStateFlow()

    @Volatile
    var availableFinanceWallets: List<Pair<String, String>> =
        _financeWalletsFlow.value.map { it.id to it.name }

    fun init(context: Context) {
        _cardPreviewsFlow.value = loadAllCardPreviews(context)
    }

    fun updateFinanceWallets(snapshots: List<FinanceWalletSnapshot>) {
        if (snapshots.isNotEmpty()) {
            _financeWalletsFlow.value = snapshots
            availableFinanceWallets = snapshots.map { it.id to it.name }
        }
    }

    fun findFinanceWalletForCard(linkedWalletId: String, bankName: String): FinanceWalletSnapshot? {
        val wallets = _financeWalletsFlow.value
        if (wallets.isEmpty()) return null
        if (linkedWalletId.isNotBlank()) {
            wallets.firstOrNull { it.id.equals(linkedWalletId.trim(), ignoreCase = true) }?.let { return it }
        }
        if (bankName.isBlank()) return null
        val cardTokens = expandBankAliases(linkedWalletId, bankName)
        return wallets.firstOrNull { w ->
            val wTokens = expandBankAliases(w.id, w.name)
            cardTokens.any { ct -> wTokens.any { wt -> ct == wt || (ct.length >= 3 && wt.contains(ct)) || (wt.length >= 3 && ct.contains(wt)) } }
        }
    }

    fun formatRupiahCompact(amount: Long, hide: Boolean): String {
        if (hide) return "Rp ••••••"
        val neg = amount < 0
        val absVal = kotlin.math.abs(amount)
        val digits = absVal.toString()
        val sb = StringBuilder()
        digits.forEachIndexed { idx, c ->
            if (idx > 0 && (digits.length - idx) % 3 == 0) sb.append('.')
            sb.append(c)
        }
        return (if (neg) "-Rp " else "Rp ") + sb.toString()
    }

    fun syncCardPreview(context: Context, preview: WalletCardPreview) {
        val current = loadAllCardPreviews(context).toMutableList()
        val idx = current.indexOfFirst { it.cardId == preview.cardId }
        if (idx >= 0) current[idx] = preview else current.add(0, preview)
        saveAll(context, current)
    }

    fun linkCardToWallet(context: Context, cardId: String, walletId: String) {
        val current = loadAllCardPreviews(context).toMutableList()
        val idx = current.indexOfFirst { it.cardId == cardId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(linkedWalletId = walletId)
            saveAll(context, current)
        }
    }

    fun removeCardPreview(context: Context, cardId: String) {
        val filtered = loadAllCardPreviews(context).filterNot { it.cardId == cardId }
        saveAll(context, filtered)
    }

    /**
     * Rekonsiliasi otomatis semua kartu bank/ATM di Vault ke pratinjau Keuangan,
     * termasuk kartu lama yang dibuat sebelum integrasi, sambil menjaga tautan dompet manual.
     */
    internal fun syncAllCardsFromEntries(context: Context, entries: List<Login>) {
        val existingById = loadAllCardPreviews(context).associateBy { it.cardId }
        val activeCards = mutableListOf<WalletCardPreview>()
        entries.forEach { login ->
            if (login.itemType == VaultItemType.CARD || login.itemType == VaultItemType.IDENTITY) {
                val vc = PersonalVcWallet.decodeFromJsonOrMigrateLegacy(login)
                if (vc.template == VcCardTemplate.KARTU_ATM) {
                    val map = vc.claims.associate { it.key to it.value }
                    val rawNum = map["no_kartu"].orEmpty().filter { it.isDigit() }
                    val masked = if (rawNum.length >= 4) "•••• ${rawNum.takeLast(4)}" else vc.cardTitle
                    val claimLink = map["linked_wallet_id"].orEmpty().trim()
                    val preservedLink = existingById[vc.id]?.linkedWalletId?.takeIf { it.isNotBlank() } ?: claimLink
                    activeCards.add(
                        WalletCardPreview(
                            cardId = vc.id,
                            bankName = map["nama_bank"].orEmpty().ifBlank { vc.issuerName.ifBlank { vc.cardTitle } },
                            linkedWalletId = preservedLink,
                            maskedNumber = masked,
                            network = map["jaringan"].orEmpty(),
                            expiry = map["berlaku"].orEmpty(),
                            holderName = map["nama_pemegang"].orEmpty(),
                            accentHex = vc.template.accentHexLight
                        )
                    )
                }
            }
        }
        saveAll(context, activeCards)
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

    fun findPreviewForWallet(
        allPreviews: List<WalletCardPreview>,
        walletId: String,
        walletName: String
    ): WalletCardPreview? {
        if (allPreviews.isEmpty()) return null
        val wId = walletId.trim().lowercase(Locale.ROOT)
        val wName = walletName.trim().lowercase(Locale.ROOT)

        // 1. Cocokkan linkedWalletId eksplisit terlebih dahulu
        allPreviews.firstOrNull { it.linkedWalletId.equals(wId, ignoreCase = true) }?.let { return it }

        // 2. Cocokkan alias bank Indonesia hanya untuk kartu yang belum ditautkan ke dompet lain
        val walletTokens = expandBankAliases(wId, wName)
        return allPreviews.firstOrNull { preview ->
            if (preview.linkedWalletId.isNotBlank() && !preview.linkedWalletId.equals(wId, ignoreCase = true)) {
                return@firstOrNull false
            }
            val bankTokens = expandBankAliases(preview.linkedWalletId, preview.bankName)
            walletTokens.any { wt -> bankTokens.any { bt -> wt == bt || (wt.length >= 3 && bt.contains(wt)) || (bt.length >= 3 && wt.contains(bt)) } }
        }
    }

    fun findPreviewForWallet(context: Context, walletId: String, walletName: String): WalletCardPreview? {
        val list = _cardPreviewsFlow.value.ifEmpty { loadAllCardPreviews(context) }
        return findPreviewForWallet(list, walletId, walletName)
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
        _cardPreviewsFlow.value = list
    }
}
