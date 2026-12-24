package com.personal.lifeos.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.personal.lifeos.MainActivity
import com.personal.lifeos.R
import com.personal.lifeos.vpn.LifeOsVpnService
import com.personal.lifeos.vpn.VpnPhase
import com.personal.lifeos.vpn.VpnStateHolder

class ShieldNfcWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_SHIELD) {
            val running = VpnStateHolder.state.value.isRunning
            if (running) {
                LifeOsVpnService.stop(context.applicationContext)
            } else {
                val prep = VpnService.prepare(context.applicationContext)
                if (prep == null) {
                    LifeOsVpnService.start(context.applicationContext)
                } else {
                    val openVpn = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION, LifeOsWidgetProvider.ACTION_OPEN_VPN)
                    }
                    context.startActivity(openVpn)
                }
            }
            refreshAll(context.applicationContext)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateInternal(context.applicationContext, appWidgetManager, appWidgetIds)
    }

    companion object {
        const val ACTION_TOGGLE_SHIELD = "com.personal.lifeos.widget.TOGGLE_SHIELD"

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, ShieldNfcWidgetProvider::class.java))
            if (ids == null || ids.isEmpty()) return
            updateInternal(appCtx, manager, ids)
        }

        private fun updateInternal(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray
        ) {
            val st = VpnStateHolder.state.value
            val isConnected = st.phase == VpnPhase.CONNECTED
            val isConnecting = st.phase == VpnPhase.CONNECTING

            val stateText = when {
                isConnected -> "● Terlindungi"
                isConnecting -> "● Menyambungkan..."
                else -> "○ Nonaktif"
            }
            val subText = when {
                isConnected -> st.activeKind.shortBadge
                isConnecting -> "Menyiapkan terowongan"
                else -> "Ketuk Nyalakan"
            }
            val btnText = if (st.isRunning) "Matikan" else "Nyalakan"
            val stateColor = ContextCompat.getColor(
                context,
                if (isConnected) R.color.widget_accent_emerald else R.color.widget_text_primary
            )

            val openVpnIntent = PendingIntent.getActivity(
                context,
                9300,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    putExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION, LifeOsWidgetProvider.ACTION_OPEN_VPN)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val toggleIntent = PendingIntent.getBroadcast(
                context,
                9301,
                Intent(context, ShieldNfcWidgetProvider::class.java).apply {
                    action = ACTION_TOGGLE_SHIELD
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val openNfcIntent = PendingIntent.getActivity(
                context,
                9302,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    putExtra(LifeOsWidgetProvider.EXTRA_WIDGET_ACTION, LifeOsWidgetProvider.ACTION_OPEN_NFC)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in widgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_shield_nfc)
                views.setTextViewText(R.id.shieldWidgetState, stateText)
                views.setTextColor(R.id.shieldWidgetState, stateColor)
                views.setTextViewText(R.id.shieldWidgetSub, subText)
                views.setTextViewText(R.id.shieldWidgetToggleBtn, btnText)

                views.setOnClickPendingIntent(R.id.shieldWidgetStatusArea, openVpnIntent)
                views.setOnClickPendingIntent(R.id.shieldWidgetToggleBtn, toggleIntent)
                views.setOnClickPendingIntent(R.id.shieldWidgetNfcBtn, openNfcIntent)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
