package com.personal.lifeos.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.personal.lifeos.LifeOsApp
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_CONVERT_TRANSFER = "com.personal.lifeos.ACTION_CONVERT_TRANSFER"
        const val ACTION_UNDO_DELETE = "com.personal.lifeos.ACTION_UNDO_DELETE"
        const val EXTRA_TX_ID = "extra_tx_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val txId = intent.getStringExtra(EXTRA_TX_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)
        val app = context.applicationContext as? LifeOsApp ?: return
        val pendingResult = goAsync()

        app.appScope.launch {
            try {
                when (intent.action) {
                    ACTION_CONVERT_TRANSFER -> app.repository.convertToInternalTransfer(txId)
                    ACTION_UNDO_DELETE -> app.repository.deleteTransaction(txId)
                }
                NotificationManagerCompat.from(context).cancel(notifId)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
