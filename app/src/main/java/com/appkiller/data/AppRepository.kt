package com.appkiller.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.appkiller.shizuku.ShizukuShell

/**
 * Reads the process list with Shizuku (`ps`) and maps process names back to installed packages.
 *
 * Mapping is heuristic: `com.foo:service` maps to `com.foo`, and process names that are not
 * packages themselves (e.g. `com.google.android.gms.persistent`) are trimmed by up to two
 * dot-segments until an installed package matches.
 */
class AppRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    @Suppress("DEPRECATION")
    fun loadRunningApps(): List<RunningApp> {
        val processList = loadProcessList()
        if (processList.isBlank()) throw IllegalStateException("无法读取进程列表（ps 输出为空）")
        val processCounts = parseProcessCounts(processList)

        val apps = ArrayList<RunningApp>(processCounts.size)
        processCounts.forEach { (packageName, processCount) ->
            val applicationInfo = try {
                packageManager.getApplicationInfo(packageName, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            } ?: return@forEach

            val isSystem = (applicationInfo.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val label = runCatching {
                packageManager.getApplicationLabel(applicationInfo).toString()
            }.getOrDefault(packageName)
            apps.add(
                RunningApp(
                    packageName = packageName,
                    label = label,
                    isSystem = isSystem,
                    processCount = processCount,
                    icon = loadIcon(packageName)
                )
            )
        }
        return apps.sortedWith(
            compareBy<RunningApp> { it.isSystem }.thenBy { it.label.lowercase() }
        )
    }

    private fun loadProcessList(): String {
        val psA = ShizukuShell.exec("ps -A")
        if (psA.success && psA.stdout.isNotBlank()) return psA.stdout
        val ps = ShizukuShell.exec("ps")
        if (ps.success && ps.stdout.isNotBlank()) return ps.stdout
        throw IllegalStateException(ps.combined.ifBlank { "ps 执行失败，退出码 ${ps.exitCode}" })
    }

    private fun parseProcessCounts(processList: String): Map<String, Int> {
        val counts = HashMap<String, Int>()
        processList.lineSequence().forEachIndexed { index, line ->
            if (index == 0) return@forEachIndexed
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEachIndexed
            val lastColumn = trimmed.split(WHITESPACE).lastOrNull() ?: return@forEachIndexed
            if (lastColumn.startsWith("[")) return@forEachIndexed
            val processName = lastColumn.substringBefore(':')
            val packageName = resolvePackage(processName) ?: return@forEachIndexed
            if (packageName == context.packageName) return@forEachIndexed
            counts[packageName] = (counts[packageName] ?: 0) + 1
        }
        return counts
    }

    private fun resolvePackage(processName: String): String? {
        var candidate = processName
        var attempts = 0
        while (candidate.contains('.') && attempts <= 2) {
            val found = runCatching { packageManager.getPackageInfo(candidate, 0) }.isSuccess
            if (found) return candidate
            candidate = candidate.substringBeforeLast('.')
            attempts++
        }
        return null
    }

    private fun loadIcon(packageName: String): ImageBitmap? = runCatching {
        packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
    }.getOrNull()

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
