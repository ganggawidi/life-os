package com.personal.lifeos.ai

import android.content.Context
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LearnedBehaviorPattern(
    val id: String,
    val domain: String,       // "FINANCE", "WORK", "GYM"
    val triggerSummary: String,
    val learnedAction: String,
    val categoryId: String = "",
    val description: String = "",
    val hitCount: Int = 1,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ProactiveInsightCard(
    val title: String,
    val subtitle: String,
    val suggestedPrompt: String
)

data class PendingAgentApproval(
    val id: String,
    val title: String,
    val detail: String,
    val toolName: String,
    val argsJson: String
)

/**
 * Mesin Pembelajaran Berkelanjutan (Continuous System Learning) lokal untuk Life OS AI:
 * 1. Mengamati pola konfirmasi keuangan, aktivitas kerja, & kebiasaan pengguna secara otomatis.
 * 2. Menghasilkan saran proaktif 1-ketuk di AI OS Console.
 * 3. Mengelola antrean persetujuan (Guardrail) untuk aksi sensitif/destruktif.
 */
object SystemLearningEngine {

    private const val PREFS_NAME = "life_os_system_learning"
    private const val KEY_PATTERNS_JSON = "learned_patterns_v1"
    const val GUARDRAIL_AMOUNT_THRESHOLD = 1_000_000L

    private val _patterns = MutableStateFlow<List<LearnedBehaviorPattern>>(emptyList())
    val patterns: StateFlow<List<LearnedBehaviorPattern>> = _patterns.asStateFlow()

    private val _pendingApproval = MutableStateFlow<PendingAgentApproval?>(null)
    val pendingApproval: StateFlow<PendingAgentApproval?> = _pendingApproval.asStateFlow()

    /**
     * Evaluasi Guardrail Otonom Berjenjang:
     * - Aksi baca & catat rutin (< Rp 1.000.000) langsung jalan (mengembalikan null).
     * - Aksi berisiko (hapus data, transaksi/ubah saldo >= Rp 1.000.000, atau konfirmasi massal)
     *   mengembalikan (Judul Persetujuan, Detail Persetujuan) untuk konfirmasi 1 ketuk pengguna.
     */
    fun evaluateTieredGuardrail(toolName: String, args: JSONObject): Pair<String, String>? {
        if (args.optBoolean("confirmed_by_user", false)) return null
        return when (toolName) {
            "add_transaction" -> {
                val amt = args.optLong("amount", 0L)
                if (amt >= GUARDRAIL_AMOUNT_THRESHOLD) {
                    val merch = args.optString("merchant", "Transaksi").ifBlank { "Transaksi" }
                    val wName = args.optString("wallet_name", "Dompet")
                    "Konfirmasi Transaksi Besar (${Formatters.rupiah(amt)})" to
                        "Catat '$merch' sebesar ${Formatters.rupiah(amt)} pada dompet $wName?"
                } else null
            }
            "update_or_delete_transaction" -> {
                val act = args.optString("action", "").uppercase(Locale.ROOT)
                val q = args.optString("merchant_query", args.optString("transaction_id", "transaksi"))
                val newAmt = args.optLong("new_amount", 0L)
                if (act == "DELETE") {
                    "Konfirmasi Hapus Transaksi" to "Hapus permanen data transaksi '$q' dari mutasi keuangan?"
                } else if (newAmt >= GUARDRAIL_AMOUNT_THRESHOLD) {
                    "Konfirmasi Ubah Nominal Besar" to "Ubah nominal transaksi '$q' menjadi ${Formatters.rupiah(newAmt)}?"
                } else null
            }
            "modify_last_transaction" -> {
                val act = args.optString("action", "").uppercase(Locale.ROOT)
                if (act == "DELETE") {
                    "Konfirmasi Hapus Transaksi Terakhir" to "Hapus permanen transaksi terakhir dari mutasi keuangan?"
                } else null
            }
            "manage_todo" -> {
                val act = args.optString("action", "").uppercase(Locale.ROOT)
                if (act == "DELETE") {
                    val q = args.optString("query", "tugas")
                    "Konfirmasi Hapus To-Do" to "Hapus tugas '$q' dari daftar To-Do Anda?"
                } else null
            }
            "manage_note" -> {
                val act = args.optString("action", "").uppercase(Locale.ROOT)
                if (act == "DELETE") {
                    val q = args.optString("query", "catatan")
                    "Konfirmasi Hapus Catatan" to "Hapus permanen catatan '$q'?"
                } else null
            }
            "manage_reminder" -> {
                val act = args.optString("action", "").uppercase(Locale.ROOT)
                if (act == "DELETE") {
                    val q = args.optString("query", "pengingat")
                    "Konfirmasi Hapus Reminder" to "Hapus pengingat/tagihan '$q'?"
                } else null
            }
            "batch_confirm_pending_transactions" -> {
                val arr = args.optJSONArray("confirmations")
                val cnt = arr?.length() ?: 0
                if (cnt >= 2) {
                    "Konfirmasi Massal Antrean Keuangan ($cnt Item)" to
                        "Setujui pencatatan sekaligus untuk $cnt transaksi dari Antrean Konfirmasi Keuangan?"
                } else null
            }
            else -> null
        }
    }

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PATTERNS_JSON, "[]").orEmpty()
        _patterns.value = decodePatterns(raw)
    }

    fun requestApproval(approval: PendingAgentApproval) {
        _pendingApproval.value = approval
    }

    fun clearApproval() {
        _pendingApproval.value = null
    }

    /**
     * Dipanggil otomatis setiap pengguna mengonfirmasi pembayaran di Antrean Konfirmasi Keuangan.
     * AI belajar kombinasi (Dompet + Jam + Rentang Nominal) -> Kategori & Keterangan Pembelian.
     */
    fun recordFinanceConfirmation(
        context: Context,
        walletId: String,
        amount: Long,
        occurredAtMs: Long,
        categoryId: String,
        description: String
    ) {
        val cleanDesc = description.trim()
        if (cleanDesc.isBlank()) return
        val hour = Instant.ofEpochMilli(occurredAtMs).atZone(ZoneId.systemDefault()).hour
        val timeSlot = when (hour) {
            in 5..10 -> "Pagi"
            in 11..14 -> "Siang"
            in 15..18 -> "Sore"
            else -> "Malam"
        }
        val amtBand = when {
            amount <= 35_000L -> "<=35rb"
            amount <= 100_000L -> "35-100rb"
            amount <= 300_000L -> "100-300rb"
            else -> ">300rb"
        }
        val patternId = "fin_${walletId.lowercase(Locale.ROOT)}_${timeSlot.lowercase(Locale.ROOT)}_${cleanDesc.lowercase(Locale.ROOT).take(20)}"
        val trigger = "$walletId · $timeSlot ($amtBand)"
        val action = "Catat sebagai '$cleanDesc' (${FinanceCategoryCatalog.normalizeCategoryId(categoryId)})"

        upsertPattern(
            context = context,
            pattern = LearnedBehaviorPattern(
                id = patternId,
                domain = "FINANCE",
                triggerSummary = trigger,
                learnedAction = action,
                categoryId = FinanceCategoryCatalog.normalizeCategoryId(categoryId),
                description = cleanDesc
            )
        )
    }

    fun upsertPattern(context: Context, pattern: LearnedBehaviorPattern) {
        val current = _patterns.value.toMutableList()
        val idx = current.indexOfFirst { it.id == pattern.id }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = prev.copy(
                triggerSummary = pattern.triggerSummary,
                learnedAction = pattern.learnedAction,
                categoryId = pattern.categoryId.ifBlank { prev.categoryId },
                description = pattern.description.ifBlank { prev.description },
                hitCount = prev.hitCount + 1,
                updatedAtMs = System.currentTimeMillis()
            )
        } else {
            current.add(0, pattern)
        }
        val trimmed = current.sortedByDescending { it.hitCount * 10L + (it.updatedAtMs / 86_400_000L) }.take(40)
        _patterns.value = trimmed
        persist(context, trimmed)
    }

    fun deletePattern(context: Context, id: String) {
        val updated = _patterns.value.filterNot { it.id == id }
        _patterns.value = updated
        persist(context, updated)
    }

    fun buildLearnedPatternsPromptBlock(): String {
        val list = _patterns.value.take(12)
        if (list.isEmpty()) return ""
        val sb = StringBuilder()
        sb.appendLine("POLA KEBIASAAN PENGGUNA YANG DIPELAJARI SISTEM (CONTINUOUS LEARNING):")
        list.forEach { p ->
            sb.appendLine("- [${p.domain}] Jika ${p.triggerSummary} -> ${p.learnedAction} (${p.hitCount}x terkonfirmasi)")
        }
        return sb.toString().trim()
    }

    /**
     * Menghasilkan kartu inisiatif proaktif berdasarkan kondisi real-time seluruh sistem.
     */
    suspend fun buildProactiveInsights(app: LifeOsApp): List<ProactiveInsightCard> {
        val cards = mutableListOf<ProactiveInsightCard>()
        val skipped = app.database.financeDao().getAllSkippedNotificationsSnapshot()
        val pendingCount = skipped.count { FinanceCategoryCatalog.isPendingConfirmation(it) }
        if (pendingCount > 0) {
            cards.add(
                ProactiveInsightCard(
                    title = "$pendingCount Transaksi Menunggu Konfirmasi",
                    subtitle = "AI bisa membantu mengelompokkan kategori & keterangannya sesuai pola kebiasaan Anda.",
                    suggestedPrompt = "Tampilkan daftar transaksi di antrean konfirmasi dan sarankan kategori serta keterangannya berdasarkan pola saya."
                )
            )
        }

        val today = LocalDate.now()
        val weekLimit = app.preferences.weeklyExpenseLimit.value
        val txs = app.repository.getAllTransactionsSnapshot()
        val weekStart = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val weekSpent = txs.filter {
            it.type == com.personal.lifeos.data.local.TxType.EXPENSE &&
                !Instant.ofEpochMilli(it.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate().isBefore(weekStart)
        }.sumOf { it.amount }
        if (weekLimit > 0L && weekSpent > (weekLimit * 70L / 100L)) {
            val pct = (weekSpent * 100L / weekLimit).toInt()
            cards.add(
                ProactiveInsightCard(
                    title = "Pengeluaran Minggu Ini Sudah $pct%",
                    subtitle = "Terpakai ${Formatters.rupiah(weekSpent)} dari target ${Formatters.rupiah(weekLimit)}.",
                    suggestedPrompt = "Bedah pengeluaran minggu ini yang paling besar dan beri 2 saran hemat paling realistis."
                )
            )
        }

        val jdihCount = app.database.workDao().getAllJdihDocumentsSnapshot().size
        val empCount = app.database.workDao().getAllEmployeesSnapshot().size
        if (jdihCount > 0 || empCount > 0) {
            cards.add(
                ProactiveInsightCard(
                    title = "Work OS Siap ($jdihCount JDIH · $empCount Pegawai)",
                    subtitle = "Tanya pasal peraturan, rekap pegawai, atau gabungkan agenda kerja + pribadi hari ini.",
                    suggestedPrompt = "Susun briefing gabungan hari ini: agenda Google Calendar, tugas prioritas, dan kondisi keuangan saya."
                )
            )
        }

        if (cards.isEmpty()) {
            cards.add(
                ProactiveInsightCard(
                    title = "Briefing Harian Life OS",
                    subtitle = "Rangkum saldo, sisa budget, agenda hari ini, dan progres Watch Fit 4 dalam 10 detik.",
                    suggestedPrompt = "Berikan briefing lengkap hari ini meliputi keuangan, agenda, tugas aktif, dan kesehatan."
                )
            )
        }
        return cards.take(3)
    }

    private fun persist(context: Context, list: List<LearnedBehaviorPattern>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("domain", p.domain)
                    .put("triggerSummary", p.triggerSummary)
                    .put("learnedAction", p.learnedAction)
                    .put("categoryId", p.categoryId)
                    .put("description", p.description)
                    .put("hitCount", p.hitCount)
                    .put("updatedAtMs", p.updatedAtMs)
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PATTERNS_JSON, arr.toString())
            .apply()
    }

    internal fun decodePatterns(raw: String): List<LearnedBehaviorPattern> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            LearnedBehaviorPattern(
                id = o.optString("id"),
                domain = o.optString("domain", "FINANCE"),
                triggerSummary = o.optString("triggerSummary"),
                learnedAction = o.optString("learnedAction"),
                categoryId = o.optString("categoryId"),
                description = o.optString("description"),
                hitCount = o.optInt("hitCount", 1),
                updatedAtMs = o.optLong("updatedAtMs", 0L)
            )
        }
    }.getOrDefault(emptyList())
}
