package com.appkiller.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Re-arms all stored alarms after a reboot or an app update, because the system clears them.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_QUICKBOOT -> {
                runCatching { TaskScheduler.rescheduleAll(context.applicationContext) }
                    .onFailure { Log.w(TAG, "Failed to restore scheduled tasks", it) }
            }
        }
    }

    private companion object {
        const val TAG = "BootReceiver"
        const val ACTION_QUICKBOOT = "android.intent.action.QUICKBOOT_POWERON"
    }
}
