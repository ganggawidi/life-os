package com.personal.lifeos.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.MainActivity
import com.personal.lifeos.R
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BalancePrivacyWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_PRIVACY) {
            val app = context.applicationContext as? LifeOsApp
            if (app != null) {
                app.preferences.toggleHideBalances()
            } else {
                AppPreferences(context.applicationContext).toggleHideBalances()
            }
            LifeOsWidgetProvider.refreshAll(context.applicationContext)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                updateInternal(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_PRIVACY = "com.personal.lifeos.widget.TOGGLE_PRIVACY"
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, BalancePrivacyWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            widgetScope.launch {
                runCatching { updateInternal(appCtx, manager, ids) }
            }
        }

        private suspend fun updateInternal(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray
        ) {
            val db = LifeOsDatabase.getInstance(context)
            val hide = (context.applicationContext as? LifeOsApp)?.preferences?.hideBalances?.value
                ?: AppPreferences(context).hideBalances.value

            val totalBalance = db.financeDao().getWalletsSnapshot().sumOf { it.balance }
            val zone = ZoneId.systemDefault()
            val startTodayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            val todayExpense = db.financeDao().getTransactionsSince(startTodayMs)
                .filter { it.type == TxType.EXPENSE }
                .sumOf { it.amount }

            val openFinanceIntent = PendingIntent.getActivity(
                context,
                9200,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    putExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION, LifeOsWidgetProvider.ACTION_OPEN_FINANCE)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val toggleIntent = PendingIntent.getBroadcast(
                context,
                9201,
                Intent(context, BalancePrivacyWidgetProvider::class.java).apply {
                    action = ACTION_TOGGLE_PRIVACY
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in widgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_balance_privacy)
                views.setTextViewText(R.id.balWidgetTotal, Formatters.rupiah(totalBalance, hide = hide))
                views.setTextViewText(
                    R.id.balWidgetToday,
                    "Keluar hari ini: ${Formatters.rupiah(todayExpense, hide = hide)}"
                )
                views.setTextViewText(
                    R.id.balWidgetPrivacyBtn,
                    if (hide) "Tampilkan" else "Sembunyikan"
                )
                views.setOnClickPendingIntent(R.id.balWidgetRoot, openFinanceIntent)
                views.setOnClickPendingIntent(R.id.balWidgetPrivacyBtn, toggleIntent)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
