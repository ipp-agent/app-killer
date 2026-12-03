package com.appkiller.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.appkiller.IUserService
import rikka.shizuku.Shizuku

/**
 * Binds the Shizuku [UserService] and exposes a blocking [exec] that returns a [ShizukuShell.ShellResult].
 *
 * Binding is asynchronous, so the first [exec] after the service (re)starts may block up to
 * `timeoutMs` while waiting for `onServiceConnected`. Callers always run on background threads.
 */
object UserServiceClient {

    private const val TAG = "UserServiceClient"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var service: IUserService? = null

    @Volatile
    private var bound = false

    private val lock = Object()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.takeIf { it.pingBinder() }?.let { IUserService.Stub.asInterface(it) }
            synchronized(lock) { lock.notifyAll() }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    private fun buildArgs(context: Context): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(ComponentName(context.packageName, UserService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(false)
            .version(1)

    fun bind(context: Context) {
        appContext = context.applicationContext
        if (service != null || bound) return
        if (!ShizukuShell.hasPermission()) return
        runCatching {
            Shizuku.bindUserService(buildArgs(context.applicationContext), connection)
            bound = true
        }.onFailure {
            bound = false
            Log.w(TAG, "bindUserService failed", it)
        }
    }

    fun unbind() {
        val ctx = appContext
        if (bound && ctx != null) {
            runCatching { Shizuku.unbindUserService(buildArgs(ctx), connection, true) }
                .onFailure { Log.w(TAG, "unbindUserService failed", it) }
        }
        bound = false
        service = null
        synchronized(lock) { lock.notifyAll() }
    }

    fun exec(command: String, timeoutMs: Long): ShizukuShell.ShellResult {
        ensureBound()
        val svc = waitForService(timeoutMs)
            ?: return ShizukuShell.ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = "UserService 连接超时（${timeoutMs}ms）",
                timedOut = true
            )
        val raw = try {
            svc.exec(command, timeoutMs.toInt())
        } catch (t: Throwable) {
            // Binder died or the remote process crashed: clear it so the next call rebinds.
            service = null
            return ShizukuShell.ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = "UserService 调用失败: ${t.message}",
                timedOut = false
            )
        }
        return ShizukuShell.ShellResult(
            exitCode = raw.getOrNull(0)?.toIntOrNull() ?: -1,
            stdout = raw.getOrNull(1).orEmpty(),
            stderr = raw.getOrNull(2).orEmpty(),
            timedOut = false
        )
    }

    private fun ensureBound() {
        val ctx = appContext
        if (service == null && ctx != null) bind(ctx)
    }

    private fun waitForService(timeoutMs: Long): IUserService? {
        val start = SystemClock.elapsedRealtime()
        synchronized(lock) {
            while (service == null) {
                val remain = timeoutMs - (SystemClock.elapsedRealtime() - start)
                if (remain <= 0) return null
                try {
                    lock.wait(remain)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            return service
        }
    }
}
