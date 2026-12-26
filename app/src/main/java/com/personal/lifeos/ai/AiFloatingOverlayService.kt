package com.personal.lifeos.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.personal.lifeos.MainActivity
import kotlin.math.abs

/**
 * System-Wide Floating AI Agent Dot (melayang di atas aplikasi lain saat diizinkan pengguna).
 * Ketuk 1x dari aplikasi mana pun (WhatsApp, myBCA, Chrome, dll.) untuk langsung membuka
 * Quick AI Agent Sheet di Life OS.
 */
class AiFloatingOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var dotView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        startForeground(NOTIF_ID, buildNotification())
        attachDot()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun attachDot() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val density = resources.displayMetrics.density
        val sizePx = (52 * density).toInt()

        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#111111"))
            setStroke((1.5f * density).toInt(), Color.parseColor("#66FFFFFF"))
        }

        val container = FrameLayout(this).apply {
            background = circleBg
            elevation = 12 * density
            val label = TextView(this@AiFloatingOverlayService).apply {
                text = "AI"
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER
            }
            addView(
                label,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * density).toInt()
            y = (260 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = (initialX + dx).coerceAtLeast(0)
                    params.y = (initialY + dy).coerceAtLeast(60)
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val openIntent = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(EXTRA_OPEN_AI_DOT, true)
                        }
                        startActivity(openIntent)
                    }
                    true
                }
                else -> false
            }
        }

        dotView = container
        runCatching { wm.addView(container, params) }
    }

    override fun onDestroy() {
        dotView?.let { v -> runCatching { windowManager?.removeView(v) } }
        dotView = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Life OS AI Agent Dot",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Tombol melayang cepat untuk memanggil Life OS AI Agent"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            Intent(this, AiFloatingOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Life OS AI Dot aktif")
            .setContentText("Ketuk titik AI di layar kapan saja untuk memberi perintah.")
            .setOngoing(true)
            .addAction(0, "Sembunyikan", stopPending)
            .build()
    }

    companion object {
        const val EXTRA_OPEN_AI_DOT = "extra_open_ai_dot"
        private const val ACTION_STOP = "com.personal.lifeos.ai.STOP_AI_DOT"
        private const val CHANNEL_ID = "lifeos_ai_dot_overlay"
        private const val NOTIF_ID = 4902

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val i = Intent(context, AiFloatingOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AiFloatingOverlayService::class.java))
        }
    }
}
