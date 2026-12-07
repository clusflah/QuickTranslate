package com.quicktranslate.app.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import com.quicktranslate.app.MainActivity
import com.quicktranslate.app.R
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.SupportedLanguages

/**
 * Persistent low-interruption notification bar translator supporting inline RemoteInput typing
 * directly inside the Android notification shade without leaving the foreground app.
 */
class NotificationTranslateService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        ensureChannel(this)
        val notif = buildTranslateNotification(
            context = this,
            translatingQuery = null,
            errorText = null,
        )
        startForegroundSafely(notif)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            AppStore.get(this).notificationBarEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        val translatingQuery = intent?.getStringExtra(EXTRA_TRANSLATING_QUERY)
        val errorText = intent?.getStringExtra(EXTRA_ERROR_TEXT)
        val notif = buildTranslateNotification(
            context = this,
            translatingQuery = translatingQuery,
            errorText = errorText,
        )
        startForegroundSafely(notif)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "quick_translate_bar_v3"
        const val NOTIF_ID = 4101
        const val KEY_REMOTE_TEXT = "key_notification_translate_input"
        const val ACTION_STOP_SERVICE = "com.quicktranslate.app.action.STOP_NOTIF_TRANSLATE"
        const val EXTRA_TRANSLATING_QUERY = "extra_translating_query"
        const val EXTRA_ERROR_TEXT = "extra_error_text"

        @Volatile
        var running: Boolean = false
            private set

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService<NotificationManager>() ?: return
            // Remove older channels so the new VISIBILITY_SECRET lock-screen rule takes effect immediately on upgrade
            runCatching { nm.deleteNotificationChannel("quick_translate_bar_channel") }
            runCatching { nm.deleteNotificationChannel("quick_translate_bar_v2") }

            val channel = NotificationChannel(
                CHANNEL_ID,
                "通知栏快捷输入翻译",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "常驻通知栏，无声不打扰、锁屏隐藏，解锁后下拉点击「输入」即可原地打字秒译"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            nm.createNotificationChannel(channel)
        }

        fun startOrUpdate(
            context: Context,
            translatingQuery: String? = null,
            errorText: String? = null,
        ) {
            val appCtx = context.applicationContext
            val srvIntent = Intent(appCtx, NotificationTranslateService::class.java).apply {
                if (translatingQuery != null) putExtra(EXTRA_TRANSLATING_QUERY, translatingQuery)
                if (errorText != null) putExtra(EXTRA_ERROR_TEXT, errorText)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(srvIntent)
                } else {
                    appCtx.startService(srvIntent)
                }
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, NotificationTranslateService::class.java))
                NotificationManagerCompat.from(appCtx).cancel(NOTIF_ID)
            }
        }

        fun refreshPostedNotification(
            context: Context,
            translatingQuery: String? = null,
            errorText: String? = null,
        ) {
            ensureChannel(context)
            val notif = buildTranslateNotification(context, translatingQuery, errorText)
            runCatching {
                NotificationManagerCompat.from(context).notify(NOTIF_ID, notif)
            }
        }

        fun buildTranslateNotification(
            context: Context,
            translatingQuery: String?,
            errorText: String?,
        ): Notification {
            val store = AppStore.get(context)
            val targetShort = SupportedLanguages.shortOf(store.targetLang)
            val lastOrig = store.lastNotificationOriginal
            val lastTrans = store.lastNotificationTranslated

            // Open MainActivity when tapping notification body
            val openAppPi = PendingIntent.getActivity(
                context,
                600,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Action 1: Inline RemoteInput (MUST be FLAG_MUTABLE on Android 12+ with explicit package/component!)
            val remoteInputFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyIntent = Intent(context, NotificationTranslateReceiver::class.java).apply {
                action = NotificationTranslateReceiver.ACTION_INLINE_TRANSLATE
                setPackage(context.packageName)
            }
            val replyPi = PendingIntent.getBroadcast(context, 601, replyIntent, remoteInputFlags)
            val remoteInput = RemoteInput.Builder(KEY_REMOTE_TEXT)
                .setLabel("输入要翻译的内容 (目标: $targetShort，中英智能互译)")
                .build()

            val inlineAction = NotificationCompat.Action.Builder(
                R.drawable.ic_stat_translate,
                "输入",
                replyPi
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(false)
                .build()

            val immutableBroadcastFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val hasContentToClear = lastTrans.isNotBlank() || !errorText.isNullOrBlank()

            // Action 2: Copy when translation exists; Cycle Target Lang when idle
            val secondAction = if (lastTrans.isNotBlank()) {
                val copyIntent = Intent(context, NotificationTranslateReceiver::class.java).apply {
                    action = NotificationTranslateReceiver.ACTION_COPY_TRANSLATED
                    setPackage(context.packageName)
                }
                val copyPi = PendingIntent.getBroadcast(context, 602, copyIntent, immutableBroadcastFlags)
                NotificationCompat.Action.Builder(0, "复制", copyPi).build()
            } else {
                val cycleLangIntent = Intent(context, NotificationTranslateReceiver::class.java).apply {
                    action = NotificationTranslateReceiver.ACTION_CYCLE_TARGET_LANG
                    setPackage(context.packageName)
                }
                val cyclePi = PendingIntent.getBroadcast(context, 603, cycleLangIntent, immutableBroadcastFlags)
                NotificationCompat.Action.Builder(0, "目标:$targetShort", cyclePi).build()
            }

            // Action 3: Clear when translation/error exists; Summon Floating HUD when idle (AOSP max 3 actions)
            val thirdAction = if (hasContentToClear) {
                val clearIntent = Intent(context, NotificationTranslateReceiver::class.java).apply {
                    action = NotificationTranslateReceiver.ACTION_CLEAR_RESULT
                    setPackage(context.packageName)
                }
                val clearPi = PendingIntent.getBroadcast(context, 605, clearIntent, immutableBroadcastFlags)
                NotificationCompat.Action.Builder(0, "清空", clearPi).build()
            } else {
                val hudIntent = Intent(context, NotificationTranslateReceiver::class.java).apply {
                    action = NotificationTranslateReceiver.ACTION_TOGGLE_HUD
                    setPackage(context.packageName)
                }
                val hudPi = PendingIntent.getBroadcast(context, 604, hudIntent, immutableBroadcastFlags)
                NotificationCompat.Action.Builder(0, "悬浮窗", hudPi).build()
            }

            val title: String
            val collapsedText: String
            val expandedBigText: String

            when {
                !translatingQuery.isNullOrBlank() -> {
                    title = "正在翻译..."
                    collapsedText = translatingQuery
                    expandedBigText = "原文：$translatingQuery\n正在请求翻译引擎，请稍候..."
                }
                !errorText.isNullOrBlank() -> {
                    title = "翻译失败"
                    collapsedText = errorText
                    expandedBigText = "错误：$errorText\n请检查网络连接或点击「输入」重试。"
                }
                lastTrans.isNotBlank() -> {
                    title = "译：${lastTrans.replace('\n', ' ').take(48)}"
                    collapsedText = "原：${lastOrig.replace('\n', ' ').take(48)}"
                    expandedBigText = "译文：$lastTrans\n原文：$lastOrig"
                }
                else -> {
                    title = "极速译 · 通知栏随时输入翻译 (目标: $targetShort)"
                    collapsedText = "点击下方「输入」直接在通知栏打字秒译，或点「悬浮窗」捕获屏幕"
                    expandedBigText = collapsedText
                }
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_translate)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setContentTitle(title)
                .setContentText(collapsedText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBigText))
                .setContentIntent(openAppPi)
                .addAction(inlineAction)
                .addAction(secondAction)
                .addAction(thirdAction)
                .build()
        }
    }
}
