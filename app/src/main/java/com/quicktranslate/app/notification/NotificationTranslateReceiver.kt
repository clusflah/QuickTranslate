package com.quicktranslate.app.notification

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.RemoteInput
import androidx.core.content.getSystemService
import com.quicktranslate.app.MainActivity
import com.quicktranslate.app.QuickTranslateApp
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.overlay.TranslateOverlayHost
import com.quicktranslate.app.overlay.TranslateOverlayService
import com.quicktranslate.app.privilege.SystemPrivilegeManager
import com.quicktranslate.app.translate.TranslationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles zero-activity Notification Shade actions:
 * 1. Direct RemoteInput typing -> translates in background & updates notification in-place!
 * 2. 1-tap Copy Translated Text
 * 3. Summon / Toggle Floating HUD
 */
class NotificationTranslateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val store = AppStore.get(context)

        when (action) {
            ACTION_INLINE_TRANSLATE -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val typed = results?.getCharSequence(NotificationTranslateService.KEY_REMOTE_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()

                if (typed.isEmpty()) {
                    NotificationTranslateService.refreshPostedNotification(context)
                    return
                }

                // Immediately acknowledge RemoteInput spinner with "Translating..." state
                NotificationTranslateService.refreshPostedNotification(
                    context = context,
                    translatingQuery = typed,
                )

                val pendingResult = goAsync()
                QuickTranslateApp.instance.appScope.launch(Dispatchers.IO) {
                    try {
                        val res = TranslationRepository.translateInput(
                            context = context,
                            rawText = typed,
                            recordToHistory = true,
                        )
                        res.onSuccess { out ->
                            store.lastNotificationOriginal = out.originalText
                            store.lastNotificationTranslated = out.translatedText
                            NotificationTranslateService.refreshPostedNotification(context)
                        }.onFailure { err ->
                            NotificationTranslateService.refreshPostedNotification(
                                context = context,
                                errorText = err.message ?: "网络请求失败"
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_COPY_TRANSLATED -> {
                val trans = store.lastNotificationTranslated
                if (trans.isNotBlank()) {
                    context.getSystemService<ClipboardManager>()
                        ?.setPrimaryClip(ClipData.newPlainText("QuickTranslate", trans))
                    Toast.makeText(context, "已复制译文到剪贴板", Toast.LENGTH_SHORT).show()
                }
            }

            ACTION_CLEAR_RESULT -> {
                store.lastNotificationOriginal = ""
                store.lastNotificationTranslated = ""
                NotificationTranslateService.refreshPostedNotification(context)
            }

            ACTION_CYCLE_TARGET_LANG -> {
                val order = listOf("zh-CN", "en", "ja", "ko")
                val idx = order.indexOfFirst { it.equals(store.targetLang, ignoreCase = true) }
                store.targetLang = order[(idx + 1) % order.size]
                NotificationTranslateService.refreshPostedNotification(context)
            }

            ACTION_TOGGLE_HUD -> {
                if (TranslateOverlayHost.isShowing) {
                    QuickTranslateApp.instance.appScope.launch(Dispatchers.Main) {
                        TranslateOverlayHost.dismiss()
                    }
                } else if (SystemPrivilegeManager.canDrawTranslateOverlay(context)) {
                    TranslateOverlayService.launchOrShow(context)
                } else {
                    Toast.makeText(context, "请先在极速译权限中心开启无障碍或悬浮窗权限", Toast.LENGTH_LONG).show()
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_INLINE_TRANSLATE = "com.quicktranslate.app.notif.INLINE_TRANSLATE"
        const val ACTION_COPY_TRANSLATED = "com.quicktranslate.app.notif.COPY_TRANSLATED"
        const val ACTION_CLEAR_RESULT = "com.quicktranslate.app.notif.CLEAR_RESULT"
        const val ACTION_CYCLE_TARGET_LANG = "com.quicktranslate.app.notif.CYCLE_LANG"
        const val ACTION_TOGGLE_HUD = "com.quicktranslate.app.notif.TOGGLE_HUD"
    }
}
