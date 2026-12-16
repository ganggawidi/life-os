package com.personal.lifeos.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.MainActivity
import com.personal.lifeos.ui.util.Formatters
import kotlinx.coroutines.launch

class ReminderAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TRIGGER = "com.personal.lifeos.REMINDER_TRIGGER"
        const val ACTION_SNOOZE_10 = "com.personal.lifeos.REMINDER_SNOOZE_10"
        const val ACTION_SNOOZE_30 = "com.personal.lifeos.REMINDER_SNOOZE_30"
        const val ACTION_COMPLETE = "com.personal.lifeos.REMINDER_COMPLETE"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LifeOsApp ?: return
        val pendingResult = goAsync()

        app.appScope.launch {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED -> {
                        app.productivityRepository.rescheduleAllActive()
                    }
                    ACTION_SNOOZE_10 -> {
                        val id = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return@launch
                        app.productivityRepository.snoozeReminder(id, 10)
                        NotificationManagerCompat.from(context).cancel(id.hashCode())
                    }
                    ACTION_SNOOZE_30 -> {
                        val id = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return@launch
                        app.productivityRepository.snoozeReminder(id, 30)
                        NotificationManagerCompat.from(context).cancel(id.hashCode())
                    }
                    ACTION_COMPLETE -> {
                        val id = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return@launch
                        app.productivityRepository.completeOrAdvanceReminder(id)
                        NotificationManagerCompat.from(context).cancel(id.hashCode())
                    }
                    ACTION_TRIGGER -> {
                        val id = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return@launch
                        showReminderNotification(context, app, id)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun showReminderNotification(context: Context, app: LifeOsApp, reminderId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val reminder = app.database.productivityDao().getReminderById(reminderId) ?: return
        if (reminder.isCompleted) return

        val notifId = reminder.id.hashCode()
        val channelId = if (reminder.isHighPriorityAlarm) {
            ReminderScheduler.CHANNEL_ALARM
        } else {
            ReminderScheduler.CHANNEL_STANDARD
        }

        var bodyText = reminder.notes.ifBlank { "Pengingat terjadwal Life OS" }
        if (reminder.isBill && reminder.billAmount != null) {
            val wallet = reminder.billWalletId?.let { app.repository.getWalletsSnapshot().firstOrNull { w -> w.id == it } }
            val billStr = Formatters.rupiah(reminder.billAmount)
            bodyText = if (wallet != null) {
                val diff = wallet.balance - reminder.billAmount
                val status = if (diff >= 0L) {
                    "Saldo ${wallet.name} cukup (${Formatters.rupiah(wallet.balance)})"
                } else {
                    "Saldo ${wallet.name} kurang ${Formatters.rupiah(-diff)}"
                }
                "Tagihan $billStr · $status"
            } else {
                "Tagihan sebesar $billStr"
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionPending(action: String, offset: Int): PendingIntent {
            val i = Intent(context, ReminderAlarmReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_REMINDER_ID, reminder.id)
            }
            return PendingIntent.getBroadcast(
                context,
                notifId + offset,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(reminder.title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(openPending)
            .setAutoCancel(false)
            .setPriority(
                if (reminder.isHighPriorityAlarm) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT
            )
            .setCategory(
                if (reminder.isHighPriorityAlarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER
            )
            .addAction(0, "Tunda 10m", actionPending(ACTION_SNOOZE_10, 1))
            .addAction(0, "Tunda 30m", actionPending(ACTION_SNOOZE_30, 2))
            .addAction(0, "Selesai", actionPending(ACTION_COMPLETE, 3))

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }
}
