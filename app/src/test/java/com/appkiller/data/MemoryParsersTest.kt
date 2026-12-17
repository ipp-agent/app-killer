package com.appkiller.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryParsersTest {

    @Test
    fun parseMeminfo_readsStandardProcOutput() {
        val text = """
            MemTotal:        7654321 kB
            MemFree:          123456 kB
            MemAvailable:    3456789 kB
            Buffers:           12345 kB
            Cached:          1234567 kB
            SwapCached:            0 kB
            Active:          2345678 kB
            SReclaimable:      98765 kB
            SwapTotal:       2097152 kB
            SwapFree:        1048576 kB
        """.trimIndent()
        val values = MemoryParsers.parseMeminfo(text)
        assertNotNull(values)
        values!!
        assertEquals(7654321L, values.totalKb)
        assertEquals(3456789L, values.availableKb)
        assertEquals(123456L, values.freeKb)
        assertEquals(1234567L, values.cachedKb)
        assertEquals(2097152L, values.swapTotalKb)
        assertEquals(1048576L, values.swapFreeKb)
    }

    @Test
    fun parseMeminfo_fallsBackToFreePlusCacheWhenMemAvailableMissing() {
        val text = "MemTotal: 1000 kB\nMemFree: 200 kB\nBuffers: 50 kB\nCached: 300 kB\nSReclaimable: 50 kB\n"
        val values = MemoryParsers.parseMeminfo(text)!!
        assertEquals(600L, values.availableKb)
    }

    @Test
    fun parseMeminfo_returnsNullWithoutMemTotal() {
        assertNull(MemoryParsers.parseMeminfo("MemFree: 100 kB\n"))
        assertNull(MemoryParsers.parseMeminfo(""))
    }

    @Test
    fun parseSmapsPss_readsGrepDashHOutput() {
        val stdout = "/proc/1234/smaps_rollup:Pss:               4567 kB\n" +
            "/proc/5678/smaps_rollup:Pss:  12345 kB\n" +
            "grep: /proc/999/smaps_rollup: Permission denied\n"
        val pss = MemoryParsers.parseSmapsPss(stdout)
        assertEquals(mapOf(1234 to 4567L, 5678 to 12345L), pss)
    }

    @Test
    fun parseSmapsPss_readsPipeFormat() {
        val pss = MemoryParsers.parseSmapsPss("42|Pss: 777 kB\n43|grep: no such file\n")
        assertEquals(mapOf(42 to 777L), pss)
    }

    @Test
    fun parseDumpsysPss_readsTotalPssByProcessSection() {
        val stdout = """
            Applications Memory Usage (in Kilobytes):
            Uptime: 1000 Realtime: 1000

            Total PSS by process:
                470,360K: com.android.systemui (pid 1234)
                359,702K: com.example.app (pid 5678 / activities)
                 12,345K: com.example.app:remote (pid 5679)
                  1,000K: com.android.systemui:screenshot (pid 1235)

            Total PSS by OOM adjustment:
                830,062K: Native
                    470,360K: com.android.systemui (pid 1234)
        """.trimIndent()
        val pss = MemoryParsers.parseDumpsysPss(stdout)
        assertEquals(4, pss.size)
        assertEquals(470360L, pss["com.android.systemui"])
        assertEquals(359702L, pss["com.example.app"])
        assertEquals(12345L, pss["com.example.app:remote"])
        assertEquals(1000L, pss["com.android.systemui:screenshot"])
    }

    @Test
    fun parsePsTable_readsClassicTableWithHeader() {
        val stdout = """
            USER      PID   PPID     VSZ    RSS WCHAN            ADDR S NAME
            root        1     0   12345   2345 0                   0 S init
            u0_a123  4567  1234 1234567 123456 0                   0 S com.example.app
            u0_a123  4568  1234 1234567 123456 0                   0 S com.example.app:remote
        """.trimIndent()
        val entries = MemoryParsers.parsePsTable(stdout)
        assertEquals(
            listOf(
                ProcessEntry(1, "init"),
                ProcessEntry(4567, "com.example.app"),
                ProcessEntry(4568, "com.example.app:remote")
            ),
            entries
        )
    }

    @Test
    fun parsePsTable_readsPidNameOutput() {
        val stdout = "PID NAME\n1 init\n4321 com.example.app\n"
        assertEquals(
            listOf(ProcessEntry(1, "init"), ProcessEntry(4321, "com.example.app")),
            MemoryParsers.parsePsTable(stdout)
        )
    }

    @Test
    fun parsePsTable_returnsEmptyForUnrecognizedOutput() {
        assertEquals(emptyList<ProcessEntry>(), MemoryParsers.parsePsTable("random text"))
    }

    @Test
    fun parsePidNameLines_readsHeaderlessOutput() {
        val stdout = "1 init\n4567 com.example.app\nnot a pid\n"
        assertEquals(
            listOf(ProcessEntry(1, "init"), ProcessEntry(4567, "com.example.app")),
            MemoryParsers.parsePidNameLines(stdout)
        )
    }

    @Test
    fun resolvePackageName_stripsSuffixAndTrimsSegments() {
        val installed = setOf("com.example.app", "com.google.android.gms")
        val check: (String) -> Boolean = { it in installed }
        assertEquals(
            "com.example.app",
            MemoryParsers.resolvePackageName("com.example.app:remote", check)
        )
        assertEquals(
            "com.google.android.gms",
            MemoryParsers.resolvePackageName("com.google.android.gms.persistent", check)
        )
        assertNull(MemoryParsers.resolvePackageName("com.unknown.process", check))
        assertNull(MemoryParsers.resolvePackageName("init", check))
    }

    @Test
    fun formatBytes_formatsCommonSizes() {
        assertEquals("0 MB", formatBytes(0L))
        assertEquals("0.50 MB", formatBytes(512L * 1024L))
        assertEquals("3.45 MB", formatBytes((3.45 * 1024 * 1024).toLong()))
        assertEquals("12.3 MB", formatBytes(12L * 1024L * 1024L + 300L * 1024L))
        assertEquals("150 MB", formatBytes(150L * 1024L * 1024L))
        assertEquals("2.00 GB", formatBytes(2L * 1024L * 1024L * 1024L))
    }
}
