package com.appkiller.data

/** A process entry from `ps`: PID together with its process name (e.g. `com.foo:remote`). */
data class ProcessEntry(val pid: Int, val name: String)

/** Raw fields of `/proc/meminfo` that are relevant for the memory screen (all in kB). */
data class MeminfoValues(
    val totalKb: Long,
    val freeKb: Long,
    val availableKb: Long,
    val buffersKb: Long,
    val cachedKb: Long,
    val sReclaimableKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long
)

/**
 * Pure parsers for the shell outputs used by the memory screen. Kept free of Android imports
 * so they can be exercised by plain JVM unit tests.
 */
object MemoryParsers {

    private val WHITESPACE = Regex("\\s+")
    private val PID_PIPE = Regex("""^(\d+)\s*\|""")
    private val PID_FILE = Regex("""^/proc/(\d+)/""")
    private val PSS_VALUE = Regex("""Pss:\s*(\d+)\s*kB""")
    private val DUMPSYS_PROCESS = Regex("""^([\d,]+)K:\s+(\S+)""")

    /** Parses `/proc/meminfo`. Returns null when MemTotal is missing or invalid. */
    fun parseMeminfo(text: String): MeminfoValues? {
        val values = HashMap<String, Long>()
        text.lineSequence().forEach { line ->
            val index = line.indexOf(':')
            if (index <= 0) return@forEach
            val key = line.substring(0, index).trim()
            val number = line.substring(index + 1).trim()
                .split(WHITESPACE)
                .firstOrNull()
                ?.toLongOrNull()
            if (number != null) values[key] = number
        }
        val total = values["MemTotal"]?.takeIf { it > 0L } ?: return null
        val free = values["MemFree"] ?: 0L
        val buffers = values["Buffers"] ?: 0L
        val cached = values["Cached"] ?: 0L
        val sReclaimable = values["SReclaimable"] ?: 0L
        // Kernels before 3.14 do not expose MemAvailable; estimate it from cache instead.
        val available = (values["MemAvailable"] ?: (free + buffers + cached + sReclaimable))
            .coerceIn(0L, total)
        return MeminfoValues(
            totalKb = total,
            freeKb = free.coerceIn(0L, total),
            availableKb = available,
            buffersKb = buffers,
            cachedKb = cached,
            sReclaimableKb = sReclaimable,
            swapTotalKb = values["SwapTotal"] ?: 0L,
            swapFreeKb = values["SwapFree"] ?: 0L
        )
    }

    /**
     * Parses PSS lines from `/proc/<pid>/smaps_rollup`. Accepts both `grep -H` output
     * (`/proc/123/smaps_rollup:Pss: 123 kB`) and `123|Pss: 123 kB` lines.
     * Returns pid -> PSS in kB.
     */
    fun parseSmapsPss(stdout: String): Map<Int, Long> {
        val result = HashMap<Int, Long>()
        stdout.lineSequence().forEach { raw ->
            val line = raw.trim()
            val pid = (PID_FILE.find(line) ?: PID_PIPE.find(line))
                ?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            val pss = PSS_VALUE.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: return@forEach
            result[pid] = (result[pid] ?: 0L) + pss
        }
        return result
    }

    /**
     * Parses the `Total PSS by process:` table of `dumpsys meminfo`
     * (`154,231K: com.foo (pid 123)`). Returns process name -> PSS in kB.
     */
    fun parseDumpsysPss(stdout: String): Map<String, Long> {
        val result = LinkedHashMap<String, Long>()
        var inSection = false
        stdout.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("Total PSS by process:")) {
                inSection = true
                return@forEach
            }
            if (!inSection) return@forEach
            if (line.isEmpty()) {
                if (result.isNotEmpty()) inSection = false
                return@forEach
            }
            val match = DUMPSYS_PROCESS.find(line)
            if (match != null) {
                val kb = match.groupValues[1].replace(",", "").toLongOrNull() ?: return@forEach
                val name = match.groupValues[2]
                result[name] = (result[name] ?: 0L) + kb
            } else if (result.isNotEmpty()) {
                inSection = false
            }
        }
        return result
    }

    /** Parses `ps` tables whose header contains PID and NAME (e.g. `ps -A`, `ps -A -o PID,NAME`). */
    fun parsePsTable(stdout: String): List<ProcessEntry> {
        val lines = stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val headerIndex = lines.indexOfFirst { line ->
            val tokens = line.split(WHITESPACE)
            "PID" in tokens && ("NAME" in tokens || "CMD" in tokens || "ARGS" in tokens)
        }
        if (headerIndex < 0) return emptyList()
        val header = lines[headerIndex].split(WHITESPACE)
        val pidIndex = header.indexOf("PID")
        val nameIndex = listOf("NAME", "CMD", "ARGS")
            .map { header.indexOf(it) }
            .firstOrNull { it >= 0 }
            ?: (header.size - 1)
        return lines.drop(headerIndex + 1).mapNotNull { line ->
            val tokens = line.split(WHITESPACE)
            if (tokens.size <= maxOf(pidIndex, nameIndex)) return@mapNotNull null
            val pid = tokens[pidIndex].toIntOrNull() ?: return@mapNotNull null
            val name = tokens[nameIndex]
            if (name.isBlank() || name.startsWith("[")) return@mapNotNull null
            ProcessEntry(pid, name)
        }
    }

    /** Parses headerless `PID NAME` lines (e.g. `ps -A -o PID,NAME` on some ROMs). */
    fun parsePidNameLines(stdout: String): List<ProcessEntry> =
        stdout.lineSequence().mapNotNull { raw ->
            val tokens = raw.trim().split(WHITESPACE)
            if (tokens.size < 2) return@mapNotNull null
            val pid = tokens[0].toIntOrNull() ?: return@mapNotNull null
            val name = tokens[1]
            if (name.startsWith("[")) return@mapNotNull null
            ProcessEntry(pid, name)
        }.toList()

    /**
     * Maps a process name back to an installed package: strips a `:suffix`, then trims up to two
     * dot-separated segments until [isInstalled] matches (e.g. `com.google.android.gms.persistent`
     * resolves to `com.google.android.gms`).
     */
    fun resolvePackageName(processName: String, isInstalled: (String) -> Boolean): String? {
        var candidate = processName.substringBefore(':')
        var attempts = 0
        while (candidate.contains('.') && attempts <= 2) {
            if (isInstalled(candidate)) return candidate
            candidate = candidate.substringBeforeLast('.')
            attempts++
        }
        return null
    }
}
