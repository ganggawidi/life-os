package com.personal.lifeos.ai

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.AiMemoryEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/**
 * Mesin AI Lokal Instan (< 10 ms, 0 latensi jaringan):
 * Menjawab pertanyaan data lokal (saldo, pengeluaran, pencarian transaksi, Google Calendar,
 * To-Do, Bill Radar, Huawei Health, Gym) dan mengeksekusi perintah cepat seketika saat tombol Send ditekan.
 * Pertanyaan terbuka/analitis diteruskan ke Gemini Cloud Streaming.
 */
object LocalInstantAiEngine {

    private val ANALYTICAL_KEYWORDS = listOf(
        "kenapa", "mengapa", "gimana cara", "bagaimana cara", "kasih saran", "beri saran",
        "saran ", "strategi", "tips", "evaluasi", "analisis", "analisa", "rekomendasi",
        "jelaskan", "menurut kamu", "menurutmu", "buatkan program", "susun program", "rencanakan"
    )

    private val AMOUNT_REGEX = Regex(
        pattern = "(?:rp\\.?\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(rb|ribu|k|jt|juta)?\\b",
        option = RegexOption.IGNORE_CASE
    )

    suspend fun tryResolveInstant(app: LifeOsApp, rawPrompt: String): AiChatResult? =
        withContext(Dispatchers.IO) {
            val clean = rawPrompt.trim()
            val lower = clean.lowercase()
            if (clean.length > 140) return@withContext null
            if (ANALYTICAL_KEYWORDS.any { lower.contains(it) }) return@withContext null

            // 0. Perintah Cepat Buka Scanner / Modul / Antrean (< 15 ms)
            tryFastScannerOrNavigation(app, lower)?.let { return@withContext it }

            // 1. Perintah Cepat Lokal: Catat Transaksi Sederhana (< 15 ms)
            tryFastRecordTransaction(app, clean, lower)?.let { return@withContext it }

            // 2. Perintah Cepat Lokal: Tambah To-Do (< 10 ms)
            tryFastAddTodo(app, clean, lower)?.let { return@withContext it }

            // 2b. Perintah Cepat Lokal: Simpan Quick Note (< 10 ms)
            tryFastAddNote(app, clean, lower)?.let { return@withContext it }

            // 2c. Perintah Cepat Lokal: Memori Pribadi, Selesaikan Tugas, Transfer, Saldo, Nutrisi, Berat Badan & Habit (< 10 ms)
            tryFastMemoryOrMutation(app, clean, lower)?.let { return@withContext it }

            // Jangan potong perintah tulis kompleks lainnya (misal jadwal Google Calendar, reminder jam spesifik, kantong tabungan) agar ditangani tool Gemini
            val writeVerbs = listOf(
                "catat", "tambah", "buat", "bikin", "ingatkan", "ingetin", "remind", "alarm",
                "jadwalkan", "jadwalin", "ubah", "ganti", "hapus", "selesaikan", "transfer",
                "pindah", "atur ", "set ", "centang", "makan ", "berat badan", "kantong tabungan"
            )
            if (writeVerbs.any { lower.contains(it) } && !lower.contains("cari catatan")) return@withContext null

            // 3. Pencarian & Tanya Data Lokal Instan (< 10 ms)
            when {
                matchesAny(lower, "apa yang kamu ingat", "daftar memori", "memori saya", "cek memori") ->
                    answerMemories(app)

                matchesAny(lower, "catatan", "notes", "note ") ->
                    answerNotesSearch(app, clean, lower)

                matchesAny(lower, "talangan", "piutang", "split bill", "belum bayar", "belum ganti") ->
                    answerReceivables(app)

                matchesAny(lower, "saldo", "dompet", "uang saya", "rekening") ->
                    answerWalletBalance(app, lower)

                matchesAny(lower, "pengeluaran", "sisa budget", "sisa minggu", "sisa bulan", "pemasukan", "mutasi", "transaksi") ->
                    answerFinanceLedger(app, lower)

                matchesAny(lower, "agenda", "jadwal", "kalender", "calendar", "acara") ->
                    answerCalendarAndSchedule(app, lower)

                matchesAny(lower, "todo", "to-do", "tugas", "kerjaan", "checklist") ->
                    answerTodos(app)

                matchesAny(lower, "reminder", "pengingat", "tagihan", "bill") ->
                    answerRemindersAndBills(app)

                matchesAny(lower, "huawei", "langkah", "step", "tidur", "sleep", "detak", "jantung", "spo2", "oksigen", "stres", "kesehatan", "watch fit") ->
                    answerHuaweiHealth(app)

                matchesAny(lower, "gym", "latihan", "workout", "berat badan", "streak", "otot", "overload") ->
                    answerGymProgress(app)

                else -> null
            }
        }

    private fun matchesAny(text: String, vararg keys: String): Boolean =
        keys.any { text.contains(it) }

    private suspend fun tryFastScannerOrNavigation(app: LifeOsApp, lower: String): AiChatResult? {
        if (matchesAny(lower, "scan ktp", "pindai ktp", "scan id card", "scan kartu asn", "scan sim", "scan bpjs", "scan npwp", "scan paspor")) {
            AiNavigationBus.navigateTo("SCANNER_ID_CARD")
            return AiChatResult(
                replyText = "Membuka Hybrid Scanner dalam **Mode ID Card (ML Kit 100% Offline di HP)**.",
                actionSummaries = listOf("Buka Scanner ID Card (Offline)")
            )
        }
        if (matchesAny(lower, "scan atm", "pindai atm", "scan kartu atm", "scan kartu debit", "scan kartu kredit", "scan kartu bank")) {
            AiNavigationBus.navigateTo("SCANNER_BANK_CARD")
            return AiChatResult(
                replyText = "Membuka Hybrid Scanner dalam **Mode Kartu ATM / Debit (ML Kit 100% Offline di HP)**.",
                actionSummaries = listOf("Buka Scanner Kartu ATM (Offline)")
            )
        }
        if (matchesAny(lower, "scan struk", "pindai struk", "scan resi", "scan qris", "foto struk", "scan huawei")) {
            AiNavigationBus.navigateTo("SCANNER")
            return AiChatResult(
                replyText = "Membuka Hybrid Scanner dalam **Mode Struk & Huawei Health (OpenRouter Vision)**.",
                actionSummaries = listOf("Buka Scanner Struk & Health")
            )
        }
        if (matchesAny(lower, "buka dompet id", "lihat dompet id", "buka ktp digital", "wallet identitas")) {
            AiNavigationBus.navigateTo("DOMPET_ID")
            return AiChatResult(
                replyText = "Membuka **Vault → Dompet ID (VC)**. Silakan autentikasi dengan biometrik Anda.",
                actionSummaries = listOf("Buka Dompet ID (VC)")
            )
        }
        if (matchesAny(lower, "buka vault", "buka brankas", "buka password manager")) {
            AiNavigationBus.navigateTo("VAULT")
            return AiChatResult(
                replyText = "Membuka **Brankas Sandi (Vault)**. Silakan autentikasi dengan biometrik Anda.",
                actionSummaries = listOf("Buka Vault")
            )
        }
        if (matchesAny(lower, "buka work os", "buka tab kerja", "masuk mode kerja")) {
            AiNavigationBus.navigateTo("WORK_OS")
            return AiChatResult(
                replyText = "Membuka **Work OS**.",
                actionSummaries = listOf("Buka Work OS")
            )
        }
        if (lower in setOf("antrean konfirmasi", "cek antrean konfirmasi", "cek antrean", "daftar antrean konfirmasi")) {
            val pending = app.database.financeDao().getAllSkippedNotificationsSnapshot()
                .filter { FinanceCategoryCatalog.isPendingConfirmation(it) }
            if (pending.isEmpty()) {
                return AiChatResult(
                    replyText = "Antrean Konfirmasi Keuangan saat ini bersih (0 transaksi menunggu).",
                    actionSummaries = emptyList()
                )
            }
            val lines = pending.take(6).joinToString("\n") { p ->
                "• ${p.walletName}: ${Formatters.rupiah(p.detectedAmount ?: 0L)} — ${p.title.ifBlank { p.body.take(45) }}"
            }
            return AiChatResult(
                replyText = "Ada **${pending.size} transaksi** menunggu konfirmasi:\n$lines",
                actionSummaries = emptyList()
            )
        }
        return null
    }

    private suspend fun tryFastRecordTransaction(
        app: LifeOsApp,
        clean: String,
        lower: String
    ): AiChatResult? {
        val prefixes = listOf("catat ", "catat:", "beli ", "bayar ", "jajan ")
        val matchedPrefix = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        // Jika ada multi-aksi atau tanggal relatif rumit, serahkan ke Gemini
        if (matchesAny(lower, " dan ", " kemarin", " minggu lalu", " transfer", " pindah")) return null

        val match = AMOUNT_REGEX.findAll(lower)
            .mapNotNull { m ->
                val rawNum = m.groupValues[1]
                val unit = m.groupValues[2].lowercase()
                val normalized = if (unit.isNotEmpty()) {
                    rawNum.replace(',', '.').toDoubleOrNull()
                } else {
                    rawNum.replace(".", "").replace(",", "").toDoubleOrNull()
                } ?: return@mapNotNull null

                val mult = when (unit) {
                    "rb", "ribu", "k" -> 1_000.0
                    "jt", "juta" -> 1_000_000.0
                    else -> 1.0
                }
                val value = (normalized * mult).toLong()
                if (value >= 500L) value to m.range else null
            }
            .firstOrNull() ?: return null

        val (amount, amountRange) = match
        val wallets = app.repository.getWalletsSnapshot()
        val walletAliases = listOf(
            "gopay" to "gopay",
            "ovo" to "ovo",
            "dana" to "dana",
            "mybca" to "mybca",
            "bca" to "mybca",
            "brimo" to "brimo",
            "bri" to "brimo",
            "jago" to "jago",
            "seabank" to "seabank",
            "sea bank" to "seabank",
            "wondr" to "wondr",
            "bni" to "wondr",
            "tunai" to "cash",
            "cash" to "cash"
        )
        val detectedWalletId = walletAliases.firstOrNull { (alias, _) -> lower.contains(alias) }?.second ?: "cash"
        val wallet = wallets.firstOrNull { it.id == detectedWalletId } ?: wallets.first()

        val isIncome = matchesAny(lower, "pemasukan", "gaji", "terima ", "uang masuk")
        val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
        val categoryId = if (isIncome) {
            "cat_income"
        } else {
            val rawCat = when {
                matchesAny(lower, "kopi", "makan", "minum", "sarapan", "siang", "malam", "ayam", "nasi", "bakso", "mie", "teh", "snack", "warteg", "resto", "cafe", "belanja", "indomaret", "alfamart") -> "cat_food"
                matchesAny(lower, "gojek", "grab", "bensin", "pertamina", "shell", "parkir", "tol", "kereta", "krl", "mrt", "transjakarta", "ojol") -> "cat_transport"
                matchesAny(lower, "listrik", "token", "wifi", "pulsa", "paket data", "kuota", "pdam", "air", "langganan", "spotify", "netflix") -> "cat_subscription"
                matchesAny(lower, "laundry", "sabun", "deterjen") -> "cat_laundry"
                matchesAny(lower, "obat", "apotek", "vitamin", "dokter", "gym", "whey", "creatine") -> "cat_health"
                else -> "cat_food"
            }
            FinanceCategoryCatalog.normalizeCategoryId(rawCat)
        }

        var merchant = clean.removeRange(
            amountRange.first.coerceAtMost(clean.length),
            (amountRange.last + 1).coerceAtMost(clean.length)
        )
        merchant = merchant.substring(matchedPrefix.length.coerceAtMost(merchant.length))
        listOf("pakai", "pake", "via", "lewat", "dari", "di dompet", "gopay", "ovo", "dana", "mybca", "bca", "brimo", "bri", "jago", "seabank", "wondr", "cash", "tunai", "pengeluaran", "pemasukan", "beli")
            .forEach { token ->
                merchant = merchant.replace(Regex("\\b${Regex.escape(token)}\\b", RegexOption.IGNORE_CASE), " ")
            }
        val finalMerchant = merchant.replace(Regex("\\s+"), " ").trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            .ifBlank { if (isIncome) "Pemasukan" else "Pengeluaran" }

        // Guardrail Otonom Berjenjang: transaksi >= Rp 1.000.000 butuh persetujuan 1 ketuk
        if (amount >= SystemLearningEngine.GUARDRAIL_AMOUNT_THRESHOLD) {
            val approvedArgs = JSONObject()
                .put("wallet_name", wallet.id)
                .put("category_id", categoryId)
                .put("amount", amount)
                .put("type", type)
                .put("merchant", finalMerchant)
                .put("confirmed_by_user", true)
            SystemLearningEngine.requestApproval(
                PendingAgentApproval(
                    id = UUID.randomUUID().toString(),
                    title = "Konfirmasi Transaksi Besar (${Formatters.rupiah(amount)})",
                    detail = "Catat '$finalMerchant' sebesar ${Formatters.rupiah(amount)} pada dompet ${wallet.name}?",
                    toolName = "add_transaction",
                    argsJson = approvedArgs.toString()
                )
            )
            return AiChatResult(
                replyText = "Nominal transaksi mencapai ${Formatters.rupiah(amount)} (>= Rp 1.000.000). Tekan tombol **Setujui Eksekusi** pada kartu konfirmasi di atas untuk mencatatnya.",
                actionSummaries = emptyList()
            )
        }

        val saved = app.repository.addTransaction(
            walletId = wallet.id,
            categoryId = categoryId,
            amount = amount,
            type = type,
            merchant = finalMerchant,
            source = TxSource.MANUAL
        )
        val updatedWallet = app.repository.getWalletsSnapshot().firstOrNull { it.id == wallet.id }
        val sign = if (isIncome) "+" else "-"
        val badge = "Keuangan: $sign${Formatters.rupiah(saved.amount)} (${wallet.name} · ${saved.merchant})"
        val reply = buildString {
            append("Tercatat langsung: ${saved.merchant} sebesar ${Formatters.rupiah(saved.amount)} menggunakan ${wallet.name}.")
            if (updatedWallet != null) {
                append("\nSisa saldo ${updatedWallet.name} sekarang: ${Formatters.rupiah(updatedWallet.balance)}.")
            }
        }
        return AiChatResult(replyText = reply, actionSummaries = listOf(badge))
    }

    private suspend fun tryFastAddTodo(
        app: LifeOsApp,
        clean: String,
        lower: String
    ): AiChatResult? {
        val prefixes = listOf("tambah todo ", "tambah tugas ", "catat todo ", "catat tugas ", "buat tugas ")
        val matched = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        var rawTitle = clean.substring(matched.length).trim()
        if (rawTitle.isBlank()) return null

        val zone = ZoneId.systemDefault()
        val isTomorrow = lower.contains(" besok")
        if (isTomorrow) {
            rawTitle = rawTitle.replace(Regex("\\bbesok\\b", RegexOption.IGNORE_CASE), "").trim()
        }
        val targetDate = if (isTomorrow) LocalDate.now(zone).plusDays(1) else LocalDate.now(zone)
        val dueMs = targetDate.atStartOfDay(zone).toInstant().toEpochMilli()

        val saved = app.productivityRepository.saveTodo(
            title = rawTitle.ifBlank { clean.substring(matched.length).trim() },
            dueDateEpochMs = dueMs
        )
        val whenLabel = if (isTomorrow) "Besok" else "Hari Ini"
        return AiChatResult(
            replyText = "Tugas \"${saved.title}\" langsung ditambahkan ke daftar $whenLabel.",
            actionSummaries = listOf("To-Do: ${saved.title}")
        )
    }

    private suspend fun tryFastAddNote(
        app: LifeOsApp,
        clean: String,
        lower: String
    ): AiChatResult? {
        val prefixes = listOf("catat note ", "buat catatan ", "simpan catatan ", "tambah catatan ")
        val matched = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        val body = clean.substring(matched.length).trim()
        if (body.isBlank()) return null
        val title = body.take(40)
        val saved = app.productivityRepository.saveNote(
            title = title,
            content = body,
            folder = if (lower.contains("rapat")) "Rapat" else "Pribadi"
        )
        return AiChatResult(
            replyText = "Catatan tersimpan di folder ${saved.folder}: \"${saved.title}\".",
            actionSummaries = listOf("Notes: ${saved.title}")
        )
    }

    private suspend fun tryFastMemoryOrMutation(
        app: LifeOsApp,
        clean: String,
        lower: String
    ): AiChatResult? {
        // A. Simpan Memori Pribadi
        val memPrefixes = listOf("ingat bahwa ", "simpan memori ", "ingat: ")
        val memMatched = memPrefixes.firstOrNull { lower.startsWith(it) }
        if (memMatched != null) {
            val fact = clean.substring(memMatched.length).trim()
            if (fact.isNotBlank()) {
                app.database.aiAndReceiptDao().insertMemory(
                    AiMemoryEntity(id = UUID.randomUUID().toString(), fact = fact)
                )
                return AiChatResult(
                    replyText = "Tersimpan di memori pribadi saya: \"$fact\".",
                    actionSummaries = listOf("Memori: Disimpan")
                )
            }
        }

        // B. Tandai Selesai To-Do
        val donePrefixes = listOf("selesaikan tugas ", "tandai selesai ", "centang tugas ", "selesai tugas ")
        val doneMatched = donePrefixes.firstOrNull { lower.startsWith(it) }
        if (doneMatched != null) {
            val q = lower.substring(doneMatched.length).trim()
            val active = app.productivityRepository.todos.first().filter { !it.isCompleted }
            val match = active.firstOrNull { q.isNotBlank() && it.title.lowercase().contains(q) }
            if (match != null) {
                app.productivityRepository.toggleTodoCompleted(match)
                return AiChatResult(
                    replyText = "Tugas \"${match.title}\" langsung ditandai selesai.",
                    actionSummaries = listOf("Selesai: ${match.title}")
                )
            }
        }

        // C. Hapus / Ubah Transaksi Terakhir
        if (lower == "hapus transaksi terakhir" || lower == "batalkan transaksi terakhir") {
            val latest = app.repository.getAllTransactionsSnapshot().firstOrNull() ?: return null
            app.repository.deleteTransaction(latest.id)
            return AiChatResult(
                replyText = "Transaksi terakhir (${latest.merchant} · ${Formatters.rupiah(latest.amount)}) telah dihapus dan saldo dompet dikembalikan.",
                actionSummaries = listOf("Dihapus: ${latest.merchant}")
            )
        }
        if (lower.startsWith("ubah transaksi terakhir jadi talangan")) {
            val latest = app.repository.getAllTransactionsSnapshot().firstOrNull() ?: return null
            val who = clean.substring("ubah transaksi terakhir jadi talangan".length).trim().ifBlank { latest.merchant }
            app.repository.updateTransaction(latest.copy(type = TxType.RECEIVABLE, merchant = who))
            return AiChatResult(
                replyText = "Transaksi terakhir (${Formatters.rupiah(latest.amount)}) diubah menjadi Talangan atas nama $who (tidak mengurangi kuota pengeluaran pribadi).",
                actionSummaries = listOf("Talangan: $who")
            )
        }
        if (lower == "ubah transaksi terakhir jadi transfer") {
            val latest = app.repository.getAllTransactionsSnapshot().firstOrNull() ?: return null
            app.repository.convertToInternalTransfer(latest.id)
            return AiChatResult(
                replyText = "Transaksi terakhir (${Formatters.rupiah(latest.amount)}) telah diubah menjadi Transfer Internal.",
                actionSummaries = listOf("Transfer Internal")
            )
        }
        if (lower == "ubah transaksi terakhir jadi pemasukan" || lower == "ubah transaksi terakhir jadi uang masuk") {
            val latest = app.repository.getAllTransactionsSnapshot().firstOrNull() ?: return null
            app.repository.updateTransaction(latest.copy(type = TxType.INCOME, categoryId = "cat_income"))
            return AiChatResult(
                replyText = "Transaksi terakhir (${latest.merchant} · ${Formatters.rupiah(latest.amount)}) telah diubah menjadi Pemasukan dan saldo dompet disesuaikan.",
                actionSummaries = listOf("Pemasukan: ${latest.merchant}")
            )
        }

        // D. Transfer Instan Antar Dompet (contoh: "transfer 500rb dari bca ke brimo" / "pindahkan 100rb bca ke gopay")
        if (lower.startsWith("transfer ") || lower.startsWith("pindah ") || lower.startsWith("pindahkan ")) {
            val amount = extractFirstAmount(lower)
            if (amount != null) {
                val wallets = app.repository.getWalletsSnapshot()
                val walletAliases = listOf(
                    "mybca" to "mybca", "bca" to "mybca", "brimo" to "brimo", "bri" to "brimo",
                    "gopay" to "gopay", "ovo" to "ovo", "dana" to "dana", "jago" to "jago",
                    "seabank" to "seabank", "sea bank" to "seabank", "wondr" to "wondr", "bni" to "wondr",
                    "tunai" to "cash", "cash" to "cash"
                )
                val foundInOrder = walletAliases
                    .mapNotNull { (alias, id) ->
                        val idx = lower.indexOf(alias)
                        if (idx >= 0) idx to id else null
                    }
                    .sortedBy { it.first }
                    .map { it.second }
                    .distinct()
                if (foundInOrder.size >= 2) {
                    val src = wallets.firstOrNull { it.id == foundInOrder[0] }
                    val dst = wallets.firstOrNull { it.id == foundInOrder[1] }
                    if (src != null && dst != null && src.id != dst.id) {
                        app.repository.addTransaction(
                            walletId = src.id,
                            targetWalletId = dst.id,
                            categoryId = "cat_transfer",
                            amount = amount,
                            type = TxType.TRANSFER,
                            merchant = "Transfer ${src.name} -> ${dst.name}",
                            source = TxSource.MANUAL
                        )
                        return AiChatResult(
                            replyText = "Transfer internal ${Formatters.rupiah(amount)} dari ${src.name} ke ${dst.name} berhasil dicatat (tidak dihitung sebagai pengeluaran).",
                            actionSummaries = listOf("Transfer: ${src.name} -> ${dst.name} (${Formatters.rupiah(amount)})")
                        )
                    }
                }
            }
        }

        // E. Atur Saldo Dompet (contoh: "atur saldo bca jadi 800rb" / "set saldo brimo 15jt")
        if (lower.startsWith("atur saldo ") || lower.startsWith("set saldo ")) {
            val amount = extractFirstAmount(lower)
            if (amount != null) {
                val wallets = app.repository.getWalletsSnapshot()
                val wallet = wallets.firstOrNull { w ->
                    lower.contains(w.id) || lower.contains(w.name.lowercase()) ||
                        (w.id == "mybca" && lower.contains("bca")) ||
                        (w.id == "brimo" && lower.contains("bri")) ||
                        (w.id == "wondr" && lower.contains("bni"))
                }
                if (wallet != null) {
                    app.repository.setWalletBalance(wallet.id, amount)
                    return AiChatResult(
                        replyText = "Saldo ${wallet.name} langsung diperbarui menjadi ${Formatters.rupiah(amount)}.",
                        actionSummaries = listOf("Saldo ${wallet.name}: ${Formatters.rupiah(amount)}")
                    )
                }
            }
        }

        // F. Centang Habit Harian (contoh: "centang habit minum air")
        if (lower.startsWith("centang habit ") || lower.startsWith("selesai habit ")) {
            val q = lower.substringAfter("habit ").trim()
            val habits = app.productivityRepository.habits.first()
            val match = habits.firstOrNull { q.isNotBlank() && it.title.lowercase().contains(q) }
            if (match != null) {
                val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
                app.productivityRepository.toggleHabitToday(match.id, todayIso)
                return AiChatResult(
                    replyText = "Habit harian \"${match.title}\" berhasil diperbarui untuk hari ini.",
                    actionSummaries = listOf("Habit: ${match.title}")
                )
            }
        }

        // G. Catat Berat Badan Instan (contoh: "catat berat badan 71.5 kg")
        if (lower.contains("berat badan") && (lower.startsWith("catat ") || lower.startsWith("update ") || lower.startsWith("berat badan "))) {
            val wMatch = Regex("(\\d{2,3}(?:[.,]\\d{1,2})?)\\s*(?:kg)?\\b").find(lower)
            val kg = wMatch?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
            if (kg != null && kg in 25.0..250.0) {
                app.gymRepository.logBodyMetric(kg, null, "Dicatat via Personal AI")
                return AiChatResult(
                    replyText = "Berat badan $kg kg berhasil dicatat ke tab Gym & Target.",
                    actionSummaries = listOf("Berat Badan: $kg kg")
                )
            }
        }
        return null
    }

    private fun extractFirstAmount(lower: String): Long? {
        return AMOUNT_REGEX.findAll(lower)
            .mapNotNull { m ->
                val rawNum = m.groupValues[1]
                val unit = m.groupValues[2].lowercase()
                val normalized = if (unit.isNotEmpty()) {
                    rawNum.replace(',', '.').toDoubleOrNull()
                } else {
                    rawNum.replace(".", "").replace(",", "").toDoubleOrNull()
                } ?: return@mapNotNull null
                val mult = when (unit) {
                    "rb", "ribu", "k" -> 1_000.0
                    "jt", "juta" -> 1_000_000.0
                    else -> 1.0
                }
                (normalized * mult).toLong().takeIf { it >= 500L }
            }
            .firstOrNull()
    }

    private suspend fun answerMemories(app: LifeOsApp): AiChatResult {
        val list = app.database.aiAndReceiptDao().getMemoriesSnapshot()
        val text = if (list.isEmpty()) {
            "Belum ada memori pribadi tersimpan. Anda bisa mengetik: \"Ingat bahwa ...\" untuk menyimpan informasi penting jangka panjang."
        } else {
            buildString {
                appendLine("Memori Pribadi Anda (${list.size}):")
                list.forEach { m -> appendLine("• ${m.fact}") }
            }.trim()
        }
        return AiChatResult(replyText = text, actionSummaries = emptyList())
    }

    private suspend fun answerNotesSearch(app: LifeOsApp, clean: String, lower: String): AiChatResult {
        val all = app.productivityRepository.notes.first()
        var keyword = lower
        listOf("cari catatan", "lihat catatan", "cek catatan", "daftar catatan", "daftar notes", "catatan", "notes", "tentang")
            .forEach { keyword = keyword.replace(it, " ") }
        val q = keyword.trim()
        val matched = if (q.isEmpty()) all else all.filter {
            it.title.lowercase().contains(q) || it.content.lowercase().contains(q) || it.folder.lowercase().contains(q)
        }
        val reply = if (matched.isEmpty()) {
            if (q.isEmpty()) "Belum ada catatan tersimpan di modul Notes." else "Tidak ditemukan catatan dengan kata kunci \"$q\"."
        } else {
            buildString {
                appendLine("Catatan Ditemukan (${matched.size}):")
                matched.take(5).forEach { n ->
                    val snippet = n.content.replace('\n', ' ').take(90)
                    appendLine("• [${n.folder}] ${n.title}" + (if (snippet.isNotBlank()) " — $snippet" else ""))
                }
            }.trim()
        }
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerReceivables(app: LifeOsApp): AiChatResult {
        val active = app.repository.receivables.first().filter { !it.isSettled }
        val reply = if (active.isEmpty()) {
            "Tidak ada piutang talangan yang belum diganti saat ini."
        } else {
            val total = active.sumOf { it.amount }
            buildString {
                appendLine("Piutang Talangan Belum Lunas (Total ${Formatters.rupiah(total)}):")
                active.forEach { r ->
                    appendLine("• ${r.personName}: ${Formatters.rupiah(r.amount)} (${r.description})")
                }
            }.trim()
        }
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerWalletBalance(app: LifeOsApp, lower: String): AiChatResult {
        val wallets = app.repository.getWalletsSnapshot()
        val total = wallets.sumOf { it.balance }

        val specific = wallets.firstOrNull { w ->
            lower.contains(w.name.lowercase()) ||
                lower.contains(w.id.lowercase()) ||
                (w.id == "mybca" && lower.contains("bca")) ||
                (w.id == "brimo" && lower.contains("bri"))
        }

        val text = if (specific != null) {
            "Saldo ${specific.name} saat ini: ${Formatters.rupiah(specific.balance)}\nTotal seluruh dompet: ${Formatters.rupiah(total)}"
        } else {
            buildString {
                appendLine("Total Saldo Terkini: ${Formatters.rupiah(total)}")
                appendLine()
                wallets.forEach { w ->
                    appendLine("• ${w.name}: ${Formatters.rupiah(w.balance)}")
                }
            }.trim()
        }
        return AiChatResult(replyText = text, actionSummaries = emptyList())
    }

    private suspend fun answerFinanceLedger(app: LifeOsApp, lower: String): AiChatResult {
        val txs = app.repository.getAllTransactionsSnapshot()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val nowYm = YearMonth.now(zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)

        val expenses = txs.filter { it.type == TxType.EXPENSE }
        val todayList = expenses.filter { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() == today }
        val weekList = expenses.filter {
            val d = Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        }
        val monthList = expenses.filter {
            YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()) == nowYm
        }
        val monthIncome = txs.filter {
            it.type == TxType.INCOME && YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()) == nowYm
        }.sumOf { it.amount }

        val todaySum = todayList.sumOf { it.amount }
        val weekSum = weekList.sumOf { it.amount }
        val monthSum = monthList.sumOf { it.amount }
        val weekLimit = app.preferences.weeklyExpenseLimit.value
        val monthLimit = app.preferences.monthlyExpenseLimit.value

        val focusList = when {
            lower.contains("hari ini") -> "Hari Ini" to todayList
            lower.contains("minggu ini") && !lower.contains("bulan") -> "Minggu Ini" to weekList
            lower.contains("bulan ini") && !lower.contains("minggu") -> "Bulan Ini" to monthList
            else -> "Terakhir" to expenses
        }

        val reply = buildString {
            appendLine("Ringkasan Keuangan Anda:")
            appendLine("• Hari Ini: ${Formatters.rupiah(todaySum)} (${todayList.size} transaksi)")
            appendLine("• Minggu Ini: ${Formatters.rupiah(weekSum)} / ${Formatters.rupiah(weekLimit)} (Sisa: ${Formatters.rupiah(weekLimit - weekSum)})")
            appendLine("• Bulan Ini: ${Formatters.rupiah(monthSum)} / ${Formatters.rupiah(monthLimit)} (Sisa: ${Formatters.rupiah(monthLimit - monthSum)})")
            if (monthIncome > 0L || lower.contains("pemasukan")) {
                appendLine("• Pemasukan Bulan Ini: ${Formatters.rupiah(monthIncome)}")
            }

            val topItems = focusList.second.take(5)
            if (topItems.isNotEmpty()) {
                appendLine()
                appendLine("Rincian Pengeluaran ${focusList.first}:")
                topItems.forEach { tx ->
                    appendLine("- ${tx.merchant}: ${Formatters.rupiah(tx.amount)} (${Formatters.dateTime(tx.occurredAt)})")
                }
            }
        }.trim()

        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerCalendarAndSchedule(app: LifeOsApp, lower: String): AiChatResult {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val tomorrow = today.plusDays(1)
        val onlyTomorrow = lower.contains("besok") && !lower.contains("hari ini")
        val daysSpan = if (lower.contains("minggu")) 7L else 2L

        val startDate = if (onlyTomorrow) tomorrow else today
        val endDate = if (onlyTomorrow) tomorrow.plusDays(1) else today.plusDays(daysSpan)

        val startMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = endDate.atStartOfDay(zone).toInstant().toEpochMilli()

        val events = GoogleCalendarBridge.queryEventsInRange(app.applicationContext, startMs, endMs)
        val reminders = app.productivityRepository.reminders.first().filter {
            !it.isCompleted && it.triggerAtEpochMs in startMs..endMs
        }

        val header = if (onlyTomorrow) "Agenda Besok (${Formatters.dayHeader(startMs)})" else "Agenda Terdekat"
        val reply = buildString {
            appendLine("$header:")
            if (events.isEmpty() && reminders.isEmpty()) {
                appendLine("Tidak ada jadwal di Google Calendar maupun pengingat pada rentang waktu ini.")
            } else {
                events.forEach { ev ->
                    val timeLabel = if (ev.allDay) "Seharian" else Formatters.timeOnly(ev.startMs)
                    appendLine("• [${Formatters.dayHeader(ev.startMs)} · $timeLabel] ${ev.title}")
                }
                reminders.forEach { r ->
                    appendLine("• [Reminder ${Formatters.timeOnly(r.triggerAtEpochMs)}] ${r.title}")
                }
            }
        }.trim()
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerTodos(app: LifeOsApp): AiChatResult {
        val active = app.productivityRepository.todos.first().filter { !it.isCompleted }
        val reply = if (active.isEmpty()) {
            "Semua tugas To-Do Anda sudah selesai (0 tugas tertunda)."
        } else {
            buildString {
                appendLine("To-Do Aktif (${active.size} tugas):")
                active.take(8).forEach { t ->
                    val prio = when (t.priority) {
                        2 -> " [Mendesak]"
                        1 -> " [Tinggi]"
                        else -> ""
                    }
                    val due = t.dueDateEpochMs?.let { " · ${Formatters.dayHeader(it)}" }.orEmpty()
                    appendLine("• ${t.title}$prio (${t.project}$due)")
                }
            }.trim()
        }
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerRemindersAndBills(app: LifeOsApp): AiChatResult {
        val reminders = app.productivityRepository.reminders.first().filter { !it.isCompleted }
        val wallets = app.repository.getWalletsSnapshot().associateBy { it.id }
        val reply = if (reminders.isEmpty()) {
            "Tidak ada pengingat atau tagihan (Bill Radar) aktif saat ini."
        } else {
            buildString {
                appendLine("Pengingat & Tagihan Aktif (${reminders.size}):")
                reminders.take(8).forEach { r ->
                    if (r.isBill && r.billAmount != null) {
                        val w = r.billWalletId?.let { wallets[it] }
                        val status = if (w != null) {
                            if (w.balance >= r.billAmount) "Saldo ${w.name} cukup" else "Saldo ${w.name} kurang"
                        } else "Dompet belum dipilih"
                        appendLine("• [Tagihan] ${r.title}: ${Formatters.rupiah(r.billAmount)} · ${Formatters.dateTime(r.triggerAtEpochMs)} ($status)")
                    } else {
                        appendLine("• ${r.title} · ${Formatters.dateTime(r.triggerAtEpochMs)}")
                    }
                }
            }.trim()
        }
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerHuaweiHealth(app: LifeOsApp): AiChatResult {
        // Trigger rescan cepat notifikasi bar sebelum baca DB
        com.personal.lifeos.notification.BankNotificationListenerService.rescanActiveNow(app.applicationContext)
        val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
        val list = app.gymRepository.dailyHealthSummaries.first()
        val h = list.firstOrNull { it.dateIso == todayIso } ?: list.firstOrNull()

        val reply = if (h == null) {
            "Belum ada data Huawei Health tercatat hari ini. Buka Huawei Health agar bar notifikasi aktif atau gunakan tombol Scan Huawei di tab Gym."
        } else {
            buildString {
                appendLine("Data Huawei Health (${h.dateIso}):")
                appendLine("• Langkah: ${"%,d".format(java.util.Locale("id", "ID"), h.steps)} langkah · ${h.caloriesKcal} kkal" + (if (h.goalPercent > 0) " (${h.goalPercent}%)" else ""))
                if (h.distanceKm > 0.0) appendLine("• Jarak: ${"%.2f".format(java.util.Locale.US, h.distanceKm)} km")
                if (h.sleepMinutes > 0) {
                    val hrs = h.sleepMinutes / 60
                    val mins = h.sleepMinutes % 60
                    val scorePart = if (h.sleepScore > 0) " (Skor ${h.sleepScore})" else ""
                    appendLine("• Tidur: ${hrs}j ${mins}m$scorePart")
                }
                if (h.restingHrBpm > 0 || h.avgHrBpm > 0) {
                    val parts = buildList {
                        if (h.restingHrBpm > 0) add("Istirahat ${h.restingHrBpm} bpm")
                        if (h.avgHrBpm > 0) add("Rata-rata ${h.avgHrBpm} bpm")
                    }
                    appendLine("• Detak Jantung: ${parts.joinToString(" · ")}")
                }
                if (h.spo2Percent > 0) appendLine("• SpO2: ${h.spo2Percent}%")
                if (h.stressScore > 0) appendLine("• Tingkat Stres: ${h.stressScore}")
            }.trim()
        }
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }

    private suspend fun answerGymProgress(app: LifeOsApp): AiChatResult {
        val sessions = app.gymRepository.sessions.first()
        val metrics = app.gymRepository.bodyMetrics.first()
        val goals = app.gymRepository.goals.first()
        val zone = ZoneId.systemDefault()
        val weekStart = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekSessions = sessions.filter {
            !Instant.ofEpochMilli(it.performedAtEpochMs).atZone(zone).toLocalDate().isBefore(weekStart)
        }

        val reply = buildString {
            appendLine("Progres Gym Anda:")
            appendLine("• Minggu Ini: ${weekSessions.size} sesi selesai (Total riwayat: ${sessions.size} sesi)")
            metrics.firstOrNull()?.let { m ->
                val bf = m.bodyFatPercent?.let { " · Body Fat $it%" }.orEmpty()
                appendLine("• Berat Badan Terakhir: ${m.weightKg} kg$bf")
            }
            sessions.firstOrNull()?.let { last ->
                appendLine("• Sesi Terakhir: ${last.routineName} (${last.durationMinutes} mnt · Vol ${last.totalVolumeKg.toInt()} kg · ${last.prCount} PR)")
            }
            if (goals.isNotEmpty()) {
                appendLine()
                appendLine("Target Gym:")
                goals.take(4).forEach { g ->
                    appendLine("- ${g.title}: ${g.currentValue} / ${g.targetValue} ${g.unit}")
                }
            }
        }.trim()
        return AiChatResult(replyText = reply, actionSummaries = emptyList())
    }
}
