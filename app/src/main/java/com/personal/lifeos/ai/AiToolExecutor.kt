package com.personal.lifeos.ai

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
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

    suspend fun execute(name: String, args: JSONObject): Pair<JSONObject, String?> {
        return when (name) {
            "add_transaction" -> handleAddTransaction(args)
            "get_finance_summary" -> handleGetFinanceSummary() to null
            "add_todo" -> handleAddTodo(args)
            "get_todos_and_calendar" -> handleGetTodosAndCalendar() to null
            "add_reminder" -> handleAddReminder(args)
            "get_gym_summary" -> handleGetGymSummary() to null
            else -> JSONObject().put("error", "Unknown tool: $name") to null
        }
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
            .put("goals", goalsArr)
    }
}
