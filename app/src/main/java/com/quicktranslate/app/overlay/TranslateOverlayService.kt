package com.quicktranslate.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import com.quicktranslate.app.R

/**
 * Fallback ForegroundService hosting [TranslateOverlayHost] when SYSTEM_ALERT_WINDOW is used
 * without TranslateAccessibilityService active.
 */
class TranslateOverlayService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startOverlayForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CLOSE -> {
                TranslateOverlayHost.dismiss(notifyOwner = false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MINI -> {
                TranslateOverlayHost.toggleMinimized()
                return START_NOT_STICKY
            }
        }

        val initialText = intent?.getStringExtra(EXTRA_INITIAL_TEXT).orEmpty()
        val autoCapture = intent?.getBooleanExtra(EXTRA_AUTO_CAPTURE, false) == true
        val shown = TranslateOverlayHost.show(
            context = this,
            interactiveFocus = false,
            initialInputText = initialText,
            autoCapture = autoCapture,
            onDismissed = { stopSelf() },
        )
        if (!shown) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        TranslateOverlayHost.onConfigurationChanged()
    }

    override fun onDestroy() {
        if (TranslateOverlayHost.isShowing && !TranslateOverlayHost.usingAccessibilityOverlay) {
            TranslateOverlayHost.dismiss(notifyOwner = false)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService<NotificationManager>() ?: return
        runCatching { nm.deleteNotificationChannel("quick_translate_overlay_fgs") }
        val channel = NotificationChannel(
            CHANNEL_ID,
            "悬浮窗翻译服务",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)
    }

    private fun startOverlayForeground() {
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val miniPi = PendingIntent.getService(
            this, 501, Intent(this, TranslateOverlayService::class.java).setAction(ACTION_TOGGLE_MINI), piFlags
        )
        val closePi = PendingIntent.getService(
            this, 502, Intent(this, TranslateOverlayService::class.java).setAction(ACTION_CLOSE), piFlags
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_translate)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentTitle("极速译悬浮窗运行中")
            .setContentText("点击折叠或关闭悬浮窗")
            .setContentIntent(miniPi)
            .addAction(0, "折叠/展开", miniPi)
            .addAction(0, "关闭悬浮窗", closePi)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "quick_translate_overlay_fgs_v2"
        private const val NOTIF_ID = 4102
        const val ACTION_CLOSE = "com.quicktranslate.app.action.OVERLAY_CLOSE"
        const val ACTION_TOGGLE_MINI = "com.quicktranslate.app.action.OVERLAY_MINI"
        const val EXTRA_INITIAL_TEXT = "extra_initial_text"
        const val EXTRA_AUTO_CAPTURE = "extra_auto_capture"

        fun launchOrShow(
            context: Context,
            initialText: String = "",
            autoCapture: Boolean = false,
        ) {
            // If Accessibility is connected, host directly via TYPE_ACCESSIBILITY_OVERLAY without FGS!
            val shownDirectly = TranslateOverlayHost.show(
                context = context,
                interactiveFocus = initialText.isNotBlank(),
                initialInputText = initialText,
                autoCapture = autoCapture,
            )
            if (shownDirectly && TranslateOverlayHost.usingAccessibilityOverlay) {
                return
            }
            val srvIntent = Intent(context, TranslateOverlayService::class.java).apply {
                if (initialText.isNotBlank()) putExtra(EXTRA_INITIAL_TEXT, initialText)
                putExtra(EXTRA_AUTO_CAPTURE, autoCapture)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(srvIntent)
                } else {
                    context.startService(srvIntent)
                }
            }
        }
    }
}
