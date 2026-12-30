package com.personal.lifeos.ai

import android.net.VpnService
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.FinanceCategoryCatalog
import com.personal.lifeos.data.local.AiMemoryEntity
import com.personal.lifeos.data.local.TemplateExerciseItem
import com.personal.lifeos.data.local.ThemeModePref
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.nfc.NfcCardStore
import com.personal.lifeos.notification.BankEmailImapSync
import com.personal.lifeos.notification.TransactionDeduplicator
import com.personal.lifeos.sync.SupabaseSyncManager
import com.personal.lifeos.ui.util.Formatters
import com.personal.lifeos.vpn.AppGuardScope
import com.personal.lifeos.vpn.LifeOsVpnService
import com.personal.lifeos.vpn.TunnelKind
import com.personal.lifeos.vpn.VpnConfigStore
import com.personal.lifeos.vpn.VpnStateHolder
import com.personal.lifeos.widget.LifeOsWidgetProvider
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class AiToolExecutor(private val app: LifeOsApp) {

    /**
     * Membuat ringkasan konteks lokal (< 5 ms) agar pertanyaan baca data (agenda besok, sisa budget, gym)
     * bisa langsung dijawab Gemini dalam 1 kali kirim (~1-2 detik) tanpa bolak-balik tool-calling!
     */
    suspend fun buildLiveContextSnapshot(incomingUserMessage: String = ""): String {
        val fin = handleGetFinanceSummary()
        val calTodo = handleGetTodosAndCalendar()
        val gym = handleGetGymSummary()
        val allMemories = app.database.aiAndReceiptDao().getAllMemoriesSnapshot()
        val wallets = app.repository.getWalletsSnapshot()
        val recentTxs = app.repository.getAllTransactionsSnapshot().take(5)
        val nfcCards = runCatching { NfcCardStore(app.applicationContext).loadAll() }.getOrDefault(emptyList())
        val vpnState = VpnStateHolder.state.value
        val activeReminders = runCatching {
            app.productivityRepository.reminders.first().filter { !it.isCompleted }.take(4)
        }.getOrDefault(emptyList())

        val sb = StringBuilder()
        sb.appendLine("RINGKASAN DATA APLIKASI LIFE OS SAAT INI:")
        sb.appendLine("- Total Saldo: Rp ${fin.optLong("total_balance")} | Keluar Hari Ini: Rp ${fin.optLong("today_expense")}")
        sb.appendLine("- Keluar Minggu Ini: Rp ${fin.optLong("week_expense")} (Target Rp ${fin.optLong("weekly_limit")}, Sisa Rp ${fin.optLong("weekly_remaining")})")
        sb.appendLine("- Keluar Bulan Ini: Rp ${fin.optLong("month_expense")} (Target Rp ${fin.optLong("monthly_limit")}, Sisa Rp ${fin.optLong("monthly_remaining")})")
        sb.appendLine("- Pemasukan Bulan Ini: Rp ${fin.optLong("month_income")}")

        if (wallets.isNotEmpty()) {
            sb.appendLine("- Rincian Saldo Dompet: " + wallets.joinToString(", ") { "${it.name}=Rp ${it.balance}" })
        }
        if (recentTxs.isNotEmpty()) {
            sb.appendLine("- 5 Transaksi Terakhir:")
            recentTxs.forEach { tx ->
                val sign = if (tx.type == TxType.INCOME) "+" else if (tx.type == TxType.EXPENSE) "-" else "~"
                sb.appendLine("  * ${tx.merchant}: $sign Rp ${tx.amount} (${tx.type}, ${Formatters.dateTime(tx.occurredAt)})")
            }
        }
        if (nfcCards.isNotEmpty()) {
            sb.appendLine("- Kartu NFC/e-Money Tersimpan: " + nfcCards.joinToString(", ") { c ->
                val bal = c.lastBalanceRupiah?.let { "Rp $it" } ?: "tanpa saldo chip"
                "${c.alias} ($bal)"
            })
        }
        sb.appendLine(
            "- Status Quantum Shield VPN: ${if (vpnState.isRunning) "AKTIF (${vpnState.activeKind.shortBadge}, ${vpnState.appScope.label}, ${vpnState.blockedQueries} pelacak diblokir)" else "NONAKTIF"}"
        )
        sb.appendLine(
            "- Pengaturan Aplikasi: Mode Privasi=${if (app.preferences.hideBalances.value) "Sembunyi" else "Tampil"}, " +
                "Tema=${app.preferences.themeMode.value.name}, " +
                "Deteksi Notif Bank=${if (app.preferences.autoNotifFinanceEnabled.value) "AKTIF" else "NONAKTIF"}, " +
                "Deteksi Email Bank=${if (app.preferences.autoEmailFinanceEnabled.value) "AKTIF" else "NONAKTIF"} " +
                "(IMAP=${if (app.preferences.emailImapConfigured.value) "Siap" else "Belum diatur"})"
        )
        if (activeReminders.isNotEmpty()) {
            sb.appendLine("- Pengingat & Tagihan Mendatang:")
            activeReminders.forEach { r ->
                val billAmt = r.billAmount ?: 0L
                val billStr = if (r.isBill && billAmt > 0L) " (Tagihan Rp $billAmt)" else ""
                sb.appendLine("  * ${r.title}$billStr · ${Formatters.dateTime(r.triggerAtEpochMs)}")
            }
        }

        val events = calTodo.optJSONArray("calendar_today_tomorrow")
        if (events != null && events.length() > 0) {
            sb.appendLine("- Google Calendar (Hari Ini & Besok):")
            for (i in 0 until events.length()) {
                val e = events.getJSONObject(i)
                sb.appendLine("  * ${e.optString("day")} ${e.optString("time")}: ${e.optString("title")}")
            }
        } else {
            sb.appendLine("- Google Calendar (Hari Ini & Besok): Kosong / izin kalender belum aktif.")
        }

        val todos = calTodo.optJSONArray("active_todos")
        if (todos != null && todos.length() > 0) {
            sb.appendLine("- To-Do Aktif:")
            for (i in 0 until minOf(todos.length(), 6)) {
                val t = todos.getJSONObject(i)
                sb.appendLine("  * ${t.optString("title")} (${t.optString("project")}, ${t.optString("due")})")
            }
        } else {
            sb.appendLine("- To-Do Aktif: Kosong.")
        }

        sb.appendLine(
            "- Gym & Huawei Health: ${gym.optInt("workouts_this_week")} sesi minggu ini, " +
                "Langkah hari ini ${gym.optInt("today_steps_watch")}, Kalori ${gym.optInt("today_calories_watch")} kkal, " +
                "Tidur ${gym.optInt("today_sleep_minutes")} menit (skor ${gym.optInt("today_sleep_score")}), " +
                "Resting HR ${gym.optInt("today_resting_hr")} bpm, SpO2 ${gym.optInt("today_spo2")}%, Stres ${gym.optInt("today_stress")}."
        )
        val hotMemoryBlock = PersonalAssistantMemory.buildHotWorkingMemoryPrompt(allMemories)
        if (hotMemoryBlock.isNotBlank()) {
            sb.appendLine(hotMemoryBlock)
        }
        val learnedBlock = SystemLearningEngine.buildLearnedPatternsPromptBlock()
        if (learnedBlock.isNotBlank()) {
            sb.appendLine(learnedBlock)
        }
        val allJdihDocs = runCatching { app.database.workDao().getAllJdihDocumentsSnapshot() }.getOrDefault(emptyList())
        val allEmployees = runCatching { app.database.workDao().getAllEmployeesSnapshot() }.getOrDefault(emptyList())
        val jdihCount = allJdihDocs.size
        val empCount = allEmployees.size
        val pendingConfirmCount = runCatching {
            app.database.financeDao().getAllSkippedNotificationsSnapshot()
                .count { com.personal.lifeos.data.FinanceCategoryCatalog.isPendingConfirmation(it) }
        }.getOrDefault(0)
        sb.appendLine(
            "- Status Work OS & Antrean: $jdihCount Dokumen JDIH, $empCount Data Pegawai, " +
                "Notion=${if (app.preferences.notionConfigured.value) "Terhubung" else "Belum diatur"}, " +
                "Antrean Konfirmasi Keuangan=$pendingConfirmCount item."
        )
        if (incomingUserMessage.isNotBlank()) {
            val decoded = PersonalAssistantMemory.decodeShorthandMatches(incomingUserMessage, allMemories)
            if (decoded.isNotEmpty()) {
                sb.appendLine("DEKODE OTOMATIS ISTILAH/PANGGILAN PADA PESAN INI:")
                decoded.forEach { d ->
                    val ctx = if (d.context.isNotBlank()) " (${d.context})" else ""
                    sb.appendLine("- [${d.type.label}] ${d.key} => ${d.meaning}$ctx")
                }
            }

            // Auto-RAG Data Pegawai Work OS: jika pesan menyebut nama orang/unit, langsung sertakan kecocokan
            if (allEmployees.isNotEmpty()) {
                val stopWords = setOf(
                    "siapa", "itu", "yang", "apa", "dari", "dan", "untuk", "saya", "aku", "kamu", "anda",
                    "bagaimana", "gimana", "berapa", "tentang", "ada", "bisa", "tolong", "cari", "data",
                    "pegawai", "nama", "ini", "dengan", "pada", "atau", "yang", "adalah", "dimana", "mana",
                    "cek", "lihat", "info", "profil", "detail", "apakah", "sudah", "belum", "semua", "daftar"
                )
                val tokens = incomingUserMessage.lowercase(Locale.ROOT)
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 3 && it !in stopWords }
                    .distinct()
                if (tokens.isNotEmpty()) {
                    val empMatches = allEmployees.mapNotNull { e ->
                        val hayName = e.nama.lowercase(Locale.ROOT)
                        val hayMeta = "${e.kedudukan} ${e.kategori} ${e.rumpun} ${e.tingkat} ${e.kelUker} ${e.status}".lowercase(Locale.ROOT)
                        var score = 0
                        for (t in tokens) {
                            score += when {
                                hayName.contains(t) -> 3
                                hayMeta.contains(t) -> 1
                                else -> 0
                            }
                        }
                        if (score >= 3) Pair(score, e) else null
                    }.sortedByDescending { it.first }.take(5)
                    if (empMatches.isNotEmpty()) {
                        sb.appendLine("KECOCOKAN OTOMATIS DATA PEGAWAI WORK OS:")
                        empMatches.forEach { (_, e) ->
                            sb.appendLine(
                                "- [No.${e.orderNo}] ${e.nama} | Kedudukan: ${e.kedudukan} | Kategori: ${e.kategori} | " +
                                    "Rumpun: ${e.rumpun} | Tingkat: ${e.tingkat} | Kel Uker: ${e.kelUker} | Status: ${e.status}"
                            )
                        }
                    }
                }
            }

            // Auto-RAG JDIH Work OS: langsung sertakan potongan pasal relevan jika cocok
            if (allJdihDocs.isNotEmpty()) {
                val allChunks = runCatching { app.database.workDao().getAllJdihChunksSnapshot() }.getOrDefault(emptyList())
                val jdihHits = com.personal.lifeos.work.JdihDocumentProcessor.searchRelevantChunks(
                    incomingUserMessage,
                    allJdihDocs,
                    allChunks,
                    limit = 3
                )
                if (jdihHits.isNotEmpty()) {
                    sb.appendLine("KUTIPAN OTOMATIS JDIH WORK OS RELEVAN:")
                    jdihHits.forEach { hit ->
                        val d = hit.document
                        sb.appendLine(
                            "- [${d.docType} No. ${d.docNumber}/${d.docYear}: ${d.title} | ${hit.chunk.heading}] " +
                                hit.chunk.content.replace('\n', ' ').take(400)
                        )
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    suspend fun execute(name: String, args: JSONObject): Pair<JSONObject, String?> {
        SystemLearningEngine.evaluateTieredGuardrail(name, args)?.let { (title, detail) ->
            val approvedArgs = JSONObject(args.toString()).put("confirmed_by_user", true)
            SystemLearningEngine.requestApproval(
                PendingAgentApproval(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    detail = detail,
                    toolName = name,
                    argsJson = approvedArgs.toString()
                )
            )
            return JSONObject()
                .put("status", "awaiting_user_approval")
                .put("message", "Aksi sensitif ditahan oleh Guardrail Otonom Berjenjang. Kartu konfirmasi 1-ketuk telah ditampilkan di layar pengguna.") to null
        }

        return when (name) {
            "add_transaction" -> handleAddTransaction(args)
            "get_finance_summary" -> handleGetFinanceSummary() to null
            "add_todo" -> handleAddTodo(args)
            "get_todos_and_calendar" -> handleGetTodosAndCalendar() to null
            "add_reminder" -> handleAddReminder(args)
            "get_gym_summary" -> handleGetGymSummary() to null
            "complete_todo" -> handleCompleteTodo(args)
            "modify_last_transaction" -> handleModifyLastTransaction(args)
            "save_memory" -> handleSaveMemory(args)
            "add_calendar_event" -> handleAddCalendarEvent(args)
            "add_note" -> handleAddNote(args)
            "set_wallet_balance" -> handleSetWalletBalance(args)
            "set_expense_limit" -> handleSetExpenseLimit(args)
            "add_nutrition_log" -> handleAddNutritionLog(args)
            "log_body_weight" -> handleLogBodyWeight(args)
            "toggle_habit" -> handleToggleHabit(args)
            "add_saving_goal" -> handleAddSavingGoal(args)
            "control_quantum_shield" -> handleControlQuantumShield(args)
            "control_app_settings" -> handleControlAppSettings(args)
            "get_detailed_finance_report" -> handleGetDetailedFinanceReport(args) to null
            "trigger_cloud_sync" -> handleTriggerCloudSync()
            "search_transactions" -> handleSearchTransactions(args) to null
            "update_or_delete_transaction" -> handleUpdateOrDeleteTransaction(args)
            "manage_todo" -> handleManageTodo(args)
            "manage_note" -> handleManageNote(args)
            "manage_reminder" -> handleManageReminder(args)
            "set_category_budget" -> handleSetCategoryBudget(args)
            "add_wallet" -> handleAddWallet(args)
            "settle_receivable" -> handleSettleReceivable(args)
            "control_finance_detection" -> handleControlFinanceDetection(args)
            "navigate_app_screen" -> handleNavigateAppScreen(args)
            "read_system_status" -> handleReadSystemStatus() to null
            "save_personal_glossary" -> handleSavePersonalGlossary(args)
            "search_personal_memory" -> handleSearchPersonalMemory(args) to null
            "get_personal_briefing" -> handleGetPersonalBriefing() to null
            "web_search_google" -> handleWebSearchGoogle(args)
            "search_jdih_work" -> handleSearchJdihWork(args) to null
            "search_employees_work" -> handleSearchEmployeesWork(args) to null
            "sync_notion_work" -> handleSyncNotionWork()
            "list_pending_confirmations" -> handleListPendingConfirmations() to null
            "confirm_pending_transaction" -> handleConfirmPendingTransaction(args)
            "batch_confirm_pending_transactions" -> handleBatchConfirmPendingTransactions(args)
            "open_hybrid_scanner" -> handleOpenHybridScanner(args)
            "orchestrate_dynamic_workout" -> handleOrchestrateDynamicWorkout(args)
            else -> JSONObject().put("error", "Unknown tool: $name") to null
        }.also { (_, badge) ->
            if (!badge.isNullOrBlank()) {
                runCatching { LifeOsWidgetProvider.refreshAll(app.applicationContext) }
            }
        }
    }

    private fun handleControlQuantumShield(args: JSONObject): Pair<JSONObject, String?> {
        val action = args.optString("action", "").uppercase()
        val cfg = VpnConfigStore(app.applicationContext)

        val kindStr = args.optString("tunnel_kind", "").uppercase()
        if (kindStr.isNotBlank()) {
            runCatching { TunnelKind.valueOf(kindStr) }.getOrNull()?.let { cfg.setTunnelKind(it) }
        }
        val scopeStr = args.optString("app_scope", "").uppercase()
        if (scopeStr.isNotBlank()) {
            runCatching { AppGuardScope.valueOf(scopeStr) }.getOrNull()?.let { cfg.setAppScope(it) }
        }

        return when (action) {
            "STOP" -> {
                LifeOsVpnService.stop(app.applicationContext)
                JSONObject().put("status", "stopped") to "Quantum Shield dimatikan"
            }
            "START" -> {
                val prep = VpnService.prepare(app.applicationContext)
                if (prep != null) {
                    JSONObject().put(
                        "error",
                        "Izin VPN Android belum pernah diberikan. Buka ikon Perisai di pojok kanan atas lalu tekan Nyalakan sekali untuk memberi izin sistem."
                    ) to null
                } else {
                    LifeOsVpnService.start(app.applicationContext)
                    val modeLabel = cfg.getTunnelKind().shortBadge
                    JSONObject().put("status", "started").put("mode", modeLabel) to "Quantum Shield dinyalakan ($modeLabel)"
                }
            }
            "SET_MODE" -> {
                LifeOsVpnService.restartIfRunning(app.applicationContext)
                val desc = "${cfg.getTunnelKind().shortBadge} · ${cfg.getAppScope().label}"
                JSONObject().put("status", "updated").put("mode", desc) to "Mode Shield: $desc"
            }
            else -> JSONObject().put("error", "Aksi Quantum Shield tidak dikenal.") to null
        }
    }

    private fun handleControlAppSettings(args: JSONObject): Pair<JSONObject, String?> {
        val changes = mutableListOf<String>()
        if (args.has("hide_balances") && !args.isNull("hide_balances")) {
            val targetHide = args.optBoolean("hide_balances")
            if (app.preferences.hideBalances.value != targetHide) {
                app.preferences.togglePrivacyMode()
            }
            changes.add(if (targetHide) "Saldo disembunyikan" else "Saldo ditampilkan")
        }
        val themeStr = args.optString("theme_mode", "").uppercase()
        if (themeStr.isNotBlank()) {
            val pref = when (themeStr) {
                "DARK" -> ThemeModePref.DARK
                "LIGHT" -> ThemeModePref.LIGHT
                else -> ThemeModePref.SYSTEM
            }
            app.preferences.setThemeMode(pref)
            changes.add("Tema ${pref.name}")
        }
        if (changes.isEmpty()) {
            return JSONObject().put("error", "Tidak ada pengaturan yang diubah.") to null
        }
        val summary = changes.joinToString(" · ")
        return JSONObject().put("status", "ok").put("summary", summary) to summary
    }

    private suspend fun handleGetDetailedFinanceReport(args: JSONObject): JSONObject {
        val period = args.optString("period", "MONTH").uppercase()
        val catQuery = args.optString("category_query", "").trim().lowercase()
        val walletQuery = args.optString("wallet_query", "").trim().lowercase()

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val monthStart = today.withDayOfMonth(1)

        val wallets = app.repository.getWalletsSnapshot().associateBy { it.id }
        val categories = app.repository.categories.first().associateBy { it.id }
        val allTxs = app.repository.getAllTransactionsSnapshot()

        val filtered = allTxs.filter { tx ->
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            val matchDate = when (period) {
                "TODAY" -> d == today
                "WEEK" -> !d.isBefore(weekStart)
                else -> !d.isBefore(monthStart)
            }
            val wName = wallets[tx.walletId]?.name?.lowercase().orEmpty()
            val cName = categories[tx.categoryId]?.name?.lowercase().orEmpty()
            val matchCat = catQuery.isBlank() || cName.contains(catQuery) || tx.categoryId.lowercase().contains(catQuery) || tx.merchant.lowercase().contains(catQuery)
            val matchWallet = walletQuery.isBlank() || wName.contains(walletQuery) || tx.walletId.lowercase().contains(walletQuery)
            matchDate && matchCat && matchWallet
        }

        val totalExpense = filtered.filter { it.type == TxType.EXPENSE }.sumOf { it.amount }
        val totalIncome = filtered.filter { it.type == TxType.INCOME }.sumOf { it.amount }
        val itemsArr = JSONArray()
        filtered.take(15).forEach { tx ->
            itemsArr.put(
                JSONObject()
                    .put("merchant", tx.merchant)
                    .put("amount", tx.amount)
                    .put("type", tx.type)
                    .put("wallet", wallets[tx.walletId]?.name ?: tx.walletId)
                    .put("category", categories[tx.categoryId]?.name ?: tx.categoryId)
                    .put("time", Formatters.dateTime(tx.occurredAt))
            )
        }
        return JSONObject()
            .put("period", period)
            .put("matched_count", filtered.size)
            .put("total_expense", totalExpense)
            .put("total_income", totalIncome)
            .put("transactions", itemsArr)
    }

    private suspend fun handleTriggerCloudSync(): Pair<JSONObject, String?> {
        if (!app.preferences.supabaseConfigured.value) {
            return JSONObject().put("error", "Sinkronisasi Supabase Cloud belum diatur di menu Sistem.") to null
        }
        val res = SupabaseSyncManager.syncNow(app)
        return res.fold(
            onSuccess = { report ->
                JSONObject().put("status", "ok").put("detail", report.toString()) to "Sinkron Cloud selesai"
            },
            onFailure = { err ->
                JSONObject().put("error", err.message ?: "Sinkronisasi Cloud gagal.") to null
            }
        )
    }

    private suspend fun handleCompleteTodo(args: JSONObject): Pair<JSONObject, String?> {
        val q = args.optString("title_query", "").trim().lowercase()
        val active = app.productivityRepository.todos.first().filter { !it.isCompleted }
        val match = active.firstOrNull { it.title.lowercase().contains(q) } ?: active.firstOrNull()
            ?: return JSONObject().put("error", "Tidak ada tugas aktif yang cocok.") to null
        app.productivityRepository.toggleTodoCompleted(match)
        return JSONObject().put("status", "ok").put("completed", match.title) to "Selesai: ${match.title}"
    }

    private suspend fun handleModifyLastTransaction(args: JSONObject): Pair<JSONObject, String?> {
        val latest = app.repository.getAllTransactionsSnapshot().firstOrNull()
            ?: return JSONObject().put("error", "Belum ada transaksi untuk diubah.") to null
        return when (args.optString("action").uppercase()) {
            "DELETE" -> {
                app.repository.deleteTransaction(latest.id)
                JSONObject().put("status", "deleted").put("merchant", latest.merchant) to "Dihapus: ${latest.merchant}"
            }
            "CONVERT_TRANSFER" -> {
                app.repository.convertToInternalTransfer(latest.id)
                JSONObject().put("status", "converted_transfer") to "Diubah ke Transfer Internal"
            }
            "CONVERT_RECEIVABLE" -> {
                val who = args.optString("person_or_note", latest.merchant).ifBlank { latest.merchant }
                app.repository.updateTransaction(latest.copy(type = TxType.RECEIVABLE, merchant = who))
                JSONObject().put("status", "converted_receivable").put("person", who) to "Talangan: $who"
            }
            "CONVERT_INCOME" -> {
                app.repository.updateTransaction(latest.copy(type = TxType.INCOME, categoryId = "cat_income"))
                JSONObject().put("status", "converted_income").put("merchant", latest.merchant) to "Diubah ke Pemasukan: ${latest.merchant}"
            }
            else -> JSONObject().put("error", "Aksi tidak dikenal.") to null
        }
    }

    private suspend fun handleAddCalendarEvent(args: JSONObject): Pair<JSONObject, String?> {
        val title = args.optString("title", "").trim()
        if (title.isEmpty()) return JSONObject().put("error", "Judul acara kosong.") to null
        val daysFromToday = args.optInt("days_from_today", 0).coerceIn(0, 365)
        val startHour = args.optInt("start_hour", 9).coerceIn(0, 23)
        val startMin = args.optInt("start_minute", 0).coerceIn(0, 59)
        val durationMin = args.optInt("duration_minutes", 60).coerceIn(15, 480)
        val location = args.optString("location", "").trim()
        val desc = args.optString("description", "").trim()

        val zone = ZoneId.systemDefault()
        val date = LocalDate.now(zone).plusDays(daysFromToday.toLong())
        val startMs = date.atTime(LocalTime.of(startHour, startMin)).atZone(zone).toInstant().toEpochMilli()
        val endMs = startMs + durationMin * 60_000L

        val res = GoogleCalendarBridge.insertEvent(
            context = app.applicationContext,
            title = title,
            description = desc,
            location = location,
            startMs = startMs,
            endMs = endMs
        )
        return res.fold(
            onSuccess = {
                JSONObject().put("status", "ok").put("title", title).put("time", Formatters.dateTime(startMs)) to
                    "Google Calendar: $title (${Formatters.dateTime(startMs)})"
            },
            onFailure = { err ->
                JSONObject().put("error", err.message ?: "Izin tulis Google Calendar belum aktif.") to null
            }
        )
    }

    private suspend fun handleAddNote(args: JSONObject): Pair<JSONObject, String?> {
        val title = args.optString("title", "").trim()
        val content = args.optString("content", "").trim()
        if (title.isEmpty() && content.isEmpty()) return JSONObject().put("error", "Isi catatan kosong.") to null
        val folder = args.optString("folder", "Pribadi").ifBlank { "Pribadi" }
        val isPinned = args.optBoolean("is_pinned", false)
        val saved = app.productivityRepository.saveNote(
            title = title.ifBlank { content.take(40) },
            content = content,
            folder = folder,
            isPinned = isPinned
        )
        return JSONObject().put("status", "ok").put("title", saved.title).put("folder", saved.folder) to
            "Catatan: ${saved.title} (${saved.folder})"
    }

    private suspend fun handleSetWalletBalance(args: JSONObject): Pair<JSONObject, String?> {
        val wallets = app.repository.getWalletsSnapshot()
        val req = args.optString("wallet_name", "").lowercase().trim()
        val wallet = wallets.firstOrNull {
            it.name.lowercase().contains(req) || it.id.equals(req, ignoreCase = true)
        } ?: return JSONObject().put("error", "Dompet '$req' tidak ditemukan.") to null
        val newBalance = args.optLong("new_balance", -1L)
        if (newBalance < 0L) return JSONObject().put("error", "Nominal saldo tidak valid.") to null
        val diff = kotlin.math.abs(newBalance - wallet.balance)
        if (diff >= SystemLearningEngine.GUARDRAIL_AMOUNT_THRESHOLD && !args.optBoolean("confirmed_by_user", false)) {
            val approvedArgs = JSONObject(args.toString()).put("confirmed_by_user", true)
            SystemLearningEngine.requestApproval(
                PendingAgentApproval(
                    id = UUID.randomUUID().toString(),
                    title = "Konfirmasi Ubah Saldo Besar (${wallet.name})",
                    detail = "Ubah saldo ${wallet.name} dari ${Formatters.rupiah(wallet.balance)} menjadi ${Formatters.rupiah(newBalance)}?",
                    toolName = "set_wallet_balance",
                    argsJson = approvedArgs.toString()
                )
            )
            return JSONObject()
                .put("status", "awaiting_user_approval")
                .put("message", "Perubahan saldo >= Rp 1.000.000 membutuhkan 1 klik persetujuan pengguna di kartu konfirmasi.") to null
        }
        app.repository.setWalletBalance(wallet.id, newBalance)
        return JSONObject().put("status", "ok").put("wallet", wallet.name).put("balance", newBalance) to
            "Saldo ${wallet.name} -> ${Formatters.rupiah(newBalance)}"
    }

    private suspend fun handleSetExpenseLimit(args: JSONObject): Pair<JSONObject, String?> {
        val period = args.optString("period", "WEEKLY").uppercase()
        val amount = args.optLong("amount", 0L)
        if (amount <= 0L) return JSONObject().put("error", "Target nominal harus lebih dari 0.") to null
        return if (period == "MONTHLY") {
            app.preferences.setMonthlyExpenseLimit(amount)
            JSONObject().put("status", "ok").put("monthly_limit", amount) to
                "Target Bulanan -> ${Formatters.rupiah(amount)}"
        } else {
            app.preferences.setWeeklyExpenseLimit(amount)
            JSONObject().put("status", "ok").put("weekly_limit", amount) to
                "Target Mingguan -> ${Formatters.rupiah(amount)}"
        }
    }

    private suspend fun handleAddNutritionLog(args: JSONObject): Pair<JSONObject, String?> {
        val food = args.optString("food_name", "").trim()
        if (food.isEmpty()) return JSONObject().put("error", "Nama makanan kosong.") to null
        val calories = args.optInt("calories_kcal", 0).coerceAtLeast(0)
        val protein = args.optInt("protein_grams", 0).coerceAtLeast(0)
        app.gymRepository.addNutritionLog(food, calories, protein)
        return JSONObject().put("status", "ok").put("food", food).put("protein", protein).put("calories", calories) to
            "Nutrisi: $food (${protein}g protein · $calories kkal)"
    }

    private suspend fun handleLogBodyWeight(args: JSONObject): Pair<JSONObject, String?> {
        val weight = args.optDouble("weight_kg", 0.0)
        if (weight !in 20.0..300.0) return JSONObject().put("error", "Berat badan tidak valid.") to null
        val bodyFat = if (args.has("body_fat_percent") && !args.isNull("body_fat_percent")) {
            args.optDouble("body_fat_percent", -1.0).takeIf { it in 3.0..60.0 }
        } else null
        val notes = args.optString("notes", "Dicatat via Personal AI")
        app.gymRepository.logBodyMetric(weight, bodyFat, notes)
        return JSONObject().put("status", "ok").put("weight_kg", weight) to
            "Berat Badan: $weight kg"
    }

    private suspend fun handleToggleHabit(args: JSONObject): Pair<JSONObject, String?> {
        val q = args.optString("habit_query", "").trim().lowercase()
        val habits = app.productivityRepository.habits.first()
        val match = habits.firstOrNull { q.isNotBlank() && it.title.lowercase().contains(q) }
            ?: return JSONObject().put("error", "Habit '$q' tidak ditemukan.") to null
        val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
        app.productivityRepository.toggleHabitToday(match.id, todayIso)
        return JSONObject().put("status", "ok").put("habit", match.title) to
            "Habit diperbarui: ${match.title}"
    }

    private suspend fun handleAddSavingGoal(args: JSONObject): Pair<JSONObject, String?> {
        val title = args.optString("title", "").trim()
        val target = args.optLong("target_amount", 0L)
        val allocated = args.optLong("allocated_amount", 0L).coerceAtLeast(0L)
        if (title.isEmpty() || target <= 0L) return JSONObject().put("error", "Judul dan target tabungan wajib diisi.") to null
        app.repository.saveSavingGoal(null, title, target, allocated, "brimo")
        return JSONObject().put("status", "ok").put("title", title).put("target", target) to
            "Kantong Tabungan: $title (${Formatters.rupiah(target)})"
    }

    private suspend fun handleSaveMemory(args: JSONObject): Pair<JSONObject, String?> {
        val fact = args.optString("fact", "").trim()
        if (fact.isEmpty()) return JSONObject().put("error", "Fakta kosong.") to null
        app.database.aiAndReceiptDao().insertMemory(
            AiMemoryEntity(id = UUID.randomUUID().toString(), fact = fact)
        )
        return JSONObject().put("status", "saved").put("fact", fact) to "Memori disimpan"
    }

    private suspend fun handleAddTransaction(args: JSONObject): Pair<JSONObject, String?> {
        val wallets = app.repository.getWalletsSnapshot()
        val reqWallet = args.optString("wallet_name", "cash").lowercase()
        val wallet = wallets.firstOrNull {
            it.name.lowercase().contains(reqWallet) || it.id.equals(reqWallet, ignoreCase = true)
        } ?: wallets.firstOrNull { it.id == "cash" } ?: wallets.first()

        val targetName = args.optString("target_wallet_name", "").lowercase()
        val targetWallet = if (targetName.isNotBlank()) {
            wallets.firstOrNull { it.name.lowercase().contains(targetName) || it.id == targetName }
        } else null

        val amount = args.optLong("amount", 0L)
        if (amount <= 0L) return JSONObject().put("error", "Nominal harus lebih dari 0.") to null

        val type = args.optString("type", TxType.EXPENSE).uppercase()
        val rawCat = args.optString("category_id", if (type == TxType.INCOME) "cat_income" else "cat_food")
        val catId = if (type == TxType.INCOME) "cat_income" else FinanceCategoryCatalog.normalizeCategoryId(rawCat)
        val merchant = args.optString("merchant", "Transaksi AI").ifBlank { "Transaksi AI" }
        val note = args.optString("note", "")

        val saved = app.repository.addTransaction(
            walletId = wallet.id,
            targetWalletId = targetWallet?.id,
            categoryId = catId,
            amount = amount,
            type = type,
            merchant = merchant,
            note = note,
            source = TxSource.MANUAL
        )

        val sign = if (type == TxType.INCOME) "+" else if (type == TxType.EXPENSE) "-" else ""
        val badge = "Keuangan: $sign${Formatters.rupiah(saved.amount)} (${wallet.name} · ${saved.merchant})"
        return JSONObject()
            .put("status", "ok")
            .put("wallet", wallet.name)
            .put("amount", saved.amount)
            .put("merchant", saved.merchant) to badge
    }

    private suspend fun handleGetFinanceSummary(): JSONObject {
        val wallets = app.repository.getWalletsSnapshot()
        val txs = app.repository.getAllTransactionsSnapshot()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val nowYm = YearMonth.now(zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)

        var todayExp = 0L
        var weekExp = 0L
        var monthExp = 0L
        var monthInc = 0L
        for (tx in txs) {
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            val ym = YearMonth.from(d)
            if (tx.type == TxType.EXPENSE) {
                if (d == today) todayExp += tx.amount
                if (!d.isBefore(weekStart) && !d.isAfter(weekEnd)) weekExp += tx.amount
                if (ym == nowYm) monthExp += tx.amount
            } else if (tx.type == TxType.INCOME && ym == nowYm) {
                monthInc += tx.amount
            }
        }

        val wArr = JSONArray()
        wallets.forEach { w ->
            wArr.put(JSONObject().put("name", w.name).put("balance", w.balance))
        }

        val weeklyLimit = app.preferences.weeklyExpenseLimit.value
        val monthlyLimit = app.preferences.monthlyExpenseLimit.value

        return JSONObject()
            .put("total_balance", wallets.sumOf { it.balance })
            .put("today_expense", todayExp)
            .put("week_expense", weekExp)
            .put("weekly_limit", weeklyLimit)
            .put("weekly_remaining", weeklyLimit - weekExp)
            .put("month_expense", monthExp)
            .put("monthly_limit", monthlyLimit)
            .put("monthly_remaining", monthlyLimit - monthExp)
            .put("month_income", monthInc)
            .put("wallets", wArr)
    }

    private suspend fun handleAddTodo(args: JSONObject): Pair<JSONObject, String?> {
        val title = args.optString("title", "").trim()
        if (title.isEmpty()) return JSONObject().put("error", "Judul tugas kosong.") to null

        val project = args.optString("project", "Pribadi")
        val priority = args.optInt("priority", 0).coerceIn(0, 2)
        val daysFromToday = args.optInt("days_from_today", 0)
        val zone = ZoneId.systemDefault()
        val dueDate = if (daysFromToday >= 0) LocalDate.now(zone).plusDays(daysFromToday.toLong()) else null
        val dueMs = dueDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()

        val blockHour = if (args.has("time_block_hour") && !args.isNull("time_block_hour")) {
            args.optInt("time_block_hour", -1).takeIf { it in 0..23 }
        } else null
        val blockMs = if (dueDate != null && blockHour != null) {
            dueDate.atTime(LocalTime.of(blockHour, 0)).atZone(zone).toInstant().toEpochMilli()
        } else null

        app.productivityRepository.saveTodo(
            title = title,
            project = project,
            priority = priority,
            dueDateEpochMs = dueMs,
            timeBlockStartEpochMs = blockMs
        )
        return JSONObject().put("status", "ok").put("title", title) to "To-Do: $title ($project)"
    }

    private suspend fun handleGetTodosAndCalendar(): JSONObject {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()

        val todos = app.productivityRepository.todos.first().filter { !it.isCompleted }.take(10)
        val events = GoogleCalendarBridge.queryEventsInRange(app.applicationContext, startMs, endMs).take(10)

        val todoArr = JSONArray()
        todos.forEach { t ->
            todoArr.put(
                JSONObject()
                    .put("title", t.title)
                    .put("project", t.project)
                    .put("due", t.dueDateEpochMs?.let { Formatters.dayHeader(it) } ?: "Inbox")
            )
        }

        val evArr = JSONArray()
        events.forEach { e ->
            evArr.put(
                JSONObject()
                    .put("title", e.title)
                    .put("day", Formatters.dayHeader(e.startMs))
                    .put("time", if (e.allDay) "Seharian" else Formatters.timeOnly(e.startMs))
            )
        }

        return JSONObject().put("active_todos", todoArr).put("calendar_today_tomorrow", evArr)
    }

    private suspend fun handleAddReminder(args: JSONObject): Pair<JSONObject, String?> {
        val title = args.optString("title", "").trim()
        if (title.isEmpty()) return JSONObject().put("error", "Judul reminder kosong.") to null
        val hours = args.optDouble("hours_from_now", 1.0).coerceAtLeast(0.05)
        val triggerAt = System.currentTimeMillis() + (hours * 3_600_000.0).toLong()
        val isAlarm = args.optBoolean("is_high_alarm", false)
        val isBill = args.optBoolean("is_bill", false)
        val billAmount = if (isBill) args.optLong("bill_amount", 0L).takeIf { it > 0L } else null

        app.productivityRepository.saveReminder(
            title = title,
            triggerAtEpochMs = triggerAt,
            isHighPriorityAlarm = isAlarm,
            isBill = isBill,
            billAmount = billAmount
        )
        return JSONObject().put("status", "ok").put("title", title) to "Reminder: $title (${Formatters.dateTime(triggerAt)})"
    }

    private suspend fun handleGetGymSummary(): JSONObject {
        val sessions = app.gymRepository.sessions.first()
        val wearable = app.gymRepository.wearableActivities.first()
        val dailyHealth = app.gymRepository.dailyHealthSummaries.first()
        val goals = app.gymRepository.goals.first()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        val weekSessions = sessions.count {
            !Instant.ofEpochMilli(it.performedAtEpochMs).atZone(zone).toLocalDate().isBefore(weekStart)
        } + wearable.count {
            !Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zone).toLocalDate().isBefore(weekStart)
        }

        val todayHealth = dailyHealth.firstOrNull { it.dateIso == today.toString() }
        val goalsArr = JSONArray()
        goals.forEach { g ->
            goalsArr.put(
                JSONObject()
                    .put("title", g.title)
                    .put("current", g.currentValue)
                    .put("target", g.targetValue)
                    .put("unit", g.unit)
            )
        }

        return JSONObject()
            .put("workouts_this_week", weekSessions)
            .put("today_steps_watch", todayHealth?.steps ?: 0)
            .put("today_calories_watch", todayHealth?.caloriesKcal ?: 0)
            .put("today_sleep_minutes", todayHealth?.sleepMinutes ?: 0)
            .put("today_sleep_score", todayHealth?.sleepScore ?: 0)
            .put("today_resting_hr", todayHealth?.restingHrBpm ?: 0)
            .put("today_spo2", todayHealth?.spo2Percent ?: 0)
            .put("today_stress", todayHealth?.stressScore ?: 0)
            .put("goals", goalsArr)
    }

    private suspend fun handleSearchTransactions(args: JSONObject): JSONObject {
        val query = args.optString("query", "").trim().lowercase()
        val walletQuery = args.optString("wallet_query", "").trim().lowercase()
        val limit = args.optInt("limit", 12).coerceIn(1, 30)

        val wallets = app.repository.getWalletsSnapshot().associateBy { it.id }
        val all = app.repository.getAllTransactionsSnapshot()
        val matched = all.filter { tx ->
            val wName = wallets[tx.walletId]?.name?.lowercase().orEmpty()
            val qOk = query.isBlank() ||
                tx.merchant.lowercase().contains(query) ||
                tx.note.lowercase().contains(query) ||
                tx.categoryId.lowercase().contains(query)
            val wOk = walletQuery.isBlank() ||
                wName.contains(walletQuery) ||
                tx.walletId.lowercase().contains(walletQuery)
            qOk && wOk
        }.take(limit)

        val arr = JSONArray()
        matched.forEach { tx ->
            arr.put(
                JSONObject()
                    .put("id", tx.id)
                    .put("merchant", tx.merchant)
                    .put("amount", tx.amount)
                    .put("type", tx.type)
                    .put("wallet", wallets[tx.walletId]?.name ?: tx.walletId)
                    .put("category_id", tx.categoryId)
                    .put("note", tx.note)
                    .put("date", Formatters.dateTime(tx.occurredAt))
            )
        }
        return JSONObject()
            .put("count", matched.size)
            .put("transactions", arr)
    }

    private suspend fun handleUpdateOrDeleteTransaction(args: JSONObject): Pair<JSONObject, String?> {
        val action = args.optString("action", "UPDATE").uppercase()
        val txId = args.optString("transaction_id", "").trim()
        val merchantQuery = args.optString("merchant_query", "").trim().lowercase()

        val all = app.repository.getAllTransactionsSnapshot()
        val target = when {
            txId.isNotBlank() -> all.firstOrNull { it.id == txId }
            merchantQuery.isNotBlank() -> all.firstOrNull {
                it.merchant.lowercase().contains(merchantQuery) || it.note.lowercase().contains(merchantQuery)
            }
            else -> all.firstOrNull()
        } ?: return JSONObject().put("error", "Transaksi yang diminta tidak ditemukan.") to null

        if (action == "DELETE") {
            app.repository.deleteTransaction(target.id)
            return JSONObject()
                .put("status", "deleted")
                .put("merchant", target.merchant)
                .put("amount", target.amount) to "Hapus transaksi: ${target.merchant} (${Formatters.rupiah(target.amount)})"
        }

        val updated = target.copy(
            amount = args.optLong("new_amount", target.amount).takeIf { it > 0L } ?: target.amount,
            merchant = args.optString("new_merchant", "").trim().ifBlank { target.merchant },
            type = args.optString("new_type", "").trim().uppercase().ifBlank { target.type },
            categoryId = args.optString("new_category_id", "").trim().ifBlank { target.categoryId },
            note = if (args.has("new_note")) args.optString("new_note", target.note) else target.note
        )
        app.repository.updateTransaction(updated)
        return JSONObject()
            .put("status", "updated")
            .put("id", updated.id)
            .put("merchant", updated.merchant)
            .put("amount", updated.amount)
            .put("type", updated.type) to "Ubah transaksi: ${updated.merchant} (${Formatters.rupiah(updated.amount)})"
    }

    private suspend fun handleManageTodo(args: JSONObject): Pair<JSONObject, String?> {
        val action = args.optString("action", "LIST").uppercase()
        val query = args.optString("query", "").trim().lowercase()
        val todos = app.productivityRepository.todos.first()

        if (action == "LIST") {
            val arr = JSONArray()
            todos.filter { !it.isCompleted }.take(15).forEach { t ->
                arr.put(JSONObject().put("id", t.id).put("title", t.title).put("project", t.project))
            }
            return JSONObject().put("active_todos", arr) to null
        }

        val target = todos.firstOrNull { !it.isCompleted && (query.isBlank() || it.title.lowercase().contains(query)) }
            ?: todos.firstOrNull { query.isNotBlank() && it.title.lowercase().contains(query) }
            ?: return JSONObject().put("error", "To-Do '$query' tidak ditemukan.") to null

        return when (action) {
            "COMPLETE" -> {
                if (!target.isCompleted) app.productivityRepository.toggleTodoCompleted(target)
                JSONObject().put("status", "completed").put("title", target.title) to "Selesai To-Do: ${target.title}"
            }
            "DELETE" -> {
                app.productivityRepository.deleteTodo(target.id)
                JSONObject().put("status", "deleted").put("title", target.title) to "Hapus To-Do: ${target.title}"
            }
            "RENAME" -> {
                val newTitle = args.optString("new_title", "").trim()
                if (newTitle.isBlank()) return JSONObject().put("error", "Judul baru kosong.") to null
                app.productivityRepository.saveTodo(
                    existingId = target.id,
                    title = newTitle,
                    notes = target.notes,
                    project = target.project,
                    priority = target.priority,
                    dueDateEpochMs = target.dueDateEpochMs
                )
                JSONObject().put("status", "renamed").put("title", newTitle) to "Ubah To-Do: $newTitle"
            }
            else -> JSONObject().put("error", "Aksi To-Do tidak dikenali.") to null
        }
    }

    private suspend fun handleManageNote(args: JSONObject): Pair<JSONObject, String?> {
        val action = args.optString("action", "SEARCH").uppercase()
        val query = args.optString("query", "").trim().lowercase()
        val notes = app.productivityRepository.notes.first()

        if (action == "SEARCH") {
            val matched = notes.filter {
                query.isBlank() || it.title.lowercase().contains(query) || it.content.lowercase().contains(query)
            }.take(8)
            val arr = JSONArray()
            matched.forEach { n ->
                arr.put(
                    JSONObject()
                        .put("id", n.id)
                        .put("title", n.title)
                        .put("folder", n.folder)
                        .put("pinned", n.isPinned)
                        .put("content", n.content.take(400))
                )
            }
            return JSONObject().put("notes", arr) to null
        }

        val target = notes.firstOrNull {
            query.isNotBlank() && (it.title.lowercase().contains(query) || it.content.lowercase().contains(query))
        } ?: return JSONObject().put("error", "Catatan '$query' tidak ditemukan.") to null

        return when (action) {
            "DELETE" -> {
                app.productivityRepository.deleteNote(target.id)
                JSONObject().put("status", "deleted").put("title", target.title) to "Hapus catatan: ${target.title}"
            }
            "TOGGLE_PIN" -> {
                app.productivityRepository.toggleNotePin(target)
                JSONObject().put("status", "toggled_pin").put("title", target.title) to "Pin catatan: ${target.title}"
            }
            "UPDATE" -> {
                val newContent = args.optString("new_content", "").trim()
                if (newContent.isBlank()) return JSONObject().put("error", "Isi baru kosong.") to null
                app.productivityRepository.saveNote(
                    existingId = target.id,
                    title = target.title,
                    content = newContent,
                    folder = target.folder,
                    isPinned = target.isPinned
                )
                JSONObject().put("status", "updated").put("title", target.title) to "Perbarui catatan: ${target.title}"
            }
            else -> JSONObject().put("error", "Aksi catatan tidak dikenali.") to null
        }
    }

    private suspend fun handleManageReminder(args: JSONObject): Pair<JSONObject, String?> {
        val action = args.optString("action", "LIST").uppercase()
        val query = args.optString("query", "").trim().lowercase()
        val reminders = app.productivityRepository.reminders.first()

        if (action == "LIST") {
            val arr = JSONArray()
            reminders.filter { !it.isCompleted }.take(12).forEach { r ->
                arr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("title", r.title)
                        .put("is_bill", r.isBill)
                        .put("bill_amount", r.billAmount ?: 0L)
                        .put("time", Formatters.dateTime(r.triggerAtEpochMs))
                )
            }
            return JSONObject().put("reminders", arr) to null
        }

        val target = reminders.firstOrNull { !it.isCompleted && (query.isBlank() || it.title.lowercase().contains(query)) }
            ?: reminders.firstOrNull { query.isNotBlank() && it.title.lowercase().contains(query) }
            ?: return JSONObject().put("error", "Reminder '$query' tidak ditemukan.") to null

        return when (action) {
            "COMPLETE" -> {
                app.productivityRepository.completeOrAdvanceReminder(target.id)
                JSONObject().put("status", "completed").put("title", target.title) to "Selesai Reminder: ${target.title}"
            }
            "DELETE" -> {
                app.productivityRepository.deleteReminder(target.id)
                JSONObject().put("status", "deleted").put("title", target.title) to "Hapus Reminder: ${target.title}"
            }
            else -> JSONObject().put("error", "Aksi reminder tidak dikenali.") to null
        }
    }

    private suspend fun handleSetCategoryBudget(args: JSONObject): Pair<JSONObject, String?> {
        val q = args.optString("category_query", "").trim().lowercase()
        val budget = args.optLong("monthly_budget", 0L).coerceAtLeast(0L)
        app.repository.ensureSeeded()
        val cats = app.repository.getCategoriesSnapshot()
        val target = cats.firstOrNull { it.name.lowercase().contains(q) || it.id.lowercase().contains(q) }
            ?: return JSONObject().put("error", "Kategori '$q' tidak ditemukan.") to null

        app.database.financeDao().upsertCategory(
            target.copy(monthlyBudget = budget, updatedAt = System.currentTimeMillis(), isDirtyForSync = true)
        )
        return JSONObject()
            .put("status", "ok")
            .put("category", target.name)
            .put("monthly_budget", budget) to "Budget ${target.name}: ${Formatters.rupiah(budget)}/bln"
    }

    private suspend fun handleAddWallet(args: JSONObject): Pair<JSONObject, String?> {
        val name = args.optString("name", "").trim()
        if (name.isBlank()) return JSONObject().put("error", "Nama dompet tidak boleh kosong.") to null
        val type = args.optString("wallet_type", "BANK").uppercase().takeIf { it in setOf("BANK", "EWALLET", "CASH") } ?: "BANK"
        val bal = args.optLong("initial_balance", 0L)
        app.repository.addCustomWallet(name, type, bal)
        return JSONObject()
            .put("status", "ok")
            .put("name", name)
            .put("type", type)
            .put("balance", bal) to "Dompet baru: $name (${Formatters.rupiah(bal)})"
    }

    private suspend fun handleSettleReceivable(args: JSONObject): Pair<JSONObject, String?> {
        val personQ = args.optString("person_query", "").trim().lowercase()
        val walletQ = args.optString("receiving_wallet", "mybca").trim().lowercase()
        val list = app.repository.receivables.first().filter { !it.isSettled }
        val target = list.firstOrNull {
            personQ.isBlank() || it.personName.lowercase().contains(personQ) || it.description.lowercase().contains(personQ)
        } ?: return JSONObject().put("error", "Talangan aktif untuk '$personQ' tidak ditemukan.") to null

        val wallets = app.repository.getWalletsSnapshot()
        val recvWallet = wallets.firstOrNull {
            it.id.equals(walletQ, ignoreCase = true) || it.name.lowercase().contains(walletQ)
        } ?: wallets.firstOrNull() ?: return JSONObject().put("error", "Dompet tujuan tidak ditemukan.") to null

        app.repository.settleReceivable(target.id, recvWallet.id)
        return JSONObject()
            .put("status", "settled")
            .put("person", target.personName)
            .put("amount", target.amount)
            .put("wallet", recvWallet.name) to "Talangan ${target.personName} lunas -> ${recvWallet.name}"
    }

    private suspend fun handleControlFinanceDetection(args: JSONObject): Pair<JSONObject, String?> {
        val changes = mutableListOf<String>()
        if (args.has("auto_notif_enabled")) {
            val enabled = args.optBoolean("auto_notif_enabled", true)
            app.preferences.setAutoNotifFinanceEnabled(enabled)
            changes.add("Notif Bank ${if (enabled) "ON" else "OFF"}")
        }
        if (args.has("auto_email_enabled")) {
            val enabled = args.optBoolean("auto_email_enabled", false)
            app.preferences.setAutoEmailFinanceEnabled(enabled)
            changes.add("Email Bank ${if (enabled) "ON" else "OFF"}")
        }
        var scanMsg = ""
        if (args.optBoolean("scan_imap_now", false)) {
            val res = BankEmailImapSync.syncInboxNow(app)
            scanMsg = res.fold(
                onSuccess = { it.summaryMessage },
                onFailure = { it.message ?: "Gagal pindai IMAP." }
            )
            changes.add("Scan IMAP")
        }
        val summary = changes.joinToString(" · ").ifBlank { "Status deteksi dicek" }
        return JSONObject()
            .put("status", "ok")
            .put("auto_notif_enabled", app.preferences.autoNotifFinanceEnabled.value)
            .put("auto_email_enabled", app.preferences.autoEmailFinanceEnabled.value)
            .put("imap_scan_result", scanMsg) to summary
    }

    private fun handleNavigateAppScreen(args: JSONObject): Pair<JSONObject, String?> {
        val dest = args.optString("destination", "DASHBOARD").trim().uppercase()
        AiNavigationBus.navigateTo(dest)
        return JSONObject().put("status", "navigated").put("destination", dest) to "Buka layar: $dest"
    }

    private fun handleReadSystemStatus(): JSONObject {
        val vpn = VpnStateHolder.state.value
        val nfcCount = runCatching { NfcCardStore(app.applicationContext).loadAll().size }.getOrDefault(0)
        return JSONObject()
            .put("auto_notif_finance", app.preferences.autoNotifFinanceEnabled.value)
            .put("auto_email_finance", app.preferences.autoEmailFinanceEnabled.value)
            .put("email_imap_configured", app.preferences.emailImapConfigured.value)
            .put("last_email_sync", app.preferences.lastEmailSyncSummary.value)
            .put("redundant_blocked_session", TransactionDeduplicator.redundantBlockedCount.value)
            .put("quantum_shield_running", vpn.isRunning)
            .put("quantum_shield_mode", vpn.activeKind.shortBadge)
            .put("supabase_configured", app.preferences.supabaseConfigured.value)
            .put("hide_balances", app.preferences.hideBalances.value)
            .put("theme_mode", app.preferences.themeMode.value.name)
            .put("nfc_cards_saved", nfcCount)
            .put("ai_dot_enabled", app.preferences.aiDotEnabled.value)
    }

    private suspend fun handleSavePersonalGlossary(args: JSONObject): Pair<JSONObject, String?> {
        val type = AssistantMemoryType.fromTag(args.optString("type", "FACT"))
        val tier = AssistantMemoryTier.fromTag(args.optString("tier", "HOT"))
        val key = args.optString("key", "").trim()
        val meaning = args.optString("meaning", "").trim()
        val context = args.optString("context", "").trim()
        val aliases = args.optString("aliases", "")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (key.isBlank() || meaning.isBlank()) {
            return JSONObject().put("error", "Key dan meaning wajib diisi.") to null
        }

        // Perbarui jika key yang sama sudah ada (agar tidak menumpuk duplikat)
        val existingAll = app.database.aiAndReceiptDao().getAllMemoriesSnapshot()
        val existingMatch = existingAll.firstOrNull { ent ->
            val decoded = PersonalAssistantMemory.decode(ent)
            decoded.key.equals(key, ignoreCase = true) && decoded.type == type
        }
        val encoded = PersonalAssistantMemory.encode(tier, type, key, meaning, context, aliases)
        app.database.aiAndReceiptDao().insertMemory(
            AiMemoryEntity(
                id = existingMatch?.id ?: UUID.randomUUID().toString(),
                fact = encoded,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        return JSONObject()
            .put("status", "saved")
            .put("tier", tier.tag)
            .put("type", type.tag)
            .put("key", key)
            .put("meaning", meaning) to "Memori [${type.label}]: $key = $meaning"
    }

    private suspend fun handleSearchPersonalMemory(args: JSONObject): JSONObject {
        val query = args.optString("query", "").trim()
        val all = app.database.aiAndReceiptDao().getAllMemoriesSnapshot()
        val matched = PersonalAssistantMemory.search(all, query)
        val arr = JSONArray()
        matched.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("tier", m.tier.tag)
                    .put("type", m.type.tag)
                    .put("key", m.key)
                    .put("meaning", m.meaning)
                    .put("context", m.context)
                    .put("aliases", m.aliases.joinToString(", "))
            )
        }
        return JSONObject()
            .put("count", matched.size)
            .put("entries", arr)
    }

    private suspend fun handleGetPersonalBriefing(): JSONObject {
        val now = System.currentTimeMillis()
        val todos = app.productivityRepository.todos.first().filter { !it.isCompleted }
        val overdueTodos = todos.filter { it.dueDateEpochMs != null && it.dueDateEpochMs < now }
        val activeTodosArr = JSONArray()
        todos.sortedByDescending { it.priority }.take(10).forEach { t ->
            activeTodosArr.put(
                JSONObject()
                    .put("title", t.title)
                    .put("project", t.project)
                    .put("priority", t.priority)
                    .put("overdue", t.dueDateEpochMs != null && t.dueDateEpochMs < now)
                    .put("due", t.dueDateEpochMs?.let(Formatters::dateTime) ?: "Tanpa tenggat")
            )
        }

        // Waiting On: daftar talangan/piutang yang belum dibayar + jumlah hari menunggu
        val waitingOnArr = JSONArray()
        val receivables = app.repository.receivables.first().filter { !it.isSettled }
        receivables.forEach { r ->
            val daysWaiting = ((now - r.createdAtEpochMs) / 86_400_000L).coerceAtLeast(0L)
            waitingOnArr.put(
                JSONObject()
                    .put("person", r.personName)
                    .put("description", r.description)
                    .put("amount", r.amount)
                    .put("days_waiting", daysWaiting)
            )
        }

        val fin = handleGetFinanceSummary()
        val calTodo = handleGetTodosAndCalendar()
        val reminders = app.productivityRepository.reminders.first().filter { !it.isCompleted }.take(5)
        val remArr = JSONArray()
        reminders.forEach { r ->
            remArr.put(
                JSONObject()
                    .put("title", r.title)
                    .put("is_bill", r.isBill)
                    .put("bill_amount", r.billAmount ?: 0L)
                    .put("time", Formatters.dateTime(r.triggerAtEpochMs))
            )
        }

        return JSONObject()
            .put("overdue_todo_count", overdueTodos.size)
            .put("active_todos", activeTodosArr)
            .put("waiting_on_receivables", waitingOnArr)
            .put("calendar_today_tomorrow", calTodo.optJSONArray("calendar_today_tomorrow") ?: JSONArray())
            .put("upcoming_reminders_bills", remArr)
            .put("weekly_remaining", fin.optLong("weekly_remaining"))
            .put("monthly_remaining", fin.optLong("monthly_remaining"))
            .put("total_balance", fin.optLong("total_balance"))
    }

    private suspend fun handleWebSearchGoogle(args: JSONObject): Pair<JSONObject, String?> {
        val q = args.optString("query", "").trim()
        if (q.isBlank()) return JSONObject().put("error", "Query pencarian kosong.") to null
        val apiKey = app.preferences.geminiApiKey.value
        val res = GeminiClient.searchWebWithGoogleGrounding(
            apiKey = apiKey,
            query = q,
            provider = app.preferences.aiProvider.value,
            openRouterApiKey = app.preferences.openRouterApiKey.value,
            openRouterModel = app.preferences.openRouterModel.value
        )
        return res.fold(
            onSuccess = { txt -> JSONObject().put("status", "ok").put("result", txt) to "Web Search: ${q.take(32)}" },
            onFailure = { err -> JSONObject().put("error", err.message ?: "Gagal pencarian web.") to null }
        )
    }

    private suspend fun handleSearchJdihWork(args: JSONObject): JSONObject {
        val q = args.optString("query", "").trim()
        val docs = app.database.workDao().getAllJdihDocumentsSnapshot()
        val chunks = app.database.workDao().getAllJdihChunksSnapshot()
        val hits = com.personal.lifeos.work.JdihDocumentProcessor.searchRelevantChunks(q, docs, chunks, limit = 6)
        val arr = JSONArray()
        hits.forEach { h ->
            arr.put(
                JSONObject()
                    .put("doc_type", h.document.docType)
                    .put("number", h.document.docNumber)
                    .put("year", h.document.docYear)
                    .put("title", h.document.title)
                    .put("status", h.document.status)
                    .put("section", h.chunk.heading)
                    .put("excerpt", h.chunk.content)
            )
        }
        return JSONObject().put("total_docs", docs.size).put("matches", arr)
    }

    private suspend fun handleSearchEmployeesWork(args: JSONObject): JSONObject {
        val q = args.optString("query", "").trim().lowercase()
        val uker = args.optString("kel_uker", "").trim().lowercase()
        val kat = args.optString("kategori", "").trim().lowercase()
        val all = app.database.workDao().getAllEmployeesSnapshot()
        val matched = all.filter { e ->
            (q.isBlank() || "${e.nama} ${e.kedudukan} ${e.kategori} ${e.rumpun} ${e.tingkat} ${e.kelUker} ${e.status}".lowercase().contains(q)) &&
                (uker.isBlank() || e.kelUker.lowercase().contains(uker)) &&
                (kat.isBlank() || e.kategori.lowercase().contains(kat))
        }
        val arr = JSONArray()
        matched.take(25).forEach { e ->
            arr.put(
                JSONObject()
                    .put("no", e.orderNo)
                    .put("nama", e.nama)
                    .put("kedudukan", e.kedudukan)
                    .put("kategori", e.kategori)
                    .put("rumpun", e.rumpun)
                    .put("tingkat", e.tingkat)
                    .put("kel_uker", e.kelUker)
                    .put("status", e.status)
            )
        }
        return JSONObject().put("total_matched", matched.size).put("employees", arr)
    }

    private suspend fun handleSyncNotionWork(): Pair<JSONObject, String?> {
        val res = com.personal.lifeos.work.NotionSyncManager.syncAll(app)
        return res.fold(
            onSuccess = { rep -> JSONObject().put("status", "ok").put("summary", rep.message) to "Sinkron Notion selesai" },
            onFailure = { err -> JSONObject().put("error", err.message ?: "Gagal sinkron Notion.") to null }
        )
    }

    private suspend fun handleListPendingConfirmations(): JSONObject {
        val pending = app.database.financeDao().getAllSkippedNotificationsSnapshot()
            .filter { com.personal.lifeos.data.FinanceCategoryCatalog.isPendingConfirmation(it) }
        val arr = JSONArray()
        pending.forEach { p ->
            arr.put(
                JSONObject()
                    .put("pending_id", p.id)
                    .put("wallet", p.walletName)
                    .put("amount", p.detectedAmount ?: 0L)
                    .put("raw_text", p.body.take(150))
                    .put("time", Formatters.dateTime(p.receivedAtMs))
            )
        }
        return JSONObject().put("count", pending.size).put("items", arr)
    }

    private suspend fun handleConfirmPendingTransaction(args: JSONObject): Pair<JSONObject, String?> {
        val pid = args.optString("pending_id", "").trim()
        val catId = com.personal.lifeos.data.FinanceCategoryCatalog.normalizeCategoryId(
            args.optString("category_id", "cat_food")
        )
        val desc = args.optString("description", "").trim().ifBlank { "Transaksi" }
        val txType = args.optString("tx_type", TxType.EXPENSE).uppercase()

        val item = app.database.financeDao().getAllSkippedNotificationsSnapshot()
            .firstOrNull { it.id == pid || (pid.isBlank() && com.personal.lifeos.data.FinanceCategoryCatalog.isPendingConfirmation(it)) }
            ?: return JSONObject().put("error", "Item antrean konfirmasi tidak ditemukan.") to null

        val amt = item.detectedAmount ?: return JSONObject().put("error", "Nominal kosong.") to null
        app.repository.addTransaction(
            walletId = item.walletId,
            categoryId = if (txType == TxType.INCOME) "cat_income" else catId,
            amount = amt,
            type = txType,
            merchant = desc,
            note = "",
            source = TxSource.NOTIF_AUTO,
            rawNotification = item.body,
            occurredAt = item.receivedAtMs
        )
        app.repository.dismissSkippedNotification(item.id)
        if (txType == TxType.EXPENSE) {
            SystemLearningEngine.recordFinanceConfirmation(
                context = app.applicationContext,
                walletId = item.walletId,
                amount = amt,
                occurredAtMs = item.receivedAtMs,
                categoryId = catId,
                description = desc
            )
        }
        return JSONObject()
            .put("status", "confirmed")
            .put("description", desc)
            .put("amount", amt) to "Konfirmasi: $desc (${Formatters.rupiah(amt)})"
    }

    private suspend fun handleBatchConfirmPendingTransactions(args: JSONObject): Pair<JSONObject, String?> {
        val arr = args.optJSONArray("confirmations")
            ?: return JSONObject().put("error", "Daftar konfirmasi kosong.") to null
        var confirmedCount = 0
        var totalAmt = 0L
        for (i in 0 until arr.length()) {
            val itemObj = arr.optJSONObject(i) ?: continue
            val (res, _) = handleConfirmPendingTransaction(itemObj)
            if (res.optString("status") == "confirmed") {
                confirmedCount++
                totalAmt += res.optLong("amount", 0L)
            }
        }
        return JSONObject()
            .put("status", "batch_confirmed")
            .put("confirmed_count", confirmedCount)
            .put("total_amount", totalAmt) to "Konfirmasi massal: $confirmedCount transaksi (${Formatters.rupiah(totalAmt)})"
    }

    private fun handleOpenHybridScanner(args: JSONObject): Pair<JSONObject, String?> {
        val rawMode = args.optString("mode", "RECEIPT_OR_HEALTH").trim().uppercase()
        val (dest, label) = when (rawMode) {
            "ID_CARD", "KTP", "ASN", "SIM" -> "SCANNER_ID_CARD" to "Buka Scanner ID Card (ML Kit Offline)"
            "BANK_CARD", "ATM", "DEBIT", "CREDIT" -> "SCANNER_BANK_CARD" to "Buka Scanner Kartu ATM (ML Kit Offline)"
            else -> "SCANNER" to "Buka Scanner Struk & Health (Vision)"
        }
        AiNavigationBus.navigateTo(dest)
        return JSONObject()
            .put("status", "scanner_opened")
            .put("mode", rawMode)
            .put("destination", dest) to label
    }

    private suspend fun handleOrchestrateDynamicWorkout(args: JSONObject): Pair<JSONObject, String?> {
        val focus = args.optString("focus", "Full Body").trim().ifBlank { "Full Body" }
        val duration = args.optInt("duration_minutes", 45).coerceIn(20, 120)
        val equipment = args.optString("equipment", "Full Gym").trim().ifBlank { "Full Gym" }
        val condition = args.optString("condition_note", "").trim()
        val saveTemplate = args.optBoolean("save_to_today_schedule", true)

        val sessions = app.gymRepository.sessions.first()
        val allSets = app.database.gymDao().getAllSetsSnapshot()
        val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
        val todayHealth = app.database.gymDao().getDailyHealthByDate(todayIso)
        val latestBody = app.gymRepository.bodyMetrics.first().firstOrNull()

        val athleteCtx = DynamicWorkoutCoach.buildAthleteContext(
            recentSessions = sessions,
            allSets = allSets,
            todayHealth = todayHealth,
            latestBody = latestBody
        )

        val gKey = app.preferences.geminiApiKey.value
        val orKey = app.preferences.openRouterApiKey.value
        val plan = if (gKey.isNotBlank() || orKey.isNotBlank()) {
            GeminiClient.generateDynamicWorkout(
                apiKey = gKey,
                focus = focus,
                durationMinutes = duration,
                equipment = equipment,
                conditionNote = condition,
                athleteHistoryContext = athleteCtx,
                provider = app.preferences.aiProvider.value,
                openRouterApiKey = orKey,
                openRouterModel = app.preferences.openRouterModel.value
            ).getOrElse {
                DynamicWorkoutCoach.buildLocalSmartPlan(focus, duration, equipment, condition, sessions, allSets, todayHealth)
            }
        } else {
            DynamicWorkoutCoach.buildLocalSmartPlan(focus, duration, equipment, condition, sessions, allSets, todayHealth)
        }

        if (saveTemplate) {
            val todayDow = LocalDate.now(ZoneId.systemDefault()).dayOfWeek.value
            val items = plan.exercises.map { ex ->
                TemplateExerciseItem(
                    name = ex.name,
                    targetSets = ex.sets,
                    targetReps = ex.targetReps
                )
            }
            app.gymRepository.saveTemplate(
                existingId = null,
                name = plan.routineTitle,
                scheduledDays = setOf(todayDow),
                exercises = items
            )
        }

        val exArr = JSONArray()
        plan.exercises.forEach { ex ->
            exArr.put(
                JSONObject()
                    .put("name", ex.name)
                    .put("sets", ex.sets)
                    .put("reps", ex.targetReps)
                    .put("weight_kg", ex.recommendedWeightKg)
                    .put("cue", ex.coachingCue)
            )
        }
        return JSONObject()
            .put("status", "ok")
            .put("routine_title", plan.routineTitle)
            .put("coach_summary", plan.coachSummary)
            .put("saved_to_gym_schedule", saveTemplate)
            .put("exercises", exArr) to "Program Gym: ${plan.routineTitle} (${plan.exercises.size} gerakan)"
    }
}
