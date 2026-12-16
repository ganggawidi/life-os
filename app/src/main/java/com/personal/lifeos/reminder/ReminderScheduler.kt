package com.personal.lifeos.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import com.personal.lifeos.data.local.ReminderEntity

object ReminderScheduler {
    const val CHANNEL_STANDARD = "life_os_reminder_standard"
    const val CHANNEL_ALARM = "life_os_reminder_alarm"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val standardChannel = NotificationChannel(
            CHANNEL_STANDARD,
            "Pengingat & Bill Radar",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Pengingat jadwal harian dan tagihan rutin"
        }

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val criticalAlarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            "Alarm Penting Life OS",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Pengingat prioritas tinggi dengan nada dering alarm"
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 500L, 250L, 500L, 250L, 800L)
            setSound(alarmSound, audioAttrs)
        }

        nm.createNotificationChannel(standardChannel)
        nm.createNotificationChannel(criticalAlarmChannel)
    }

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun schedule(context: Context, reminder: ReminderEntity) {
        if (reminder.isCompleted) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = buildTriggerPendingIntent(context, reminder.id)
        val triggerAt = reminder.triggerAtEpochMs.coerceAtLeast(System.currentTimeMillis() + 1_000L)

        try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    fun cancel(context: Context, reminderId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(buildTriggerPendingIntent(context, reminderId))
    }

    private fun buildTriggerPendingIntent(context: Context, reminderId: String): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_TRIGGER
            putExtra(ReminderAlarmReceiver.EXTRA_REMINDER_ID, reminderId)
        }
        return PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
