package com.personal.lifeos.notification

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
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.MainActivity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

object AutoFinanceNotifier {
    const val CHANNEL_ID = "life_os_auto_finance"
    const val EXTRA_EDIT_TX_ID = "extra_edit_tx_id"

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Auto-Catat Keuangan",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Konfirmasi pencatatan otomatis dari notifikasi bank & e-wallet"
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    fun showRecordedNotification(
        context: Context,
        tx: TransactionEntity,
        walletName: String,
        mergedTransferTargetName: String? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
        }

        val notifId = tx.id.hashCode()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_EDIT_TX_ID, tx.id)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sign = when (tx.type) {
            TxType.EXPENSE -> "-"
            TxType.INCOME -> "+"
            else -> ""
        }
        val title = if (mergedTransferTargetName != null) {
            "Transfer Internal: ${Formatters.rupiah(tx.amount)}"
        } else {
            "Tercatat: $sign${Formatters.rupiah(tx.amount)} ($walletName)"
        }

        val body = if (mergedTransferTargetName != null) {
            "$walletName -> $mergedTransferTargetName (digabung otomatis)"
        } else {
            "${tx.merchant} · Ketuk untuk edit kategori"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (tx.type != TxType.TRANSFER) {
            val transferIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_CONVERT_TRANSFER
                putExtra(NotificationActionReceiver.EXTRA_TX_ID, tx.id)
                putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val transferPending = PendingIntent.getBroadcast(
                context,
                notifId + 1,
                transferIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Ubah ke Transfer", transferPending)
        }

        val undoIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_UNDO_DELETE
            putExtra(NotificationActionReceiver.EXTRA_TX_ID, tx.id)
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val undoPending = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            undoIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(0, "Batalkan", undoPending)

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    /**
     * Smart Burn-Rate Alert:
     * Memberi peringatan halus maksimal 1x saat pengeluaran pribadi minggu ini menembus 75% atau 100% dari batas mingguan.
     */
    suspend fun checkAndNotifyBurnRate(app: LifeOsApp) {
        if (!app.preferences.burnRateAlertsEnabled.value) return
        val weeklyLimit = app.preferences.weeklyExpenseLimit.value
        if (weeklyLimit <= 0L) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) return
        }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)
        val weekIso = weekStart.toString()

        val startMs = weekStart.atStartOfDay(zone).toInstant().toEpochMilli()
        val txs = app.database.financeDao().getTransactionsSince(startMs)
        val weekExpense = txs.filter { tx ->
            if (tx.type != TxType.EXPENSE) return@filter false
            val d = Instant.ofEpochMilli(tx.occurredAt).atZone(zone).toLocalDate()
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        }.sumOf { it.amount }

        val pct = ((weekExpense * 100L) / weeklyLimit).toInt()
        val daysLeft = (7 - today.dayOfWeek.value + 1).coerceAtLeast(1)
        val safePerDay = ((weeklyLimit - weekExpense).coerceAtLeast(0L)) / daysLeft

        val triggeredThreshold = when {
            pct >= 100 && !app.preferences.hasSentBurnRateThreshold(weekIso, 100) -> 100
            pct in 75..99 && !app.preferences.hasSentBurnRateThreshold(weekIso, 75) -> 75
            else -> null
        } ?: return

        app.preferences.markSentBurnRateThreshold(weekIso, triggeredThreshold)

        val title = if (triggeredThreshold >= 100) {
            "Peringatan Budget Mingguan ($pct%)"
        } else {
            "Pace Pengeluaran Minggu Ini: $pct%"
        }
        val body = if (triggeredThreshold >= 100) {
            "Pengeluaran pribadi minggu ini ${Formatters.rupiah(weekExpense)} telah melewati batas ${Formatters.rupiah(weeklyLimit)}."
        } else {
            "Terpakai ${Formatters.rupiah(weekExpense)} dari ${Formatters.rupiah(weeklyLimit)}. Aman sisa $daysLeft hari: ${Formatters.rupiah(safePerDay)}/hari."
        }

        val openIntent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            app,
            77500 + triggeredThreshold,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(app).notify(77500 + triggeredThreshold, notif)
    }
}
