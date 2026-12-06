package com.quicktranslate.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.notification.NotificationTranslateService

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val store = AppStore.get(context)
            if (store.notificationBarEnabled && store.startNotificationOnBoot) {
                NotificationTranslateService.startOrUpdate(context)
            }
        }
    }
}
