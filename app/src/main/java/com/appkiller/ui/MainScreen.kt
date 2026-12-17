package com.appkiller.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

import com.appkiller.data.AppMemory
import com.appkiller.data.BackgroundMode
import com.appkiller.data.ManagedApp
import com.appkiller.data.MemorySample
import com.appkiller.data.PolicyLogEntry
import com.appkiller.data.RunningApp
import com.appkiller.data.ScheduledTask
import com.appkiller.data.SystemMemory
import com.appkiller.data.TaskType
import com.appkiller.data.formatBytes
import com.appkiller.shizuku.ShizukuManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
private const val MEMORY_SAMPLE_INTERVAL_MS = 2_000L
private const val TAB_COUNT = 4
private const val TAB_RUNNING = 0
private const val TAB_MEMORY = 1
private const val TAB_POLICY = 2
private const val TAB_TASKS = 3

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen(viewModel: MainViewModel) {
    val ui by viewModel.ui.collectAsState()
    val shizuku by ShizukuManager.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val pagerState = rememberPagerState(pageCount = { TAB_COUNT })
    val scope = rememberCoroutineScope()
    var scheduleTarget by remember { mutableStateOf<RunningApp?>(null) }
    var policyQuickTarget by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(ui.message) {
        val message = ui.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == TAB_POLICY &&
            shizuku.permissionGranted &&
            !ui.policyLoading
        ) {
            viewModel.refreshPolicyApps()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("进程猎手", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = {
                        ShizukuManager.refresh()
                        viewModel.refreshAll()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = pagerState.currentPage == TAB_RUNNING,
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(TAB_RUNNING) }
                    },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    label = { Text("运行中") }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == TAB_MEMORY,
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(TAB_MEMORY) }
                    },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text("内存") }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == TAB_POLICY,
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(TAB_POLICY) }
                    },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("策略") }
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == TAB_TASKS,
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage(TAB_TASKS) }
                    },
                    icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    label = { Text("定时任务") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) { page ->
            when (page) {
                TAB_RUNNING -> AppListTab(
                    ui = ui,
                    shizuku = shizuku,
                    viewModel = viewModel,
                    onSchedule = { scheduleTarget = it },
                    onManagePolicy = { running ->
                        policyQuickTarget = running.packageName
                        if (shizuku.permissionGranted && !ui.policyLoading) {
                            viewModel.refreshPolicyApps()
                        }
                    }
                )

                TAB_MEMORY -> MemoryTab(ui = ui, shizuku = shizuku, viewModel = viewModel)
                TAB_POLICY -> PolicyTab(ui = ui, shizuku = shizuku, viewModel = viewModel)
                else -> TaskListTab(ui = ui, viewModel = viewModel)
            }
        }
    }

    val target = scheduleTarget
    if (target != null) {
        ScheduleDialog(
            app = target,
            exactAlarmAllowed = ui.exactAlarmAllowed,
            onRequestExactAlarm = { viewModel.openExactAlarmSettings() },
            onDismiss = { scheduleTarget = null },
            onConfirm = { type, minutes, hour, minute ->
                viewModel.createTask(target, type, minutes, hour, minute)
                scheduleTarget = null
            }
        )
    }

    val quickTarget = policyQuickTarget?.takeIf { shizuku.permissionGranted }?.let { packageName ->
        ui.policyApps.firstOrNull { it.packageName == packageName }
    }?.takeUnless { ui.policyLoading }
    if (quickTarget != null) {
        PolicyDetailHost(
            app = quickTarget,
            ui = ui,
            viewModel = viewModel,
            onDismiss = { policyQuickTarget = null }
        )
    }
}

@Composable
private fun AppListTab(
    ui: UiState,
    shizuku: ShizukuManager.State,
    viewModel: MainViewModel,
    onSchedule: (RunningApp) -> Unit,
    onManagePolicy: (RunningApp) -> Unit
) {
    var killTarget by remember { mutableStateOf<RunningApp?>(null) }
    var clearDialogVisible by remember { mutableStateOf(false) }
    val filteredApps = remember(ui.runningApps, ui.query, ui.showSystemApps) {
        val query = ui.query.trim().lowercase()
        ui.runningApps.filter { app ->
            (ui.showSystemApps || !app.isSystem) &&
                (
                    query.isEmpty() ||
                        app.label.lowercase().contains(query) ||
                        app.packageName.lowercase().contains(query)
                    )
        }
    }
    // One-click clear only targets third-party apps that are not locked.
    val clearTargets = remember(ui.runningApps, ui.lockedPackages) {
        ui.runningApps.filter { !it.isSystem && it.packageName !in ui.lockedPackages }
    }
    val lockedRunningCount = remember(ui.runningApps, ui.lockedPackages) {
        ui.runningApps.count { it.packageName in ui.lockedPackages }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ShizukuStatusCard(shizuku = shizuku, viewModel = viewModel)
        if (shizuku.permissionGranted) {
            OutlinedTextField(
                value = ui.query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                placeholder = { Text("搜索应用名或包名") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = ui.showSystemApps,
                    onClick = { viewModel.setShowSystemApps(!ui.showSystemApps) },
                    label = { Text("系统应用") }
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = ui.confirmBeforeKill,
                    onClick = { viewModel.setConfirmBeforeKill(!ui.confirmBeforeKill) },
                    label = { Text("强杀前确认") }
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = ui.confirmBeforeClear,
                    onClick = { viewModel.setConfirmBeforeClear(!ui.confirmBeforeClear) },
                    label = { Text("清后台前确认") }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (ui.confirmBeforeClear) {
                            clearDialogVisible = true
                        } else {
                            viewModel.clearBackground(clearTargets)
                        }
                    },
                    enabled = !ui.clearing && clearTargets.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    if (ui.clearing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("清理中…")
                    } else {
                        Text("一键清后台 (${clearTargets.size})")
                    }
                }
                Text(
                    "显示 ${filteredApps.size}/${ui.runningApps.size}" +
                        (if (lockedRunningCount > 0) " · 已锁定 $lockedRunningCount" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
            }
            HorizontalDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    ui.loading -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }

                    ui.runningApps.isEmpty() -> EmptyHint(
                        if (ui.hasLoaded) {
                            "当前没有检测到运行中的应用，试试刷新"
                        } else {
                            "点击右上角刷新获取运行中的应用"
                        }
                    )

                    filteredApps.isEmpty() -> EmptyHint("没有匹配的应用")

                    else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            AppRow(
                                app = app,
                                locked = app.packageName in ui.lockedPackages,
                                onToggleLock = {
                                    viewModel.setLocked(
                                        app.packageName,
                                        app.packageName !in ui.lockedPackages
                                    )
                                },
                                onKill = {
                                    if (ui.confirmBeforeKill) {
                                        killTarget = app
                                    } else {
                                        viewModel.killApp(app)
                                    }
                                },
                                onSchedule = { onSchedule(app) },
                                onPolicy = { onManagePolicy(app) }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        } else {
            EmptyHint("获得 Shizuku 权限后，这里会显示正在运行的第三方应用")
        }
    }

    val target = killTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { killTarget = null },
            title = { Text("强制停止") },
            text = {
                Text(
                    if (target.packageName in ui.lockedPackages) {
                        "「${target.label}」已锁定（一键清后台会跳过它）。确定仍要单独结束它的所有进程吗？"
                    } else {
                        "确定要结束「${target.label}」的所有进程吗？"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    killTarget = null
                    viewModel.killApp(target)
                }) {
                    Text("强制停止", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { killTarget = null }) {
                    Text("取消")
                }
            }
        )
    }

    if (clearDialogVisible) {
        ClearBackgroundDialog(
            runningApps = ui.runningApps,
            lockedPackages = ui.lockedPackages,
            onDismiss = { clearDialogVisible = false },
            onConfirm = { targets ->
                clearDialogVisible = false
                viewModel.clearBackground(targets)
            }
        )
    }
}

@Composable
private fun ClearBackgroundDialog(
    runningApps: List<RunningApp>,
    lockedPackages: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<RunningApp>) -> Unit
) {
    var includeSystem by rememberSaveable { mutableStateOf(false) }
    val lockedApps = remember(runningApps, lockedPackages) {
        runningApps.filter { it.packageName in lockedPackages }
    }
    val thirdPartyTargets = remember(runningApps, lockedPackages) {
        runningApps.filter { !it.isSystem && it.packageName !in lockedPackages }
    }
    val systemTargets = remember(runningApps, lockedPackages) {
        runningApps.filter { it.isSystem && it.packageName !in lockedPackages }
    }
    val targets = if (includeSystem) thirdPartyTargets + systemTargets else thirdPartyTargets

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("一键清后台") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "将强制停止以下 ${targets.size} 个运行中的应用（已锁定的应用不会被清理）：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (targets.isEmpty()) {
                    Text(
                        "没有可清理的应用",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    targets.forEach { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val icon = app.icon
                            if (icon != null) {
                                Image(
                                    bitmap = icon,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (app.isSystem) {
                                        Spacer(Modifier.width(4.dp))
                                        SystemBadge()
                                    }
                                }
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (app.memoryBytes > 0L) formatBytes(app.memoryBytes) else "—",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (lockedApps.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "已锁定，不会清理（${lockedApps.size} 个）：" +
                            lockedApps.joinToString("、") { it.label },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (systemTargets.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = includeSystem,
                            onCheckedChange = { includeSystem = it }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "同时清理系统应用（${systemTargets.size} 个）",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "默认只清理第三方应用；清理系统应用可能影响系统功能",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(targets) },
                enabled = targets.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("清理 ${targets.size} 个")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun PolicyTab(
    ui: UiState,
    shizuku: ShizukuManager.State,
    viewModel: MainViewModel
) {
    val taskPackages = remember(ui.tasks) {
        ui.tasks.mapTo(HashSet()) { it.packageName }
    }
    val filteredApps = remember(
        ui.policyApps,
        ui.policyQuery,
        ui.policyShowSystemApps,
        ui.policyHideChecked,
        ui.policyChecked
    ) {
        val query = ui.policyQuery.trim().lowercase()
        ui.policyApps.filter { app ->
            (ui.policyShowSystemApps || !app.isSystem) &&
                (!ui.policyHideChecked || app.packageName !in ui.policyChecked) &&
                (
                    query.isEmpty() ||
                        app.label.lowercase().contains(query) ||
                        app.packageName.lowercase().contains(query)
                    )
        }
    }
    var pendingChange by remember { mutableStateOf<PendingPolicyChange?>(null) }
    var detailTarget by remember { mutableStateOf<ManagedApp?>(null) }
    var logVisible by remember { mutableStateOf(false) }
    var infoVisible by remember { mutableStateOf(false) }

    fun requestMode(app: ManagedApp, mode: BackgroundMode) {
        if (app.isSystem) {
            pendingChange = PendingPolicyChange(app, PolicyKind.BACKGROUND_ACTIVITY, mode = mode)
        } else {
            viewModel.setBackgroundMode(app, mode)
        }
    }

    fun requestData(app: ManagedApp, restricted: Boolean) {
        if (app.isSystem) {
            pendingChange = PendingPolicyChange(app, PolicyKind.BACKGROUND_DATA, restricted = restricted)
        } else {
            viewModel.setBackgroundData(app, restricted)
        }
    }

    fun requestUnrestricted(app: ManagedApp) {
        if (app.isSystem) {
            pendingChange = PendingPolicyChange(app, PolicyKind.ALLOW_ALL)
        } else {
            viewModel.setUnrestricted(app)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ShizukuStatusCard(shizuku = shizuku, viewModel = viewModel)
        if (shizuku.permissionGranted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ui.policyQuery,
                    onValueChange = viewModel::setPolicyQuery,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("搜索应用名或包名") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true
                )
                IconButton(onClick = { infoVisible = true }) {
                    Icon(Icons.Default.Info, contentDescription = "后台策略说明")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = ui.policyShowSystemApps,
                    onClick = { viewModel.setPolicyShowSystemApps(!ui.policyShowSystemApps) },
                    label = { Text("系统应用") }
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = ui.policyHideChecked,
                    onClick = { viewModel.setPolicyHideChecked(!ui.policyHideChecked) },
                    label = { Text("隐藏已检查") }
                )
                Text(
                    "已限制 ${ui.policyApps.count { it.backgroundMode == BackgroundMode.RESTRICTED }} · " +
                        "守护 ${ui.policyIntentCount} · " +
                        "${filteredApps.size}/${ui.policyApps.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
            }
            HorizontalDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    ui.policyLoading && ui.policyApps.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }

                    ui.policyApps.isEmpty() -> EmptyHint(
                        if (ui.policyHasLoaded) {
                            "没有可管理的应用"
                        } else {
                            "点击右上角刷新加载所有已安装应用"
                        }
                    )

                    filteredApps.isEmpty() -> EmptyHint("没有匹配的应用")

                    else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            PolicyRow(
                                app = app,
                                updating = app.packageName in ui.policyUpdating,
                                checked = app.packageName in ui.policyChecked,
                                hasTask = app.packageName in taskPackages,
                                onToggleActivity = { checked ->
                                    requestMode(
                                        app,
                                        if (checked) BackgroundMode.RESTRICTED else BackgroundMode.DEFAULT
                                    )
                                },
                                onToggleData = { requestData(app, it) },
                                onUnrestrict = { requestUnrestricted(app) },
                                onMore = { detailTarget = app }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        } else {
            EmptyHint("获得 Shizuku 权限后，这里可以批量管理所有应用的后台活动与后台数据")
        }
    }

    val target = detailTarget
    if (target != null) {
        PolicyDetailHost(
            app = target,
            ui = ui,
            viewModel = viewModel,
            onDismiss = { detailTarget = null }
        )
    }

    if (infoVisible) {
        AlertDialog(
            onDismissRequest = { infoVisible = false },
            title = { Text("后台策略说明") },
            text = {
                Text(
                    "限制后台活动：应用不再持续在后台运行，但仍可能被推送等事件唤醒，可能影响通知与同步。\n\n" +
                        "限制后台数据：仅限制后台移动数据，Wi-Fi 与前台使用不受影响。\n\n" +
                        "「无限制」会把应用加入 Doze 白名单；「不限制后台」会同时恢复后台活动和后台数据。\n\n" +
                        "策略守护：本应用会记住你设置的策略（当前守护 ${ui.policyIntentCount} 个应用）。" +
                        "系统在你打开应用、重启或清理后台后可能重置这些限制，每次打开或刷新策略页时会自动校验并恢复，恢复记录会写入操作日志。\n\n" +
                        "修改系统应用前会再次确认。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    infoVisible = false
                    viewModel.refreshPolicyLogs()
                    logVisible = true
                }) {
                    Text("查看操作日志")
                }
            },
            dismissButton = {
                TextButton(onClick = { infoVisible = false }) {
                    Text("知道了")
                }
            }
        )
    }

    if (logVisible) {
        PolicyLogDialog(logs = ui.policyLogs, onDismiss = { logVisible = false })
    }

    val change = pendingChange
    if (change != null) {
        AlertDialog(
            onDismissRequest = { pendingChange = null },
            title = { Text("修改系统应用") },
            text = {
                val what = when (change.kind) {
                    PolicyKind.BACKGROUND_ACTIVITY -> "后台活动"
                    PolicyKind.BACKGROUND_DATA -> "后台数据"
                    PolicyKind.ALLOW_ALL -> "后台活动与后台数据"
                }
                Text(
                    "${change.app.label} 是系统应用，修改其${what}策略可能影响系统功能。确定继续吗？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingChange = null
                    applyPolicyChange(viewModel, change)
                }) {
                    Text("确定修改")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingChange = null }) {
                    Text("取消")
                }
            }
        )
    }
}

private enum class PolicyKind { BACKGROUND_ACTIVITY, BACKGROUND_DATA, ALLOW_ALL }

private data class PendingPolicyChange(
    val app: ManagedApp,
    val kind: PolicyKind,
    val restricted: Boolean = false,
    val mode: BackgroundMode? = null
)

private fun applyPolicyChange(viewModel: MainViewModel, change: PendingPolicyChange) {
    when (change.kind) {
        PolicyKind.BACKGROUND_ACTIVITY ->
            viewModel.setBackgroundMode(change.app, change.mode ?: BackgroundMode.DEFAULT)

        PolicyKind.BACKGROUND_DATA ->
            viewModel.setBackgroundData(change.app, change.restricted)

        PolicyKind.ALLOW_ALL ->
            viewModel.setUnrestricted(change.app)
    }
}

@Composable
private fun PolicyRow(
    app: ManagedApp,
    updating: Boolean,
    checked: Boolean,
    hasTask: Boolean,
    onToggleActivity: (Boolean) -> Unit,
    onToggleData: (Boolean) -> Unit,
    onUnrestrict: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val icon = app.icon
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (app.backgroundMode == BackgroundMode.UNRESTRICTED) {
                        Spacer(Modifier.width(6.dp))
                        UnrestrictedBadge()
                    }
                    if (app.isSystem) {
                        Spacer(Modifier.width(6.dp))
                        SystemBadge()
                    }
                    if (checked) {
                        Spacer(Modifier.width(6.dp))
                        CheckedBadge()
                    }
                    if (hasTask) {
                        Spacer(Modifier.width(6.dp))
                        TaskBadge()
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onMore,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("更多")
            }
        }
        Spacer(Modifier.height(2.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 56.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PolicyChip(
                    text = "限制活动",
                    active = app.backgroundMode == BackgroundMode.RESTRICTED,
                    enabled = !updating,
                    onClick = { onToggleActivity(app.backgroundMode != BackgroundMode.RESTRICTED) },
                    modifier = Modifier.weight(1f)
                )
                PolicyChip(
                    text = "限制数据",
                    active = app.backgroundDataRestricted,
                    enabled = !updating,
                    onClick = { onToggleData(!app.backgroundDataRestricted) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PolicyChip(
                    text = "不限制后台",
                    active = app.backgroundMode == BackgroundMode.UNRESTRICTED &&
                        !app.backgroundDataRestricted,
                    enabled = !updating &&
                        (app.backgroundMode != BackgroundMode.UNRESTRICTED ||
                            app.backgroundDataRestricted),
                    onClick = onUnrestrict,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PolicyChip(
    text: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(shape)
            .background(
                if (active) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = (
                if (active) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                ).copy(alpha = if (enabled) 1f else 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PolicyDetailHost(
    app: ManagedApp,
    ui: UiState,
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    PolicyDetailDialog(
        app = app,
        taskCount = ui.tasks.count { it.packageName == app.packageName },
        checked = app.packageName in ui.policyChecked,
        updating = app.packageName in ui.policyUpdating,
        onDismiss = onDismiss,
        onApply = { mode, dataRestricted, isChecked ->
            onDismiss()
            viewModel.applyPolicyEdits(app, mode, dataRestricted)
            viewModel.setPolicyChecked(app, isChecked)
        },
        onStop = { force -> viewModel.stopPolicyApp(app, force) }
    )
}

@Composable
private fun PolicyDetailDialog(
    app: ManagedApp,
    taskCount: Int,
    checked: Boolean,
    updating: Boolean,
    onDismiss: () -> Unit,
    onApply: (BackgroundMode, Boolean, Boolean) -> Unit,
    onStop: (Boolean) -> Unit
) {
    var mode by remember(app.packageName) { mutableStateOf(app.backgroundMode) }
    var dataRestricted by remember(app.packageName) { mutableStateOf(app.backgroundDataRestricted) }
    var isChecked by remember(app.packageName) { mutableStateOf(checked) }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = app.icon
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (app.isSystem) {
                            Spacer(Modifier.width(6.dp))
                            SystemBadge()
                        }
                    }
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (app.isSystem) {
                    Text(
                        "系统应用：修改可能影响系统功能。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text("后台活动", style = MaterialTheme.typography.titleSmall)
                BackgroundModeOption(
                    value = BackgroundMode.DEFAULT,
                    title = "默认",
                    description = "由系统按应用的使用习惯管理",
                    selected = mode,
                    onSelect = { mode = it }
                )
                BackgroundModeOption(
                    value = BackgroundMode.RESTRICTED,
                    title = "减少后台活动",
                    description = "不允许持续在后台运行，可能影响通知与同步",
                    selected = mode,
                    onSelect = { mode = it }
                )
                BackgroundModeOption(
                    value = BackgroundMode.UNRESTRICTED,
                    title = "允许无限制的后台活动",
                    description = "加入 Doze 白名单，系统不会限制其后台运行",
                    selected = mode,
                    onSelect = { mode = it }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "限制后台数据",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = dataRestricted,
                        enabled = !updating,
                        onCheckedChange = { dataRestricted = it }
                    )
                }
                Text(
                    "仅影响后台移动数据，Wi-Fi 与前台使用不受影响",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "标记为已检查",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isChecked,
                        onCheckedChange = { isChecked = it }
                    )
                }
                if (taskCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "该应用有 $taskCount 个定时任务，强制停止可能打断正在进行的任务",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onStop(false) },
                        enabled = !updating,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("停止")
                    }
                    TextButton(
                        onClick = { onStop(true) },
                        enabled = !updating,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("强制停止", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", app.packageName, null)
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("应用信息")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !updating,
                onClick = { onApply(mode, dataRestricted, isChecked) }
            ) {
                Text("应用")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun BackgroundModeOption(
    value: BackgroundMode,
    title: String,
    description: String,
    selected: BackgroundMode,
    onSelect: (BackgroundMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(value) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected == value,
            onClick = { onSelect(value) }
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PolicyLogDialog(logs: List<PolicyLogEntry>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("操作日志") },
        text = {
            if (logs.isEmpty()) {
                Text("还没有操作记录")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(logs) { entry ->
                        Column(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (entry.success) "成功" else "失败",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.success) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                            Text(
                                text = "${DATE_TIME_FORMATTER.format(
                                    Instant.ofEpochMilli(entry.timestamp)
                                        .atZone(ZoneId.systemDefault())
                                )} · ${entry.action}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            entry.detail?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun UnrestrictedBadge() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = "无限制",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun CheckedBadge() {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = "已检查",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun TaskBadge() {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = "定时",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun ShizukuStatusCard(shizuku: ShizukuManager.State, viewModel: MainViewModel) {
    if (shizuku.permissionGranted) return

    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            when {
                !shizuku.binderAlive -> {
                    Text("Shizuku 服务未运行", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "1. 安装 Shizuku\n" +
                            "2. 通过 Root 或无线调试 / adb 启动 Shizuku 服务\n" +
                            "3. 回到本页重新检测",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        if (shizuku.shizukuInstalled) {
                            Button(onClick = { ShizukuManager.openShizuku(context) }) {
                                Text("打开 Shizuku")
                            }
                        } else {
                            Button(onClick = { ShizukuManager.openDownloadPage(context) }) {
                                Text("下载 Shizuku")
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = {
                            ShizukuManager.refresh()
                            viewModel.refreshApps()
                        }) {
                            Text("重新检测")
                        }
                    }
                }

                else -> {
                    Text(
                        if (shizuku.deniedPermanently) "Shizuku 权限被拒绝" else "尚未获得 Shizuku 授权",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (shizuku.deniedPermanently) {
                            "请在 Shizuku 应用内找到本应用并允许授权，或再次请求权限。"
                        } else {
                            "授予权限后，本应用才能通过 Shizuku 读取进程并执行强杀。"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Button(onClick = { viewModel.requestShizukuPermission() }) {
                            Text("请求权限")
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { ShizukuManager.openShizuku(context) }) {
                            Text("打开 Shizuku")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: RunningApp,
    locked: Boolean,
    onToggleLock: () -> Unit,
    onKill: () -> Unit,
    onSchedule: () -> Unit,
    onPolicy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = app.icon
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (locked) {
                    Spacer(Modifier.width(6.dp))
                    LockedBadge()
                }
                if (app.isSystem) {
                    Spacer(Modifier.width(6.dp))
                    SystemBadge()
                }
            }
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (app.memoryBytes > 0L) {
                    "内存 ${formatBytes(app.memoryBytes)}"
                } else {
                    "内存 —"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "进程数 ${app.processCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(2.dp))
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleLock),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = if (locked) "解锁 ${app.label}" else "锁定 ${app.label}",
                tint = if (locked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(20.dp)
            )
        }
        TextButton(
            onClick = onKill,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("关闭", color = MaterialTheme.colorScheme.error)
        }
        TextButton(
            onClick = onPolicy,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("策略")
        }
        TextButton(
            onClick = onSchedule,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("定时")
        }
    }
}

@Composable
private fun LockedBadge() {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = "已锁定",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun SystemBadge() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = "系统",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun MemoryTab(
    ui: UiState,
    shizuku: ShizukuManager.State,
    viewModel: MainViewModel
) {
    LaunchedEffect(Unit) {
        while (true) {
            viewModel.tickMemory()
            delay(MEMORY_SAMPLE_INTERVAL_MS)
        }
    }

    val info = ui.memoryInfo
    Column(modifier = Modifier.fillMaxSize()) {
        ShizukuStatusCard(shizuku = shizuku, viewModel = viewModel)
        if (info == null) {
            if (ui.memoryLoading || !ui.memoryHasLoaded) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    EmptyHint("无法读取系统内存信息，请确认 Shizuku 已授权后重试")
                }
            }
        } else {
            val maxAppBytes = remember(ui.memoryApps) {
                ui.memoryApps.maxOfOrNull { it.pssBytes } ?: 1L
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                item { MemorySummaryCard(info = info) }
                item { MemoryTrendCard(info = info, samples = ui.memoryHistory) }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "应用内存占用（PSS）",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (ui.memoryAppsLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
                when {
                    ui.memoryApps.isEmpty() -> item {
                        Text(
                            text = when {
                                ui.memoryAppsLoading -> "正在读取应用内存占用…"
                                ui.memoryAppsHasLoaded -> "未获取到应用内存占用，可点击右上角刷新重试"
                                else -> "获得 Shizuku 权限后显示各应用的内存占用"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }

                    else -> items(ui.memoryApps, key = { it.packageName }) { app ->
                        MemoryAppRow(app = app, maxBytes = maxAppBytes)
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun MemorySummaryCard(info: SystemMemory) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "已用内存",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            formatBytes(info.usedBytes),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "占用 ${(info.usedFraction * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "总内存",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatBytes(info.totalBytes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { info.usedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MemoryStatCell("可用", formatBytes(info.availableBytes), Modifier.weight(1f))
                MemoryStatCell("空闲", formatBytes(info.freeBytes), Modifier.weight(1f))
                MemoryStatCell(
                    "缓存",
                    if (info.detailed) formatBytes(info.cacheBytes) else "—",
                    Modifier.weight(1f)
                )
            }
            if (info.swapTotalBytes > 0L || info.thresholdBytes > 0L) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    MemoryStatCell(
                        "交换分区",
                        if (info.swapTotalBytes > 0L) {
                            "${formatBytes(info.swapUsedBytes)} / ${formatBytes(info.swapTotalBytes)}"
                        } else {
                            "无"
                        },
                        Modifier.weight(1f)
                    )
                    if (info.thresholdBytes > 0L) {
                        MemoryStatCell(
                            "低内存阈值",
                            formatBytes(info.thresholdBytes),
                            Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (!info.detailed) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "未获得 Shizuku 权限，仅显示系统基础内存数据",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MemoryStatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MemoryTrendCard(info: SystemMemory, samples: List<MemorySample>) {
    val primary = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceColor = MaterialTheme.colorScheme.surface

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            val spanSeconds = if (samples.size >= 2) {
                ((samples.last().timestamp - samples.first().timestamp) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "内存走势",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (spanSeconds >= 60L) {
                        "最近 ${spanSeconds / 60} 分 ${spanSeconds % 60} 秒"
                    } else {
                        "最近 $spanSeconds 秒"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            if (samples.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "正在采集内存数据…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val thresholdFraction = if (info.totalBytes > 0L &&
                    info.thresholdBytes in 1 until info.totalBytes
                ) {
                    info.thresholdBytes.toFloat() / info.totalBytes
                } else {
                    null
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.height(112.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            formatBytes(info.totalBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            formatBytes(info.totalBytes / 2),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                        ) {
                            val total = info.totalBytes.coerceAtLeast(1L)
                            val w = size.width
                            val h = size.height
                            val gridStroke = 1.dp.toPx()
                            for (i in 0..4) {
                                val y = h * i / 4f
                                drawLine(
                                    color = gridColor.copy(
                                        alpha = if (i == 0 || i == 4) 0.9f else 0.45f
                                    ),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = gridStroke
                                )
                            }
                            if (thresholdFraction != null) {
                                val y = h * (1f - thresholdFraction)
                                drawLine(
                                    color = errorColor.copy(alpha = 0.7f),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = gridStroke,
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(10f, 10f),
                                        0f
                                    )
                                )
                            }
                            val count = samples.size
                            val stepX = w / (count - 1).toFloat()
                            val points = samples.mapIndexed { index, sample ->
                                val fraction = (sample.usedBytes.toFloat() / total)
                                    .coerceIn(0f, 1f)
                                Offset(index * stepX, h * (1f - fraction))
                            }
                            val fillPath = Path().apply {
                                moveTo(points.first().x, h)
                                points.forEach { lineTo(it.x, it.y) }
                                lineTo(points.last().x, h)
                                close()
                            }
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        primary.copy(alpha = 0.32f),
                                        primary.copy(alpha = 0.02f)
                                    ),
                                    startY = 0f,
                                    endY = h
                                )
                            )
                            val linePath = Path().apply {
                                moveTo(points.first().x, points.first().y)
                                for (i in 1 until points.size) {
                                    lineTo(points[i].x, points[i].y)
                                }
                            }
                            drawPath(
                                path = linePath,
                                color = primary,
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            drawCircle(
                                color = primary,
                                radius = 4.dp.toPx(),
                                center = points.last()
                            )
                            drawCircle(
                                color = surfaceColor,
                                radius = 1.8.dp.toPx(),
                                center = points.last()
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = TIME_FORMATTER.format(
                                    Instant.ofEpochMilli(samples.first().timestamp)
                                        .atZone(ZoneId.systemDefault())
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = TIME_FORMATTER.format(
                                    Instant.ofEpochMilli(samples.last().timestamp)
                                        .atZone(ZoneId.systemDefault())
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "● 已用内存",
                        style = MaterialTheme.typography.labelSmall,
                        color = primary
                    )
                    if (thresholdFraction != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "- - 低内存阈值",
                            style = MaterialTheme.typography.labelSmall,
                            color = errorColor
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "每 2 秒采样",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryAppRow(app: AppMemory, maxBytes: Long) {
    val fraction = if (maxBytes <= 0L) {
        0f
    } else {
        (app.pssBytes.toFloat() / maxBytes).coerceIn(0f, 1f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = app.icon
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (app.isSystem) {
                    Spacer(Modifier.width(6.dp))
                    SystemBadge()
                }
            }
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatBytes(app.pssBytes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "${app.processCount} 个进程",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TaskListTab(ui: UiState, viewModel: MainViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (!ui.exactAlarmAllowed) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("未授予精确闹钟权限", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "定时任务可能延迟数分钟执行。请在系统设置中允许“闹钟和提醒”。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { viewModel.openExactAlarmSettings() }) {
                        Text("去授权")
                    }
                }
            }
        }
        if (ui.tasks.isEmpty()) {
            EmptyHint("还没有定时任务。\n在“运行中应用”里点击“定时”即可创建。")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(ui.tasks, key = { it.id }) { task ->
                    TaskRow(task = task, onCancel = { viewModel.cancelTask(task) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun TaskRow(task: ScheduledTask, onCancel: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = task.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = if (task.type == TaskType.DAILY) "每天" else "单次",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = task.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = describeTask(task),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        TextButton(
            onClick = onCancel,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("取消")
        }
    }
}

private fun describeTask(task: ScheduledTask): String {
    val triggerText = Instant.ofEpochMilli(task.triggerAt)
        .atZone(ZoneId.systemDefault())
        .format(DATE_TIME_FORMATTER)
    return when (task.type) {
        TaskType.ONCE -> "将在 $triggerText 关闭（单次）"
        TaskType.DAILY -> "每天 ${
            String.format(Locale.US, "%02d:%02d", task.hour, task.minute)
        } 关闭，下次 $triggerText"
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ScheduleDialog(
    app: RunningApp,
    exactAlarmAllowed: Boolean,
    onRequestExactAlarm: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (TaskType, Long, Int, Int) -> Unit
) {
    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    var minutesText by rememberSaveable { mutableStateOf("5") }
    val initialTime = remember { LocalTime.now().plusHours(1) }
    var hourText by rememberSaveable { mutableStateOf(initialTime.hour.toString()) }
    var minuteText by rememberSaveable { mutableStateOf("0") }

    val minutes = minutesText.toLongOrNull()
    val hour = hourText.toIntOrNull()
    val minute = minuteText.toIntOrNull()
    val minutesValid = minutes != null && minutes in 1L..10_080L
    val timeValid = hour != null && hour in 0..23 && minute != null && minute in 0..59
    val valid = if (modeIndex == 0) minutesValid else timeValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("定时关闭 ${app.label}") },
        text = {
            Column {
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = modeIndex == 0, onClick = { modeIndex = 0 })
                    Text("N 分钟后关闭")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = modeIndex == 1, onClick = { modeIndex = 1 })
                    Text("每天固定时间关闭")
                }
                if (modeIndex == 0) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { value ->
                            minutesText = value.filter { it.isDigit() }.take(5)
                        },
                        label = { Text("分钟数（1-10080）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row {
                        OutlinedTextField(
                            value = hourText,
                            onValueChange = { value ->
                                hourText = value.filter { it.isDigit() }.take(2)
                            },
                            label = { Text("时 (0-23)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = minuteText,
                            onValueChange = { value ->
                                minuteText = value.filter { it.isDigit() }.take(2)
                            },
                            label = { Text("分 (0-59)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (!exactAlarmAllowed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "系统未授权精确闹钟，任务可能延迟执行。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(onClick = onRequestExactAlarm) {
                        Text("去授权")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    if (modeIndex == 0) {
                        onConfirm(TaskType.ONCE, minutes ?: 5L, 0, 0)
                    } else {
                        onConfirm(TaskType.DAILY, 0L, hour ?: 0, minute ?: 0)
                    }
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
