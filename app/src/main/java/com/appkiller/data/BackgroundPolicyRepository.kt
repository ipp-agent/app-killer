package com.appkiller.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.appkiller.shizuku.ShizukuShell

/**
 * Reads and writes per-app background policy through Shizuku.
 *
 * Two independent switches are supported:
 *  - Background activity: app op `RUN_ANY_IN_BACKGROUND`. Restricted maps to `ignore`,
 *    restored maps to `allow` (the default mode of that op).
 *  - Background data: membership in the `restrict-background-blacklist` UID list. This only
 *    blocks background mobile data; Wi-Fi and foreground traffic are unaffected.
 *
 * All methods are blocking and must be called from a background thread.
 */
class BackgroundPolicyRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    /** Lists every installed app (except this one) with its current policy state. */
    fun loadApps(): List<ManagedApp> {
        val restrictedPackages = queryBackgroundRestrictedPackages()
        val restrictedDataUids = queryBackgroundDataRestrictedUids()

        val apps = ArrayList<ManagedApp>()
        for (info in packageManager.getInstalledApplications(0)) {
            if (info.packageName == context.packageName) continue
            val isSystem = (info.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val label = runCatching {
                packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(info.packageName)
            apps.add(
                ManagedApp(
                    packageName = info.packageName,
                    label = label,
                    uid = info.uid,
                    isSystem = isSystem,
                    icon = loadIcon(info),
                    backgroundRestricted = info.packageName in restrictedPackages,
                    backgroundDataRestricted = info.uid in restrictedDataUids
                )
            )
        }
        return apps.sortedWith(
            compareBy<ManagedApp> { it.isSystem }.thenBy { it.label.lowercase() }
        )
    }

    /** Returns null on success, or a human-readable error. */
    fun setBackgroundRestricted(packageName: String, restricted: Boolean): String? {
        val mode = if (restricted) "ignore" else "allow"
        val primary = ShizukuShell.exec(
            "cmd appops set $packageName $BACKGROUND_OP $mode",
            COMMAND_TIMEOUT_MS
        )
        if (primary.success) return null
        // A few ROMs still only know the legacy op name.
        val fallback = ShizukuShell.exec(
            "cmd appops set $packageName $LEGACY_BACKGROUND_OP $mode",
            COMMAND_TIMEOUT_MS
        )
        return if (fallback.success) null else describe(primary)
    }

    /** Returns null on success, or a human-readable error. */
    fun setBackgroundDataRestricted(uid: Int, restricted: Boolean): String? {
        val action = if (restricted) "add" else "remove"
        val result = ShizukuShell.exec(
            "cmd netpolicy $action restrict-background-blacklist $uid",
            COMMAND_TIMEOUT_MS
        )
        return if (result.success) null else describe(result)
    }

    private fun queryBackgroundRestrictedPackages(): Set<String> {
        val errors = mutableListOf<String>()
        for (op in listOf(BACKGROUND_OP, LEGACY_BACKGROUND_OP)) {
            val result = ShizukuShell.exec("cmd appops query-op $op ignore", QUERY_TIMEOUT_MS)
            if (result.success) {
                return result.stdout.lineSequence()
                    .map { it.trim().substringBefore(':').trim() }
                    .filter { PACKAGE_NAME.matches(it) }
                    .toSet()
            }
            errors.add(describe(result))
        }
        throw IllegalStateException("无法读取后台活动状态：${errors.joinToString("；")}")
    }

    /** A missing netpolicy list is treated as "nothing restricted" so the list still works. */
    private fun queryBackgroundDataRestrictedUids(): Set<Int> {
        val result = ShizukuShell.exec(
            "cmd netpolicy list restrict-background-blacklist",
            QUERY_TIMEOUT_MS
        )
        if (!result.success) return emptySet()
        return result.stdout.lineSequence()
            .mapNotNull { UID_LINE.matchEntire(it.trim())?.groupValues?.get(1)?.toIntOrNull() }
            .toSet()
    }

    private fun loadIcon(info: ApplicationInfo): ImageBitmap? = runCatching {
        info.loadIcon(packageManager).toBitmap(ICON_SIZE_PX, ICON_SIZE_PX).asImageBitmap()
    }.getOrNull()

    private fun describe(result: ShizukuShell.ShellResult): String {
        if (result.timedOut) return "超时"
        return result.combined.take(160).ifBlank { "退出码 ${result.exitCode}" }
    }

    private companion object {
        const val BACKGROUND_OP = "RUN_ANY_IN_BACKGROUND"
        const val LEGACY_BACKGROUND_OP = "RUN_IN_BACKGROUND"
        const val QUERY_TIMEOUT_MS = 20_000L
        const val COMMAND_TIMEOUT_MS = 20_000L
        const val ICON_SIZE_PX = 72

        val PACKAGE_NAME = Regex("""[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)*""")
        val UID_LINE = Regex("""(?:uid\s*=\s*)?(\d+)""")
    }
}
