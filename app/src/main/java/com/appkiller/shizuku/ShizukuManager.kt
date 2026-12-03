package com.appkiller.shizuku

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * Tracks the Shizuku service lifecycle and the permission state.
 * All binder calls are wrapped because the binder can die at any time (service restart / device reboot).
 */
object ShizukuManager {

    private const val TAG = "ShizukuManager"
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE = 1001

    data class State(
        val binderAlive: Boolean = false,
        val permissionGranted: Boolean = false,
        val shizukuInstalled: Boolean = false,
        val deniedPermanently: Boolean = false
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var listenersRegistered = false

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!listenersRegistered) {
            listenersRegistered = true
            runCatching {
                Shizuku.addBinderReceivedListener { refresh() }
                Shizuku.addBinderDeadListener { refresh() }
                Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
            }.onFailure { Log.w(TAG, "Failed to register Shizuku listeners", it) }
        }
        refresh()
    }

    fun refresh() {
        val context = appContext
        val installed = context != null && isShizukuInstalled(context)
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val denied = alive && !granted && runCatching {
            Shizuku.shouldShowRequestPermissionRationale()
        }.getOrDefault(false)
        _state.value = State(
            binderAlive = alive,
            permissionGranted = granted,
            shizukuInstalled = installed,
            deniedPermanently = denied
        )
        // Keep the Shizuku UserService bound while permission is granted, and drop it otherwise.
        if (granted && context != null) {
            UserServiceClient.bind(context)
        } else {
            UserServiceClient.unbind()
        }
    }

    /** Returns false when the Shizuku binder is not available (service not running / not installed). */
    fun requestPermission(): Boolean {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return false
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }.onFailure { Log.w(TAG, "requestPermission failed", it) }.getOrDefault(false)
    }

    fun isShizukuInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun openShizuku(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openDownloadPage(context: Context): Boolean = openUrl(context, "https://shizuku.rikka.app/download/")

    private fun openUrl(context: Context, url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
