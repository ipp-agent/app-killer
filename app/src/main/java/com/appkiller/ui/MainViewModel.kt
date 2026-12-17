package com.appkiller.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appkiller.alarm.TaskScheduler
import com.appkiller.data.AppMemory
import com.appkiller.data.AppRepository
import com.appkiller.data.BackgroundMode
import com.appkiller.data.BackgroundPolicyRepository
import com.appkiller.data.ManagedApp
import com.appkiller.data.MemoryRepository
import com.appkiller.data.MemorySample
import com.appkiller.data.PolicyDriftFix
import com.appkiller.data.PolicyIntentStore
import com.appkiller.data.PolicyLogEntry
import com.appkiller.data.PolicyLogStore
import com.appkiller.data.RunningApp
import com.appkiller.data.ScheduledTask
import com.appkiller.data.SystemMemory
import com.appkiller.data.TaskStore
import com.appkiller.data.TaskType
import com.appkiller.shizuku.ShizukuManager
import com.appkiller.shizuku.ShizukuShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val runningApps: List<RunningApp> = emptyList(),
    val tasks: List<ScheduledTask> = emptyList(),
    val loading: Boolean = false,
    val query: String = "",
    val showSystemApps: Boolean = true,
    val confirmBeforeKill: Boolean = false,
    val exactAlarmAllowed: Boolean = true,
    val hasLoaded: Boolean = false,
    val policyApps: List<ManagedApp> = emptyList(),
    val policyLoading: Boolean = false,
    val policyHasLoaded: Boolean = false,
    val policyQuery: String = "",
    val policyShowSystemApps: Boolean = false,
    val policyHideChecked: Boolean = false,
    val policyChecked: Set<String> = emptySet(),
    val policyLogs: List<PolicyLogEntry> = emptyList(),
    val policyUpdating: Set<String> = emptySet(),
    val policyIntentCount: Int = 0,
    val lockedPackages: Set<String> = emptySet(),
    val confirmBeforeClear: Boolean = true,
    val clearing: Boolean = false,
    val memoryInfo: SystemMemory? = null,
    val memoryHistory: List<MemorySample> = emptyList(),
    val memoryApps: List<AppMemory> = emptyList(),
    val memoryLoading: Boolean = false,
    val memoryHasLoaded: Boolean = false,
    val memoryAppsLoading: Boolean = false,
    val memoryAppsHasLoaded: Boolean = false,
    val message: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = AppRepository(appContext)
    private val memoryRepository = MemoryRepository(appContext)
    private val policyRepository = BackgroundPolicyRepository(appContext)
    private val store = TaskStore.get(appContext)
    private val policyLogStore = PolicyLogStore.get(appContext)
    private val policyIntentStore = PolicyIntentStore.get(appContext)
    private val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(
        UiState(
            showSystemApps = preferences.getBoolean(KEY_SHOW_SYSTEM_APPS, true),
            confirmBeforeKill = preferences.getBoolean(KEY_CONFIRM_BEFORE_KILL, false),
            lockedPackages = preferences.getStringSet(KEY_LOCKED_PACKAGES, emptySet()).orEmpty().toSet(),
            confirmBeforeClear = preferences.getBoolean(KEY_CONFIRM_BEFORE_CLEAR, true),
            policyShowSystemApps = preferences.getBoolean(KEY_POLICY_SHOW_SYSTEM_APPS, false),
            policyHideChecked = preferences.getBoolean(KEY_POLICY_HIDE_CHECKED, false),
            policyChecked = preferences.getStringSet(KEY_POLICY_CHECKED, emptySet()).orEmpty(),
            policyIntentCount = policyIntentStore.getAll().size
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var permissionGrantedBefore = false
    private var memorySampling = false
    private var lastMemoryAppsRefreshAt = 0L

    @Volatile
    private var foreground = true

    init {
        ShizukuManager.init(appContext)
        _ui.update {
            it.copy(
                tasks = store.getAll(),
                exactAlarmAllowed = TaskScheduler.canScheduleExactAlarms(appContext)
            )
        }
        viewModelScope.launch {
            ShizukuManager.state.collect { state ->
                val newlyGranted = state.permissionGranted && !permissionGrantedBefore
                permissionGrantedBefore = state.permissionGranted
                if (newlyGranted) {
                    refreshApps()
                    refreshPolicyApps()
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { TaskScheduler.rescheduleAll(appContext) }
        }
    }

    fun onResume() {
        foreground = true
        _ui.update {
            it.copy(
                tasks = store.getAll(),
                exactAlarmAllowed = TaskScheduler.canScheduleExactAlarms(appContext)
            )
        }
        if (ShizukuManager.state.value.permissionGranted &&
            _ui.value.policyHasLoaded &&
            !_ui.value.policyLoading
        ) {
            refreshPolicyApps()
        }
        if (_ui.value.memoryHasLoaded) {
            tickMemory()
        }
    }

    fun onPause() {
        foreground = false
    }

    fun requestShizukuPermission() {
        if (!ShizukuManager.requestPermission()) {
            _ui.update { it.copy(message = "Shizuku 服务未运行，请先启动 Shizuku") }
        }
    }

    fun refreshApps() {
        ShizukuManager.refresh()
        if (!ShizukuManager.state.value.permissionGranted) {
            _ui.update { it.copy(runningApps = emptyList(), loading = false, hasLoaded = false) }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.loadRunningApps() }
            }
            if (result.isSuccess) {
                _ui.update {
                    it.copy(
                        runningApps = result.getOrDefault(emptyList()),
                        loading = false,
                        hasLoaded = true
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        loading = false,
                        message = "读取运行应用失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun refreshAll() {
        refreshApps()
        refreshPolicyApps()
        sampleMemory()
        refreshMemoryApps()
    }

    fun refreshPolicyApps() {
        if (!ShizukuManager.state.value.permissionGranted) {
            _ui.update {
                it.copy(policyApps = emptyList(), policyLoading = false, policyHasLoaded = false)
            }
            return
        }
        if (_ui.value.policyLoading) return
        _ui.update { it.copy(policyLoading = true) }
        viewModelScope.launch {
            val restored = ArrayList<PolicyDriftFix>()
            var intentCount = _ui.value.policyIntentCount
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    val outcome = policyRepository.loadAndReconcile(policyIntentStore.getAll())
                    val installed = outcome.apps.mapTo(HashSet()) { it.packageName }
                    policyIntentStore.retainAll(installed)
                    restored += outcome.restored
                    intentCount = policyIntentStore.getAll().size
                    outcome.apps
                }
            }
            if (result.isSuccess) {
                val apps = result.getOrDefault(emptyList())
                val installed = apps.mapTo(HashSet()) { it.packageName }
                val checked = _ui.value.policyChecked intersect installed
                if (checked.size != _ui.value.policyChecked.size) persistChecked(checked)
                if (restored.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    restored.forEach { fix ->
                        policyLogStore.add(
                            PolicyLogEntry(
                                timestamp = now,
                                packageName = fix.packageName,
                                label = fix.label,
                                action = fix.action,
                                success = fix.success,
                                detail = fix.detail
                            )
                        )
                    }
                    refreshPolicyLogs()
                }
                val okCount = restored.count { it.success }
                val failCount = restored.size - okCount
                val restoredMessage = when {
                    restored.isEmpty() -> null
                    failCount == 0 -> "已自动恢复 $okCount 项被系统重置的后台策略"
                    okCount == 0 -> "$failCount 项被系统重置的后台策略恢复失败"
                    else -> "已自动恢复 $okCount 项后台策略，$failCount 项失败"
                }
                _ui.update {
                    it.copy(
                        policyApps = apps,
                        policyChecked = checked,
                        policyIntentCount = intentCount,
                        policyLoading = false,
                        policyHasLoaded = true,
                        message = restoredMessage ?: it.message
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        policyApps = emptyList(),
                        policyLoading = false,
                        policyHasLoaded = false,
                        message = "读取后台策略失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun setPolicyQuery(query: String) = _ui.update { it.copy(policyQuery = query) }

    fun setPolicyShowSystemApps(show: Boolean) {
        preferences.edit().putBoolean(KEY_POLICY_SHOW_SYSTEM_APPS, show).apply()
        _ui.update { it.copy(policyShowSystemApps = show) }
    }

    fun setPolicyHideChecked(hide: Boolean) {
        preferences.edit().putBoolean(KEY_POLICY_HIDE_CHECKED, hide).apply()
        _ui.update { it.copy(policyHideChecked = hide) }
    }

    fun setPolicyChecked(app: ManagedApp, checked: Boolean) {
        val updated = if (checked) {
            _ui.value.policyChecked + app.packageName
        } else {
            _ui.value.policyChecked - app.packageName
        }
        persistChecked(updated)
        _ui.update { it.copy(policyChecked = updated) }
    }

    fun setBackgroundMode(app: ManagedApp, mode: BackgroundMode) {
        if (app.packageName in _ui.value.policyUpdating) return
        val previous = app.backgroundMode
        if (previous == mode) return
        updatePolicyApp(app.packageName) { it.copy(backgroundMode = mode) }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            var intentCount = _ui.value.policyIntentCount
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    val opError = policyRepository.setBackgroundMode(app.packageName, mode)
                    if (opError == null) {
                        policyIntentStore.update(app.packageName) { it.copy(backgroundMode = mode) }
                        intentCount = policyIntentStore.getAll().size
                    }
                    opError
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            if (error == null) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        policyIntentCount = intentCount,
                        message = "${app.label}：后台活动${mode.label()}"
                    )
                }
                addLog(app, "后台活动：${mode.label()}", true, null)
            } else {
                updatePolicyApp(app.packageName) { it.copy(backgroundMode = previous) }
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "修改 ${app.label} 失败：$error"
                    )
                }
                addLog(app, "后台活动：${mode.label()}", false, error)
            }
        }
    }

    fun setBackgroundData(app: ManagedApp, restricted: Boolean) {
        if (app.packageName in _ui.value.policyUpdating) return
        updatePolicyApp(app.packageName) { it.copy(backgroundDataRestricted = restricted) }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            var intentCount = _ui.value.policyIntentCount
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    val opError = policyRepository.setBackgroundDataRestricted(app.uid, restricted)
                    if (opError == null) {
                        policyIntentStore.update(app.packageName) {
                            it.copy(restrictBackgroundData = restricted)
                        }
                        intentCount = policyIntentStore.getAll().size
                    }
                    opError
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            val action = if (restricted) "限制后台数据" else "允许后台数据"
            if (error == null) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        policyIntentCount = intentCount,
                        message = "${app.label}：已${if (restricted) "限制" else "允许"}后台移动数据"
                    )
                }
                addLog(app, action, true, null)
            } else {
                updatePolicyApp(app.packageName) { it.copy(backgroundDataRestricted = !restricted) }
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "修改 ${app.label} 失败：$error"
                    )
                }
                addLog(app, action, false, error)
            }
        }
    }

    /** Applies the two background switches from the detail dialog in one guarded operation. */
    fun applyPolicyEdits(app: ManagedApp, mode: BackgroundMode, dataRestricted: Boolean) {
        if (app.packageName in _ui.value.policyUpdating) return
        val previousMode = app.backgroundMode
        val previousData = app.backgroundDataRestricted
        val modeChanged = previousMode != mode
        val dataChanged = previousData != dataRestricted
        if (!modeChanged && !dataChanged) return

        updatePolicyApp(app.packageName) {
            it.copy(backgroundMode = mode, backgroundDataRestricted = dataRestricted)
        }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            var intentCount = _ui.value.policyIntentCount
            var modeOk = !modeChanged
            var dataOk = !dataChanged
            val errors = ArrayList<String>()
            withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    if (modeChanged) {
                        val opError = policyRepository.setBackgroundMode(app.packageName, mode)
                        if (opError == null) {
                            modeOk = true
                            policyIntentStore.update(app.packageName) {
                                it.copy(backgroundMode = mode)
                            }
                        } else {
                            errors += "后台活动：$opError"
                        }
                    }
                    if (dataChanged) {
                        val dataError =
                            policyRepository.setBackgroundDataRestricted(app.uid, dataRestricted)
                        if (dataError == null) {
                            dataOk = true
                            policyIntentStore.update(app.packageName) {
                                it.copy(restrictBackgroundData = dataRestricted)
                            }
                        } else {
                            errors += "后台数据：$dataError"
                        }
                    }
                    intentCount = policyIntentStore.getAll().size
                } catch (t: Throwable) {
                    errors += t.message ?: "未知错误"
                }
            }
            updatePolicyApp(app.packageName) {
                it.copy(
                    backgroundMode = if (modeOk) mode else previousMode,
                    backgroundDataRestricted = if (dataOk) dataRestricted else previousData
                )
            }
            val attempted = ArrayList<String>()
            if (modeChanged) attempted += "后台活动${mode.label()}"
            if (dataChanged) attempted += if (dataRestricted) "限制后台数据" else "允许后台数据"
            val action = attempted.joinToString("、")
            if (errors.isEmpty()) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        policyIntentCount = intentCount,
                        message = "${app.label}：$action"
                    )
                }
                addLog(app, action, true, null)
            } else {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        policyIntentCount = intentCount,
                        message = "修改 ${app.label} 失败：${errors.joinToString("；")}"
                    )
                }
                addLog(app, action.ifEmpty { "后台策略" }, false, errors.joinToString("；"))
            }
        }
    }

    fun setUnrestricted(app: ManagedApp) {
        if (app.packageName in _ui.value.policyUpdating) return
        val previousMode = app.backgroundMode
        val previousData = app.backgroundDataRestricted
        if (previousMode == BackgroundMode.UNRESTRICTED && !previousData) return
        updatePolicyApp(app.packageName) {
            it.copy(
                backgroundMode = BackgroundMode.UNRESTRICTED,
                backgroundDataRestricted = false
            )
        }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            var intentCount = _ui.value.policyIntentCount
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    val errors = ArrayList<String>()
                    if (previousMode != BackgroundMode.UNRESTRICTED) {
                        policyRepository.setBackgroundMode(
                            app.packageName,
                            BackgroundMode.UNRESTRICTED
                        )?.let { errors += it }
                    }
                    if (previousData) {
                        policyRepository.setBackgroundDataRestricted(app.uid, false)
                            ?.let { errors += it }
                    }
                    if (errors.isEmpty()) {
                        policyIntentStore.update(app.packageName) {
                            it.copy(
                                backgroundMode = BackgroundMode.UNRESTRICTED,
                                restrictBackgroundData = false
                            )
                        }
                        intentCount = policyIntentStore.getAll().size
                        null
                    } else {
                        errors.joinToString("；")
                    }
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            if (error == null) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        policyIntentCount = intentCount,
                        message = "${app.label}：不限制后台"
                    )
                }
                addLog(app, "不限制后台", true, null)
            } else {
                updatePolicyApp(app.packageName) {
                    it.copy(
                        backgroundMode = previousMode,
                        backgroundDataRestricted = previousData
                    )
                }
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "修改 ${app.label} 失败：$error"
                    )
                }
                addLog(app, "不限制后台", false, error)
            }
        }
    }

    fun stopPolicyApp(app: ManagedApp, force: Boolean) {
        if (app.packageName in _ui.value.policyUpdating) return
        val action = if (force) "强制停止" else "停止"
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    policyRepository.stopApp(app.packageName, force)
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            _ui.update {
                it.copy(
                    policyUpdating = it.policyUpdating - app.packageName,
                    message = if (error == null) {
                        "${app.label}：已$action"
                    } else {
                        "$action ${app.label} 失败：$error"
                    }
                )
            }
            addLog(app, action, error == null, error)
        }
    }

    fun refreshPolicyLogs() {
        _ui.update { it.copy(policyLogs = policyLogStore.getAll()) }
    }

    private fun persistChecked(checked: Set<String>) {
        preferences.edit().putStringSet(KEY_POLICY_CHECKED, checked).apply()
    }

    private fun addLog(app: ManagedApp, action: String, success: Boolean, detail: String?) {
        policyLogStore.add(
            PolicyLogEntry(
                timestamp = System.currentTimeMillis(),
                packageName = app.packageName,
                label = app.label,
                action = action,
                success = success,
                detail = detail
            )
        )
        refreshPolicyLogs()
    }

    private fun updatePolicyApp(packageName: String, transform: (ManagedApp) -> ManagedApp) {
        _ui.update { state ->
            state.copy(
                policyApps = state.policyApps.map {
                    if (it.packageName == packageName) transform(it) else it
                }
            )
        }
    }

    fun setLocked(packageName: String, locked: Boolean) {
        val current = _ui.value.lockedPackages
        val updated = if (locked) current + packageName else current - packageName
        if (updated == current) return
        preferences.edit().putStringSet(KEY_LOCKED_PACKAGES, HashSet(updated)).apply()
        _ui.update { it.copy(lockedPackages = updated) }
    }

    fun setConfirmBeforeClear(confirm: Boolean) {
        preferences.edit().putBoolean(KEY_CONFIRM_BEFORE_CLEAR, confirm).apply()
        _ui.update { it.copy(confirmBeforeClear = confirm) }
    }

    /** Force-stops every app in [apps] sequentially and reports how many succeeded. */
    fun clearBackground(apps: List<RunningApp>) {
        if (apps.isEmpty() || _ui.value.clearing) return
        _ui.update { it.copy(clearing = true) }
        viewModelScope.launch {
            var successCount = 0
            val failed = ArrayList<String>()
            var fatal: String? = null
            withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    for (app in apps) {
                        val result = runCatching {
                            ShizukuShell.exec("am force-stop ${app.packageName}")
                        }.getOrNull()
                        if (result != null && result.success) {
                            successCount++
                        } else {
                            failed.add(app.label)
                        }
                    }
                } catch (t: Throwable) {
                    fatal = t.message ?: "未知错误"
                }
            }
            _ui.update {
                it.copy(
                    clearing = false,
                    message = when {
                        fatal != null -> "清理后台失败：$fatal"
                        failed.isEmpty() -> "已清理 $successCount 个应用"
                        successCount == 0 -> "清理失败：${failed.joinToString("、")}"
                        else -> "已清理 $successCount 个，${failed.size} 个失败：${failed.joinToString("、")}"
                    }
                )
            }
            if (fatal == null && ShizukuShell.hasPermission()) {
                delay(700L)
                refreshApps()
            }
        }
    }

    /** Called periodically while the memory tab is visible. */
    fun tickMemory() {
        if (!foreground) return
        sampleMemory()
        val state = _ui.value
        if (ShizukuManager.state.value.permissionGranted &&
            !state.memoryAppsLoading &&
            (!state.memoryAppsHasLoaded ||
                System.currentTimeMillis() - lastMemoryAppsRefreshAt >= MEMORY_APPS_REFRESH_MS)
        ) {
            refreshMemoryApps()
        }
    }

    fun sampleMemory() {
        if (memorySampling) return
        memorySampling = true
        if (!_ui.value.memoryHasLoaded) {
            _ui.update { it.copy(memoryLoading = true) }
        }
        viewModelScope.launch {
            val info = runCatching {
                withContext(Dispatchers.IO) { memoryRepository.loadSystemMemory() }
            }.getOrNull()
            _ui.update { state ->
                if (info == null) {
                    state.copy(memoryLoading = false, memoryHasLoaded = true)
                } else {
                    val sample = MemorySample(
                        timestamp = System.currentTimeMillis(),
                        usedBytes = info.usedBytes,
                        availableBytes = info.availableBytes
                    )
                    state.copy(
                        memoryInfo = info,
                        memoryHistory = (state.memoryHistory + sample).takeLast(MAX_MEMORY_SAMPLES),
                        memoryLoading = false,
                        memoryHasLoaded = true
                    )
                }
            }
            memorySampling = false
        }
    }

    fun refreshMemoryApps() {
        if (!ShizukuManager.state.value.permissionGranted) {
            _ui.update {
                it.copy(memoryApps = emptyList(), memoryAppsLoading = false, memoryAppsHasLoaded = false)
            }
            return
        }
        if (_ui.value.memoryAppsLoading) return
        lastMemoryAppsRefreshAt = System.currentTimeMillis()
        _ui.update { it.copy(memoryAppsLoading = true) }
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { memoryRepository.loadAppMemory() }
            }
            if (result.isSuccess) {
                _ui.update {
                    it.copy(
                        memoryApps = result.getOrDefault(emptyList()),
                        memoryAppsLoading = false,
                        memoryAppsHasLoaded = true
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        memoryApps = emptyList(),
                        memoryAppsLoading = false,
                        memoryAppsHasLoaded = true,
                        message = "读取应用内存占用失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                    )
                }
            }
        }
    }

    fun killApp(app: RunningApp) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    val shellResult = ShizukuShell.exec("am force-stop ${app.packageName}")
                    if (!shellResult.success) {
                        throw IllegalStateException(
                            shellResult.combined.ifBlank { "退出码 ${shellResult.exitCode}" }
                        )
                    }
                }
            }
            if (result.isSuccess) {
                _ui.update { it.copy(message = "已关闭 ${app.label}") }
                delay(700L)
                refreshApps()
            } else {
                _ui.update {
                    it.copy(message = "关闭 ${app.label} 失败：${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    fun createTask(app: RunningApp, type: TaskType, minutes: Long, hour: Int, minute: Int) {
        val now = System.currentTimeMillis()
        val triggerAt = when (type) {
            TaskType.ONCE -> now + minutes * 60_000L
            TaskType.DAILY -> TaskScheduler.nextDailyTrigger(hour, minute, now)
        }
        val task = ScheduledTask(
            id = store.nextId(),
            packageName = app.packageName,
            label = app.label,
            type = type,
            triggerAt = triggerAt,
            hour = hour,
            minute = minute,
            createdAt = now
        )
        store.upsert(task)
        val exactScheduled = TaskScheduler.schedule(appContext, task)
        _ui.update {
            it.copy(
                tasks = store.getAll(),
                exactAlarmAllowed = TaskScheduler.canScheduleExactAlarms(appContext),
                message = if (exactScheduled) {
                    "已添加定时任务"
                } else {
                    "已添加任务；系统未授予精确闹钟权限，触发时间可能延迟"
                }
            )
        }
    }

    fun cancelTask(task: ScheduledTask) {
        TaskScheduler.cancel(appContext, task.id)
        store.remove(task.id)
        _ui.update {
            it.copy(tasks = store.getAll(), message = "已取消 ${task.label} 的定时任务")
        }
    }

    fun setQuery(query: String) = _ui.update { it.copy(query = query) }

    fun setShowSystemApps(show: Boolean) {
        preferences.edit().putBoolean(KEY_SHOW_SYSTEM_APPS, show).apply()
        _ui.update { it.copy(showSystemApps = show) }
    }

    fun setConfirmBeforeKill(confirm: Boolean) {
        preferences.edit().putBoolean(KEY_CONFIRM_BEFORE_KILL, confirm).apply()
        _ui.update { it.copy(confirmBeforeKill = confirm) }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    fun openExactAlarmSettings() = TaskScheduler.openExactAlarmSettings(appContext)

    companion object {
        private const val PREFS_NAME = "app_settings"
        private const val KEY_SHOW_SYSTEM_APPS = "show_system_apps"
        private const val KEY_CONFIRM_BEFORE_KILL = "confirm_before_kill"
        private const val KEY_LOCKED_PACKAGES = "locked_packages"
        private const val KEY_CONFIRM_BEFORE_CLEAR = "confirm_before_clear"
        private const val KEY_POLICY_SHOW_SYSTEM_APPS = "policy_show_system_apps"
        private const val KEY_POLICY_HIDE_CHECKED = "policy_hide_checked"
        private const val KEY_POLICY_CHECKED = "policy_checked"
        private const val MEMORY_APPS_REFRESH_MS = 15_000L
        private const val MAX_MEMORY_SAMPLES = 150
    }
}

private fun BackgroundMode.label(): String = when (this) {
    BackgroundMode.DEFAULT -> "已恢复默认"
    BackgroundMode.RESTRICTED -> "已限制"
    BackgroundMode.UNRESTRICTED -> "已设为无限制"
}
