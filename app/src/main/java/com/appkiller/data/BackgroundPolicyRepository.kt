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
 * Background activity has three levels:
 *  - [BackgroundMode.DEFAULT]: `RUN_ANY_IN_BACKGROUND` = allow, not Doze whitelisted.
 *  - [BackgroundMode.RESTRICTED]: `RUN_ANY_IN_BACKGROUND` = ignore + `restricted` standby bucket.
 *  - [BackgroundMode.UNRESTRICTED]: allow + membership in the Doze (deviceidle) whitelist.
 *
 * Both the current `RUN_ANY_IN_BACKGROUND` op and the legacy `RUN_IN_BACKGROUND` op are written
 * best-effort: Settings' own BatteryUtils writes both, and ROMs differ in which one they read.
 *
 * Background data is the `restrict-background-blacklist` UID list, which only blocks background
 * mobile data; Wi-Fi and foreground traffic are unaffected.
 *
 * All methods are blocking and must be called from a background thread.
 */
class BackgroundPolicyRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    /** Lists every installed app (except this one) with its current policy state. */
    fun loadApps(): List<ManagedApp> {
        val installed = packageManager.getInstalledApplications(0)
        val packagesByUid = installed
            .groupBy { it.uid }
            .mapValues { entry -> entry.value.map { it.packageName } }
        val restrictedPackages = queryRestrictedPackages(packagesByUid)
        val unrestrictedPackages = queryUnrestrictedPackages()
        val restrictedDataUids = queryBackgroundDataRestrictedUids()

        val apps = ArrayList<ManagedApp>()
        for (info in installed) {
            if (info.packageName == context.packageName) continue
            val isSystem = (info.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val label = runCatching {
                packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(info.packageName)
            val mode = when {
                info.packageName in restrictedPackages -> BackgroundMode.RESTRICTED
                info.packageName in unrestrictedPackages -> BackgroundMode.UNRESTRICTED
                else -> BackgroundMode.DEFAULT
            }
            apps.add(
                ManagedApp(
                    packageName = info.packageName,
                    label = label,
                    uid = info.uid,
                    isSystem = isSystem,
                    icon = loadIcon(info),
                    backgroundMode = mode,
                    backgroundDataRestricted = info.uid in restrictedDataUids
                )
            )
        }
        return apps.sortedWith(
            compareBy<ManagedApp> { it.isSystem }.thenBy { it.label.lowercase() }
        )
    }

    /**
     * Loads every installed app and re-applies any persisted [desired] policy that no longer
     * matches the live system state.
     *
     * Android moves an app out of the `restricted` standby bucket as soon as the user opens it,
     * and some ROMs recompute background app-ops during their own cleanup. Without this pass a
     * restriction set days ago silently stops working. Failures are reported in
     * [PolicyLoadResult.restored] so the caller can log them without reverting the intent.
     */
    fun loadAndReconcile(desired: Map<String, DesiredPolicy>): PolicyLoadResult {
        val apps = loadApps()
        if (desired.isEmpty()) return PolicyLoadResult(apps, emptyList())
        val byPackage = apps.associateBy { it.packageName }
        val restored = ArrayList<PolicyDriftFix>()
        val patched = HashMap<String, ManagedApp>()

        for ((packageName, want) in desired) {
            val app = byPackage[packageName] ?: continue
            var mode = app.backgroundMode
            var dataRestricted = app.backgroundDataRestricted

            if (want.modeDrifted(mode)) {
                val action = "自动恢复：" + when (want.backgroundMode) {
                    BackgroundMode.RESTRICTED -> "限制后台活动"
                    else -> "不限制后台"
                }
                val error = setBackgroundMode(packageName, want.backgroundMode)
                if (error == null) {
                    mode = want.backgroundMode
                    restored += PolicyDriftFix(packageName, app.label, action, true, null)
                } else {
                    restored += PolicyDriftFix(packageName, app.label, action, false, error)
                }
            }

            if (want.dataDrifted(dataRestricted)) {
                val error = setBackgroundDataRestricted(app.uid, true)
                if (error == null) {
                    dataRestricted = true
                    restored += PolicyDriftFix(
                        packageName, app.label, "自动恢复：限制后台数据", true, null
                    )
                } else {
                    restored += PolicyDriftFix(
                        packageName, app.label, "自动恢复：限制后台数据", false, error
                    )
                }
            }

            if (mode != app.backgroundMode || dataRestricted != app.backgroundDataRestricted) {
                patched[packageName] = app.copy(
                    backgroundMode = mode,
                    backgroundDataRestricted = dataRestricted
                )
            }
        }

        if (patched.isEmpty()) return PolicyLoadResult(apps, restored)
        return PolicyLoadResult(
            apps = apps.map { patched[it.packageName] ?: it },
            restored = restored
        )
    }

    /** Returns null on success, or a human-readable error. */
    fun setBackgroundMode(packageName: String, mode: BackgroundMode): String? = when (mode) {
        BackgroundMode.RESTRICTED -> restrictBackground(packageName)
        BackgroundMode.DEFAULT -> allowBackground(packageName, whitelist = false)
        BackgroundMode.UNRESTRICTED -> allowBackground(packageName, whitelist = true)
    }

    /**
     * Applies a background restriction through both channels the platform understands: the
     * `RUN_ANY_IN_BACKGROUND` app-op (what older Settings versions write) and the `restricted`
     * standby bucket (what current Settings versions use). The Doze whitelist is cleared first:
     * an allowlisted (EXEMPTED) app silently refuses the bucket write. Both channels can later be
     * reset by the system, so [loadAndReconcile] re-applies them from the persisted intent.
     */
    private fun restrictBackground(packageName: String): String? {
        // Leaving the Doze whitelist is best effort: it must happen before the restricted bucket
        // can take effect, but a non-whitelisted package may answer with a non-zero exit code.
        setUnrestricted(packageName, false)

        val opError = setBackgroundOp(packageName, "ignore")
        val opApplied = opError == null && isBackgroundOpRestricted(packageName)

        val bucket = ShizukuShell.exec(
            "am set-standby-bucket $packageName restricted",
            COMMAND_TIMEOUT_MS
        )
        val bucketApplied = bucket.success && isRestrictedBucket(packageName)

        return if (opApplied || bucketApplied) {
            null
        } else {
            opError ?: "系统未接受后台限制：${describe(bucket)}"
        }
    }

    private fun allowBackground(packageName: String, whitelist: Boolean): String? {
        val opError = setBackgroundOp(packageName, "allow")
        if (isRestrictedBucket(packageName)) {
            ShizukuShell.exec("am set-standby-bucket $packageName active", COMMAND_TIMEOUT_MS)
        }
        if (opError != null) return opError
        setUnrestricted(packageName, whitelist)?.let { error ->
            if (whitelist) return "Doze 白名单设置失败：$error"
        }
        return null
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

    /**
     * Stops an app process. [force] uses `am force-stop` (also cancels alarms/jobs);
     * otherwise `am stop-app` is used, which keeps scheduled alarms and jobs alive.
     */
    fun stopApp(packageName: String, force: Boolean): String? {
        val command = if (force) "am force-stop $packageName" else "am stop-app $packageName"
        val result = ShizukuShell.exec(command, COMMAND_TIMEOUT_MS)
        return if (result.success) null else describe(result)
    }

    /**
     * Writes both the current and the legacy background op. The current op is what modern
     * Settings reads; a few ROMs only honour the legacy name, and some tools (including older
     * Settings versions) only write one of them. A missing op simply answers with an error.
     */
    private fun setBackgroundOp(packageName: String, mode: String): String? {
        val primary = ShizukuShell.exec(
            "cmd appops set $packageName $BACKGROUND_OP $mode",
            COMMAND_TIMEOUT_MS
        )
        val legacy = ShizukuShell.exec(
            "cmd appops set $packageName $LEGACY_BACKGROUND_OP $mode",
            COMMAND_TIMEOUT_MS
        )
        return if (primary.success || legacy.success) null else describe(primary)
    }

    private fun setUnrestricted(packageName: String, unrestricted: Boolean): String? {
        val action = if (unrestricted) "+" else "-"
        val result = ShizukuShell.exec(
            "cmd deviceidle whitelist $action$packageName",
            COMMAND_TIMEOUT_MS
        )
        return if (result.success) null else describe(result)
    }

    private fun queryRestrictedPackages(packagesByUid: Map<Int, List<String>>): Set<String> {
        val errors = mutableListOf<String>()
        var appOpsRead = false
        val restricted = mutableSetOf<String>()
        // Query both op names: a restriction written by an older tool or a ROM's Settings may
        // live on either one, so a successful read on the first op must not skip the second.
        for (op in listOf(BACKGROUND_OP, LEGACY_BACKGROUND_OP)) {
            var opRead = false
            // Some builds normalise `ignore` to `deny`, so both modes are queried.
            for (mode in listOf("ignore", "deny")) {
                val result = ShizukuShell.exec("cmd appops query-op $op $mode", QUERY_TIMEOUT_MS)
                if (result.success) {
                    opRead = true
                    restricted += parsePackageLines(result.stdout, packagesByUid)
                } else {
                    errors += describe(result)
                }
            }
            if (opRead) appOpsRead = true
        }
        restricted += queryRestrictedBucketPackages()

        if (!appOpsRead && restricted.isEmpty()) {
            throw IllegalStateException("无法读取后台活动状态：${errors.joinToString("；")}")
        }
        return restricted
    }

    /**
     * Accepts every shape `cmd appops query-op` has been seen to produce: plain package names,
     * `package: mode`, `package/uid`, and bare numeric uids.
     */
    private fun parsePackageLines(
        stdout: String,
        packagesByUid: Map<Int, List<String>>
    ): Set<String> {
        val packages = mutableSetOf<String>()
        stdout.lineSequence().forEach { raw ->
            val line = raw.trim().substringBefore(':').trim()
            if (line.isEmpty()) return@forEach
            when {
                '/' in line -> {
                    val name = line.substringBefore('/').trim()
                    if (PACKAGE_NAME.matches(name)) packages += name
                }
                '.' in line && PACKAGE_NAME.matches(line) -> packages += line
                else -> {
                    val uid = line
                        .removePrefix("uid=")
                        .removePrefix("Uid ")
                        .removePrefix("uid ")
                        .trim()
                        .toIntOrNull()
                    if (uid != null) packages += packagesByUid[uid].orEmpty()
                }
            }
        }
        return packages
    }

    /**
     * Reads the `restricted` standby bucket. `am get-standby-bucket` without a package lists every
     * app, so this stays a single command. Unknown output shapes simply yield no matches.
     */
    private fun queryRestrictedBucketPackages(): Set<String> {
        val result = ShizukuShell.exec("am get-standby-bucket", QUERY_TIMEOUT_MS)
        if (!result.success) return emptySet()
        return result.stdout.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (!line.contains("restricted", ignoreCase = true) &&
                !RESTRICTED_BUCKET_VALUE.containsMatchIn(line)
            ) {
                return@mapNotNull null
            }
            PACKAGE_LOOKUP.find(line)?.value
        }.toSet()
    }

    /** Checks the app-op mode back through `appops get` to catch silently rejected writes. */
    private fun isBackgroundOpRestricted(packageName: String): Boolean {
        var restricted = false
        for (op in listOf(BACKGROUND_OP, LEGACY_BACKGROUND_OP)) {
            val result = ShizukuShell.exec("cmd appops get $packageName $op", QUERY_TIMEOUT_MS)
            if (!result.success) continue
            val line = result.stdout.lineSequence().firstOrNull { it.contains(op) } ?: continue
            if (line.contains("ignore") || line.contains("deny")) restricted = true
        }
        return restricted
    }

    private fun isRestrictedBucket(packageName: String): Boolean {
        val result = ShizukuShell.exec("am get-standby-bucket $packageName", QUERY_TIMEOUT_MS)
        if (!result.success) return false
        val text = result.stdout.trim()
        return text.contains("restricted", ignoreCase = true) ||
            RESTRICTED_BUCKET_VALUE.containsMatchIn(text)
    }

    /** Missing deviceidle support is treated as "nothing whitelisted". */
    private fun queryUnrestrictedPackages(): Set<String> {
        val result = ShizukuShell.exec("cmd deviceidle whitelist", QUERY_TIMEOUT_MS)
        if (!result.success) return emptySet()
        return result.stdout.lineSequence().mapNotNull { line ->
            val parts = line.trim().split(',')
            when {
                parts.size >= 2 && PACKAGE_NAME.matches(parts[1]) -> parts[1]
                parts.size == 1 && PACKAGE_NAME.matches(parts[0]) -> parts[0]
                else -> null
            }
        }.toSet()
    }

    /** Reads the UID blacklist used to determine each app's background-data policy. */
    private fun queryBackgroundDataRestrictedUids(): Set<Int> {
        val result = ShizukuShell.exec(
            "cmd netpolicy list restrict-background-blacklist",
            QUERY_TIMEOUT_MS
        )
        if (!result.success) {
            throw IllegalStateException("无法读取后台数据状态：${describe(result)}")
        }
        return result.stdout.lineSequence()
            .flatMap { line -> UID_LINE.findAll(line).map { it.groupValues[1] } }
            .mapNotNull { it.toIntOrNull() }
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
        val PACKAGE_LOOKUP = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+""")
        /** `STANDBY_BUCKET_RESTRICTED` as printed by `am get-standby-bucket`. */
        val RESTRICTED_BUCKET_VALUE = Regex("""\b45\b""")
        val UID_LINE = Regex("""(?:uid\s*=\s*)?(\d+)""")
    }
}
