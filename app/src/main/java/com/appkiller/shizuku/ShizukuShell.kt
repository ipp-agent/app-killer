package com.appkiller.shizuku

import android.content.pm.PackageManager
import android.os.SystemClock
import rikka.shizuku.Shizuku

/**
 * Runs shell commands with the identity of the Shizuku service (ADB shell uid 2000, or root when
 * Shizuku itself was started with root). Every call is guarded by a binder liveness check.
 */
object ShizukuShell {

    data class ShellResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val timedOut: Boolean = false
    ) {
        val success: Boolean get() = exitCode == 0
        val combined: String
            get() = listOf(stdout, stderr).filter { it.isNotBlank() }.joinToString("\n").trim()
    }

    fun isBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean {
        if (!isBinderAlive()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    /** Waits for the binder to become available, e.g. when a broadcast starts a fresh process. */
    fun waitForBinder(timeoutMs: Long): Boolean {
        val start = SystemClock.elapsedRealtime()
        while (true) {
            if (isBinderAlive()) return true
            if (SystemClock.elapsedRealtime() - start >= timeoutMs) return false
            runCatching { Thread.sleep(100L) }
        }
    }

    /**
     * Executes [command] through `/system/bin/sh` as the Shizuku service user, via a bound
     * [UserService] process (the deprecated `Shizuku.newProcess` is no longer used because it
     * hangs on current Shizuku server versions).
     *
     * Call from a background thread: this performs blocking IPC.
     */
    fun exec(command: String, timeoutMs: Long = 20_000L): ShellResult {
        check(isBinderAlive()) { "Shizuku 服务未运行" }
        check(hasPermission()) { "未获得 Shizuku 授权" }
        return UserServiceClient.exec(command, timeoutMs)
    }
}
