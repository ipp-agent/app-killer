package com.appkiller.data

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.appkiller.shizuku.ShizukuShell

/**
 * Reads system memory (/proc/meminfo) and per-app proportional memory (PSS) through Shizuku,
 * with Android-framework fallbacks when the shell is unavailable.
 *
 * Per-process PSS comes from the `Total PSS by process:` table of `dumpsys meminfo`, which the
 * shell user can read for every process. `/proc/<pid>/smaps_rollup` is only tried as a fallback:
 * on Android 9+ it is not readable by the shell user for other apps' processes, so it usually
 * only covers a handful of processes.
 *
 * All methods are blocking and must be called from a background thread.
 */
class MemoryRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager
    private val activityManager: ActivityManager? =
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    /** System memory from /proc/meminfo, or ActivityManager basics when the shell cannot be used. */
    fun loadSystemMemory(): SystemMemory? {
        val threshold = runCatching {
            val info = ActivityManager.MemoryInfo()
            activityManager?.getMemoryInfo(info)
            info.threshold
        }.getOrDefault(0L).coerceAtLeast(0L)

        val proc = readProcMeminfo()
        if (proc != null) {
            return SystemMemory(
                totalBytes = proc.totalKb * 1024L,
                availableBytes = proc.availableKb * 1024L,
                freeBytes = proc.freeKb * 1024L,
                cacheBytes = (proc.buffersKb + proc.cachedKb + proc.sReclaimableKb) * 1024L,
                swapTotalBytes = proc.swapTotalKb * 1024L,
                swapUsedBytes = (proc.swapTotalKb - proc.swapFreeKb).coerceAtLeast(0L) * 1024L,
                thresholdBytes = threshold,
                detailed = true
            )
        }

        val am = activityManager ?: return null
        return runCatching {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            if (info.totalMem <= 0L) {
                null
            } else {
                SystemMemory(
                    totalBytes = info.totalMem,
                    availableBytes = info.availMem,
                    freeBytes = info.availMem,
                    cacheBytes = 0L,
                    swapTotalBytes = 0L,
                    swapUsedBytes = 0L,
                    thresholdBytes = info.threshold.coerceAtLeast(0L),
                    detailed = false
                )
            }
        }.getOrNull()
    }

    private fun readProcMeminfo(): MeminfoValues? {
        if (!ShizukuShell.hasPermission()) return null
        return runCatching {
            val result = ShizukuShell.exec("cat /proc/meminfo", QUERY_TIMEOUT_MS)
            if (!result.success) null else MemoryParsers.parseMeminfo(result.stdout)
        }.getOrNull()
    }

    /** Aggregated PSS per installed package. Empty when memory cannot be read. */
    fun loadPackageMemory(): Map<String, PackageMemory> {
        if (!ShizukuShell.hasPermission()) return emptyMap()
        val byDumpsys = loadProcessPssByDumpsys()
        if (byDumpsys.isNotEmpty()) return aggregate(byDumpsys)
        val bySmaps = loadProcessPssBySmaps()
        if (bySmaps.isNotEmpty()) return aggregate(bySmaps)
        return emptyMap()
    }

    /** Per-app memory usage (excluding this app), sorted by PSS descending. */
    fun loadAppMemory(): List<AppMemory> {
        val memory = loadPackageMemory()
        val apps = ArrayList<AppMemory>(memory.size)
        memory.forEach { (packageName, info) ->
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
                AppMemory(
                    packageName = packageName,
                    label = label,
                    isSystem = isSystem,
                    icon = loadIcon(applicationInfo),
                    pssBytes = info.pssBytes,
                    processCount = info.processCount
                )
            )
        }
        return apps.sortedByDescending { it.pssBytes }
    }

    /** Fallback path: `ps` pid/name table joined with PSS from `/proc/<pid>/smaps_rollup`. */
    private fun loadProcessPssBySmaps(): Map<String, Long> {
        val entries = loadProcessEntries()
        if (entries.isEmpty()) return emptyMap()
        val result = ShizukuShell.exec(SMAPS_COMMAND, QUERY_TIMEOUT_MS)
        if (result.stdout.isBlank()) return emptyMap()
        val pssByPid = MemoryParsers.parseSmapsPss(result.stdout)
        if (pssByPid.isEmpty()) return emptyMap()
        val byName = HashMap<String, Long>()
        for (entry in entries) {
            val pssKb = pssByPid[entry.pid] ?: continue
            val name = entry.name.trim()
            if (name.isEmpty()) continue
            byName[name] = (byName[name] ?: 0L) + pssKb
        }
        return byName
    }

    private fun loadProcessEntries(): List<ProcessEntry> {
        val strategies = listOf("ps -A -o PID,NAME", "ps -A", "ps")
        for (command in strategies) {
            val result = runCatching { ShizukuShell.exec(command, QUERY_TIMEOUT_MS) }.getOrNull()
                ?: continue
            if (!result.success || result.stdout.isBlank()) continue
            val entries = MemoryParsers.parsePsTable(result.stdout)
                .ifEmpty { MemoryParsers.parsePidNameLines(result.stdout) }
            if (entries.isNotEmpty()) return entries
        }
        return emptyList()
    }

    /** Primary path: parse the `Total PSS by process:` table of `dumpsys meminfo`. */
    private fun loadProcessPssByDumpsys(): Map<String, Long> {
        return runCatching {
            val result = ShizukuShell.exec("dumpsys meminfo", DUMPSYS_TIMEOUT_MS)
            if (result.stdout.isBlank()) emptyMap() else MemoryParsers.parseDumpsysPss(result.stdout)
        }.getOrDefault(emptyMap())
    }

    private fun aggregate(pssByProcessName: Map<String, Long>): Map<String, PackageMemory> {
        val sums = HashMap<String, Long>()
        val counts = HashMap<String, Int>()
        for ((processName, pssKb) in pssByProcessName) {
            if (pssKb <= 0L) continue
            val packageName = resolvePackage(processName) ?: continue
            if (packageName == context.packageName) continue
            sums[packageName] = (sums[packageName] ?: 0L) + pssKb
            counts[packageName] = (counts[packageName] ?: 0) + 1
        }
        val result = HashMap<String, PackageMemory>(sums.size)
        sums.forEach { (packageName, pssKb) ->
            result[packageName] = PackageMemory(pssKb * 1024L, counts[packageName] ?: 1)
        }
        return result
    }

    private fun resolvePackage(processName: String): String? =
        MemoryParsers.resolvePackageName(processName) { candidate ->
            runCatching { packageManager.getPackageInfo(candidate, 0) }.isSuccess
        }

    private fun loadIcon(applicationInfo: ApplicationInfo): ImageBitmap? = runCatching {
        applicationInfo.loadIcon(packageManager).toBitmap(ICON_SIZE_PX, ICON_SIZE_PX).asImageBitmap()
    }.getOrNull()

    private companion object {
        const val QUERY_TIMEOUT_MS = 20_000L
        const val DUMPSYS_TIMEOUT_MS = 30_000L
        const val ICON_SIZE_PX = 72
        const val SMAPS_COMMAND = "grep -H '^Pss:' /proc/[0-9]*/smaps_rollup 2>/dev/null"
    }
}
