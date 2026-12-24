package com.personal.lifeos.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.personal.lifeos.MainActivity
import com.personal.lifeos.R
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class LifeOsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                updateWidgetsInternal(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_WIDGET_ACTION = "extra_widget_action"
        const val ACTION_OPEN_HOME = "OPEN_HOME"
        const val ACTION_ADD_TX = "ADD_TX"
        const val ACTION_OPEN_AI = "OPEN_AI"
        const val ACTION_OPEN_SCAN = "OPEN_SCAN"
        const val ACTION_OPEN_FINANCE = "OPEN_FINANCE"
        const val ACTION_OPEN_VPN = "OPEN_VPN"
        const val ACTION_OPEN_NFC = "OPEN_NFC"
        const val ACTION_OPEN_GYM = "OPEN_GYM"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            BalancePrivacyWidgetProvider.refreshAll(appCtx)
            ShieldNfcWidgetProvider.refreshAll(appCtx)
            GymHealthWidgetProvider.refreshAll(appCtx)
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, LifeOsWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            widgetScope.launch {
                runCatching { updateWidgetsInternal(appCtx, manager, ids) }
            }
        }

        private suspend fun updateWidgetsInternal(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray
        ) {
            val db = LifeOsDatabase.getInstance(context)
            val prefs = AppPreferences(context)
            val hide = prefs.hideBalances.value
            val weeklyLimit = prefs.weeklyExpenseLimit.value

            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weekEnd = weekStart.plusDays(6)
            val weekStartMs = weekStart.atStartOfDay(zone).toInstant().toEpochMilli()

            val recentTxs = db.financeDao().getTransactionsSince(weekStartMs)
            var todayExp = 0L
            var weekExp = 0L
            for (tx in recentTxs) {
                if (tx.type != TxType.EXPENSE) continue
                val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
                if (d == today) todayExp += tx.amount
                if (!d.isBefore(weekStart) && !d.isAfter(weekEnd)) weekExp += tx.amount
            }
            val weekRem = weeklyLimit - weekExp

            // Kumpulkan 3 baris fokus hari ini (Agenda Google Calendar + To-Do aktif + Reminder)
            val startTodayMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val endTodayMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val calEvents = runCatching {
                GoogleCalendarBridge.queryEventsInRange(context, startTodayMs, endTodayMs)
            }.getOrDefault(emptyList())

            val activeTodos = db.productivityDao().getAllTodosSnapshot()
                .filter { !it.isCompleted }
                .sortedWith(compareByDescending<com.personal.lifeos.data.local.TodoEntity> { it.priority }.thenBy { it.dueDateEpochMs ?: Long.MAX_VALUE })

            val lines = buildList {
                calEvents.take(2).forEach { ev ->
                    val t = if (ev.allDay) "Seharian" else Formatters.timeOnly(ev.startMs)
                    add("[$t] ${ev.title}")
                }
                activeTodos.take(3).forEach { td ->
                    if (size < 3) add("• ${td.title}")
                }
            }.ifEmpty {
                listOf("• Semua agenda & tugas hari ini bersih")
            }

            for (appWidgetId in widgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_life_os)
                views.setTextViewText(
                    R.id.widgetWeeklyRemaining,
                    Formatters.rupiah(weekRem, hide = hide)
                )
                views.setTextViewText(
                    R.id.widgetTodayExpense,
                    "Hari ini: ${Formatters.rupiah(todayExp, hide = hide)}"
                )

                val lineIds = listOf(R.id.widgetTaskLine1, R.id.widgetTaskLine2, R.id.widgetTaskLine3)
                lineIds.forEachIndexed { idx, resId ->
                    val txt = lines.getOrNull(idx)
                    if (txt != null) {
                        views.setTextViewText(resId, txt)
                        views.setViewVisibility(resId, View.VISIBLE)
                    } else {
                        views.setViewVisibility(resId, View.GONE)
                    }
                }

                views.setOnClickPendingIntent(R.id.widgetRoot, buildLaunchPendingIntent(context, ACTION_OPEN_HOME, 9100))
                views.setOnClickPendingIntent(R.id.widgetBtnAddTx, buildLaunchPendingIntent(context, ACTION_ADD_TX, 9101))
                views.setOnClickPendingIntent(R.id.widgetBtnAi, buildLaunchPendingIntent(context, ACTION_OPEN_AI, 9102))
                views.setOnClickPendingIntent(R.id.widgetBtnScan, buildLaunchPendingIntent(context, ACTION_OPEN_SCAN, 9103))

                manager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildLaunchPendingIntent(context: Context, actionKey: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_WIDGET_ACTION, actionKey)
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
