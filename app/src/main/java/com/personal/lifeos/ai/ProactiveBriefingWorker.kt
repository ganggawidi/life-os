package com.personal.lifeos.ai

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.MainActivity
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

class ProactiveBriefingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LifeOsApp ?: return Result.success()
        if (!app.preferences.proactiveBriefingsEnabled.value) return Result.success()

        val mode = inputData.getString(KEY_MODE) ?: MODE_MORNING
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)

        val txs = app.repository.getAllTransactionsSnapshot()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)
        val weekExpense = txs.filter { tx ->
            if (tx.type != TxType.EXPENSE) return@filter false
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        }.sumOf { it.amount }
        val weeklyLimit = app.preferences.weeklyExpenseLimit.value
        val weekRemaining = weeklyLimit - weekExpense

        val (title, fallbackBody, rawPromptData) = if (mode == MODE_WEEKLY) {
            val sessions = app.gymRepository.sessions.first().count {
                !Instant.ofEpochMilli(it.performedAtEpochMs).atZone(zone).toLocalDate().isBefore(weekStart)
            }
            val watchWorkouts = app.gymRepository.wearableActivities.first().count {
                !Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zone).toLocalDate().isBefore(weekStart)
            }
            val totalGym = sessions + watchWorkouts
            val body = "Pengeluaran minggu ini ${Formatters.rupiah(weekExpense)} dari target ${Formatters.rupiah(weeklyLimit)}. " +
                "Total sesi olahraga: $totalGym sesi."
            Triple("Weekly Review · Life OS", body, "Evaluasi mingguan: $body")
        } else {
            val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val events = GoogleCalendarBridge.queryEventsInRange(applicationContext, dayStart, dayEnd)
            val todos = app.productivityRepository.todos.first().filter { !it.isCompleted }.take(5)
            val todayGym = app.gymRepository.templates.first()
                .filter { TemplateExerciseCodec.parseScheduledDays(it.scheduledDaysCsv).contains(today.dayOfWeek.value) }
                .joinToString(", ") { it.name }

            val parts = buildList {
                add("Agenda hari ini: ${events.size} jadwal")
                add("To-Do aktif: ${todos.size} tugas")
                if (todayGym.isNotBlank()) add("Gym: $todayGym")
                add("Sisa batas mingguan: ${Formatters.rupiah(weekRemaining)}")
            }
            val body = parts.joinToString(" · ")
            Triple("Morning Briefing · Life OS", body, "Briefing pagi: $body")
        }

        val apiKey = app.preferences.geminiApiKey.value
        val orKey = app.preferences.openRouterApiKey.value
        val provider = app.preferences.aiProvider.value
        val orModel = app.preferences.openRouterModel.value
        val finalMessage = if (apiKey.isNotBlank() || orKey.isNotBlank()) {
            GeminiClient.summarizeBriefing(
                apiKey = apiKey,
                rawStats = rawPromptData,
                provider = provider,
                openRouterApiKey = orKey,
                openRouterModel = orModel
            ).getOrElse { fallbackBody }
        } else {
            fallbackBody
        }

        postNotification(applicationContext, title, finalMessage, mode.hashCode())
        return Result.success()
    }

    private fun postNotification(context: Context, title: String, body: String, notifId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notif)
    }

    companion object {
        const val CHANNEL_ID = "life_os_proactive_briefing"
        const val KEY_MODE = "mode"
        const val MODE_MORNING = "MORNING"
        const val MODE_WEEKLY = "WEEKLY"
        private const val WORK_MORNING = "life_os_morning_briefing"
        private const val WORK_WEEKLY = "life_os_weekly_review"

        fun ensureChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Morning Briefing & Weekly Review",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Ringkasan proaktif harian dan evaluasi mingguan dari Personal AI"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }

        fun scheduleAll(context: Context) {
            ensureChannel(context)
            val wm = WorkManager.getInstance(context)

            val now = LocalDateTime.now()
            var nextMorning = now.with(LocalTime.of(7, 0))
            if (!nextMorning.isAfter(now)) nextMorning = nextMorning.plusDays(1)
            val morningDelayMin = Duration.between(now, nextMorning).toMinutes().coerceAtLeast(1)

            val morningReq = PeriodicWorkRequestBuilder<ProactiveBriefingWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(morningDelayMin, TimeUnit.MINUTES)
                .setInputData(Data.Builder().putString(KEY_MODE, MODE_MORNING).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_MORNING, ExistingPeriodicWorkPolicy.KEEP, morningReq)

            var nextSunday = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).with(LocalTime.of(20, 0))
            if (!nextSunday.isAfter(now)) nextSunday = nextSunday.plusWeeks(1)
            val weeklyDelayMin = Duration.between(now, nextSunday).toMinutes().coerceAtLeast(1)

            val weeklyReq = PeriodicWorkRequestBuilder<ProactiveBriefingWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(weeklyDelayMin, TimeUnit.MINUTES)
                .setInputData(Data.Builder().putString(KEY_MODE, MODE_WEEKLY).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_WEEKLY, ExistingPeriodicWorkPolicy.KEEP, weeklyReq)
        }

        fun cancelAll(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(WORK_MORNING)
            wm.cancelUniqueWork(WORK_WEEKLY)
        }
    }
}
