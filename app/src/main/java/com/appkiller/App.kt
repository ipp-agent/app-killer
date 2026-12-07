package com.appkiller

import android.app.Application
import com.appkiller.notification.NotificationHelper
import com.appkiller.shizuku.ShizukuManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
        NotificationHelper.ensureChannel(this)
        ShizukuManager.init(this)
    }
}
