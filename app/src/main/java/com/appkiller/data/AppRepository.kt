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
    private val memoryRepository = MemoryRepository(context)

    @Suppress("DEPRECATION")
    fun loadRunningApps(): List<RunningApp> {
        val processNames = loadProcessNames()
        val processCounts = countByPackage(processNames)
        // Memory is best effort: the list still works when PSS cannot be read.
        val memoryByPackage = runCatching { memoryRepository.loadPackageMemory() }
            .getOrDefault(emptyMap())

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
                    icon = loadIcon(packageName),
                    memoryBytes = memoryByPackage[packageName]?.pssBytes ?: 0L
                )
            )
        }
        return apps.sortedWith(
            compareBy<RunningApp> { it.isSystem }.thenBy { it.label.lowercase() }
        )
    }

    /**
     * Enumerates running process names via Shizuku. `ps` output format varies across ROMs and
     * some Shizuku setups hang on `ps`, so multiple strategies are tried in order and reading
     * `/proc/<pid>/cmdline` directly is the fallback. Throws a message that lists every failed
     * attempt so the real cause is visible instead of a bare "exit code -1".
     */
    private fun loadProcessNames(): List<String> {
        data class Strategy(
            val label: String,
            val command: String,
            val namesOnly: Boolean,
            val timeoutMs: Long = 20_000L
        )

        val strategies = listOf(
            Strategy("ps -A -o NAME", "ps -A -o NAME", namesOnly = true),
            Strategy("ps -A", "ps -A", namesOnly = false),
            Strategy("ps", "ps", namesOnly = false),
            Strategy(
                "/proc cmdline",
                """cat /proc/[0-9]*/cmdline 2>/dev/null | tr '\0' '\n'""",
                namesOnly = true,
                timeoutMs = 25_000L
            )
        )

        val errors = mutableListOf<String>()
        for (strategy in strategies) {
            val result = try {
                ShizukuShell.exec(strategy.command, strategy.timeoutMs)
            } catch (t: Throwable) {
                errors.add("${strategy.label}: 异常 ${t.message}")
                continue
            }
            if (result.success && result.stdout.isNotBlank()) {
                val names = if (strategy.namesOnly) {
                    parseNamesOnly(result.stdout)
                } else {
                    parseTable(result.stdout)
                }
                if (names.isNotEmpty()) return names
                errors.add("${strategy.label}: 执行成功但无可解析进程名（输出 ${result.stdout.length} 字符）")
            } else {
                errors.add(describeFailure(strategy.label, result))
            }
        }
        throw IllegalStateException(
            "无法读取进程列表，以下方式均失败：\n" + errors.joinToString("\n")
        )
    }

    /** Parses output where each line is already a process name (e.g. `ps -o NAME` or /proc/cmdline). */
    private fun parseNamesOnly(stdout: String): List<String> =
        stdout.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("[") }
            .map { it.substringBefore(' ').substringBefore('\t').substringBefore(':') }
            .filter { it.isNotEmpty() }
            .toList()

    /** Parses the classic `ps` table: skip the header row and take the last column as the process name. */
    private fun parseTable(stdout: String): List<String> =
        stdout.lineSequence().mapIndexedNotNull { index, line ->
            if (index == 0) return@mapIndexedNotNull null
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@mapIndexedNotNull null
            val lastColumn = trimmed.split(WHITESPACE).lastOrNull() ?: return@mapIndexedNotNull null
            if (lastColumn.startsWith("[")) return@mapIndexedNotNull null
            lastColumn.substringBefore(':').takeIf { it.isNotEmpty() }
        }.toList()

    private fun countByPackage(processNames: List<String>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (name in processNames) {
            val packageName = resolvePackage(name) ?: continue
            if (packageName == context.packageName) continue
            counts[packageName] = (counts[packageName] ?: 0) + 1
        }
        return counts
    }

    private fun describeFailure(label: String, result: ShizukuShell.ShellResult): String {
        val status = if (result.timedOut) "超时" else "exit=${result.exitCode}"
        val output = result.combined.ifBlank { "(无输出)" }
        return "$label: $status，输出：${output.take(160)}"
    }

    private fun resolvePackage(processName: String): String? =
        MemoryParsers.resolvePackageName(processName) { candidate ->
            runCatching { packageManager.getPackageInfo(candidate, 0) }.isSuccess
        }

    private fun loadIcon(packageName: String): ImageBitmap? = runCatching {
        packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
    }.getOrNull()

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
