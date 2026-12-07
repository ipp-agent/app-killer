package com.appkiller.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appkiller.alarm.TaskScheduler
import com.appkiller.data.AppRepository
import com.appkiller.data.BackgroundPolicyRepository
import com.appkiller.data.ManagedApp
import com.appkiller.data.RunningApp
import com.appkiller.data.ScheduledTask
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
    val exactAlarmAllowed: Boolean = true,
    val hasLoaded: Boolean = false,
    val policyApps: List<ManagedApp> = emptyList(),
    val policyLoading: Boolean = false,
    val policyHasLoaded: Boolean = false,
    val policyQuery: String = "",
    val policyShowSystemApps: Boolean = false,
    val policyUpdating: Set<String> = emptySet(),
    val message: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = AppRepository(appContext)
    private val policyRepository = BackgroundPolicyRepository(appContext)
    private val store = TaskStore.get(appContext)
    private val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(
        UiState(
            showSystemApps = preferences.getBoolean(KEY_SHOW_SYSTEM_APPS, true),
            policyShowSystemApps = preferences.getBoolean(KEY_POLICY_SHOW_SYSTEM_APPS, false)
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var permissionGrantedBefore = false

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
        _ui.update {
            it.copy(
                tasks = store.getAll(),
                exactAlarmAllowed = TaskScheduler.canScheduleExactAlarms(appContext)
            )
        }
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
    }

    fun refreshPolicyApps() {
        if (!ShizukuManager.state.value.permissionGranted) {
            _ui.update {
                it.copy(policyApps = emptyList(), policyLoading = false, policyHasLoaded = false)
            }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(policyLoading = true) }
            val result = runCatching {
                withContext(Dispatchers.IO) { policyRepository.loadApps() }
            }
            if (result.isSuccess) {
                _ui.update {
                    it.copy(
                        policyApps = result.getOrDefault(emptyList()),
                        policyLoading = false,
                        policyHasLoaded = true
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        policyLoading = false,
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

    fun setBackgroundActivity(app: ManagedApp, restricted: Boolean) {
        if (app.packageName in _ui.value.policyUpdating) return
        updatePolicyApp(app.packageName) { it.copy(backgroundRestricted = restricted) }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    policyRepository.setBackgroundRestricted(app.packageName, restricted)
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            if (error == null) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "${app.label}：已${if (restricted) "限制" else "恢复"}后台活动"
                    )
                }
            } else {
                updatePolicyApp(app.packageName) { it.copy(backgroundRestricted = !restricted) }
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "修改 ${app.label} 失败：$error"
                    )
                }
            }
        }
    }

    fun setBackgroundData(app: ManagedApp, restricted: Boolean) {
        if (app.packageName in _ui.value.policyUpdating) return
        updatePolicyApp(app.packageName) { it.copy(backgroundDataRestricted = restricted) }
        _ui.update { it.copy(policyUpdating = it.policyUpdating + app.packageName) }
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    if (!ShizukuShell.hasPermission()) {
                        throw IllegalStateException("未获得 Shizuku 授权")
                    }
                    policyRepository.setBackgroundDataRestricted(app.uid, restricted)
                } catch (t: Throwable) {
                    t.message ?: "未知错误"
                }
            }
            if (error == null) {
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "${app.label}：已${if (restricted) "限制" else "允许"}后台移动数据"
                    )
                }
            } else {
                updatePolicyApp(app.packageName) { it.copy(backgroundDataRestricted = !restricted) }
                _ui.update {
                    it.copy(
                        policyUpdating = it.policyUpdating - app.packageName,
                        message = "修改 ${app.label} 失败：$error"
                    )
                }
            }
        }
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

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    fun openExactAlarmSettings() = TaskScheduler.openExactAlarmSettings(appContext)

    companion object {
        private const val PREFS_NAME = "app_settings"
        private const val KEY_SHOW_SYSTEM_APPS = "show_system_apps"
        private const val KEY_POLICY_SHOW_SYSTEM_APPS = "policy_show_system_apps"
    }
}
