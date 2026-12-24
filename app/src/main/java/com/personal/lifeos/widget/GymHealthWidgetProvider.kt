package com.personal.lifeos.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.personal.lifeos.MainActivity
import com.personal.lifeos.R
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.TemplateExerciseCodec
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GymHealthWidgetProvider : AppWidgetProvider() {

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
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, GymHealthWidgetProvider::class.java))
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
            val today = LocalDate.now()
            val todayIso = today.toString()
            val health = db.gymDao().getDailyHealthByDate(todayIso)
            val steps = health?.steps ?: 0
            val kcal = health?.caloriesKcal ?: 0

            val dayOfWeekNum = today.dayOfWeek.value // 1=Mon..7=Sun
            val todayRoutine = db.gymDao().getAllTemplatesSnapshot().firstOrNull { tpl ->
                dayOfWeekNum in TemplateExerciseCodec.parseScheduledDays(tpl.scheduledDaysCsv)
            }?.name ?: "Latihan Dinamis AI"

            val openGymIntent = PendingIntent.getActivity(
                context,
                9400,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    putExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION, LifeOsWidgetProvider.ACTION_OPEN_GYM)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stepsFormatted = "%,d".format(Locale("id", "ID"), steps)
            for (id in widgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_gym_health)
                views.setTextViewText(R.id.gymWidgetSteps, "$stepsFormatted langkah")
                views.setTextViewText(R.id.gymWidgetMetrics, "Target 10.000 · $kcal kkal")
                views.setTextViewText(R.id.gymWidgetRoutine, "Hari ini: $todayRoutine")
                views.setOnClickPendingIntent(R.id.gymWidgetRoot, openGymIntent)
                views.setOnClickPendingIntent(R.id.gymWidgetStartBtn, openGymIntent)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
