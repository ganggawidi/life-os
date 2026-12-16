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
import com.personal.lifeos.MainActivity
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.util.Formatters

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
}
