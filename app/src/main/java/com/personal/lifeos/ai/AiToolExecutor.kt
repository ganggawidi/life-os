package com.personal.lifeos.ai

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.AiMemoryEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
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
    suspend fun buildLiveContextSnapshot(): String {
        val fin = handleGetFinanceSummary()
        val calTodo = handleGetTodosAndCalendar()
        val gym = handleGetGymSummary()
        val memories = app.database.aiAndReceiptDao().getMemoriesSnapshot()

        val sb = StringBuilder()
        sb.appendLine("RINGKASAN DATA PENGGUNA SAAT INI:")
        sb.appendLine("- Total Saldo: Rp ${fin.optLong("total_balance")} | Keluar Hari Ini: Rp ${fin.optLong("today_expense")}")
        sb.appendLine("- Keluar Minggu Ini: Rp ${fin.optLong("week_expense")} (Target Rp ${fin.optLong("weekly_limit")}, Sisa Rp ${fin.optLong("weekly_remaining")})")
        sb.appendLine("- Keluar Bulan Ini: Rp ${fin.optLong("month_expense")} (Target Rp ${fin.optLong("monthly_limit")}, Sisa Rp ${fin.optLong("monthly_remaining")})")
        sb.appendLine("- Pemasukan Bulan Ini: Rp ${fin.optLong("month_income")}")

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
        if (memories.isNotEmpty()) {
            sb.appendLine("MEMORI PRIBADI PENGGUNA (Jangka Panjang):")
            memories.take(12).forEach { m ->
                sb.appendLine("- ${m.fact}")
            }
        }
        return sb.toString().trim()
    }

    suspend fun execute(name: String, args: JSONObject): Pair<JSONObject, String?> {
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
            else -> JSONObject().put("error", "Unknown tool: $name") to null
        }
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
        val catId = args.optString("category_id", if (type == TxType.INCOME) "cat_income" else "cat_other")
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
}
