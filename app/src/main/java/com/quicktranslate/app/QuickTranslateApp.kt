package com.quicktranslate.app

import android.app.Application
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.notification.NotificationTranslateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class QuickTranslateApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        val store = AppStore.get(this)
        if (store.notificationBarEnabled) {
            runCatching {
                NotificationTranslateService.startOrUpdate(this)
            }
        }
    }

    companion object {
        @Volatile
        lateinit var instance: QuickTranslateApp
            private set
    }
}
