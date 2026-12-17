# 进程猎手（AppKiller）

一个基于 [Shizuku](https://shizuku.rikka.app/) 的 Android 工具应用：查看当前正在运行的第三方应用、一键强制停止、按"X 分钟后"或"每天固定时间"自动关闭应用。

技术栈：Kotlin + Jetpack Compose（Material 3），`minSdk 26`，`targetSdk 34`，AGP 8.5.2 / Gradle 8.7 / Kotlin 2.0.21。

> 普通应用在 Android 6+ 上无法通过 `getRunningAppProcesses` 获取其它应用的进程，也无法 `force-stop` 其它应用。本应用通过 Shizuku 以 ADB shell（或 root）身份执行 `ps` 与 `am force-stop` 来实现这些能力，因此**必须先安装并启动 Shizuku 并授权**。

---

## 功能

- **运行中应用列表**：通过 Shizuku 执行 `ps -A` 获取进程，再用 `PackageManager` 映射包名、应用名、图标；排除自身；系统应用保留并显示"系统"标记；每项显示该应用当前内存占用（PSS）与进程数。
- **搜索过滤**：按应用名或包名过滤；可开关"显示系统应用"。
- **应用锁定**：每个运行中应用右侧有锁形按钮，锁定状态持久化保存；已锁定的应用会被"一键清后台"跳过，带"已锁定"标记（仍可单独点"关闭"强杀，会二次提示）。
- **一键清后台**：强制停止当前所有运行中的第三方应用；默认弹出确认清单（可逐项查看应用、包名与内存占用，并列出被跳过的已锁定应用），默认不清理系统应用，需在清单中勾选"同时清理系统应用"才会包含；"清后台前确认"可关闭（关闭后直接执行）。
- **一键强杀**：列表每项提供"关闭"按钮，通过 Shizuku 执行 `am force-stop <包名>`，执行后自动刷新列表并用 Snackbar 提示结果。
- **内存标签页**：
  - 系统内存概览：已用 / 可用 / 空闲 / 缓存、总内存、交换分区、低内存阈值（来自 `/proc/meminfo`，无 Shizuku 时降级为 `ActivityManager.MemoryInfo`）；
  - 内存走势图：前台每 2 秒采样一次并绘制折线面积图（保留最近约 5 分钟），标出低内存阈值虚线；
  - 应用内存占用排行：按应用聚合 PSS（优先解析 `dumpsys meminfo` 的 `Total PSS by process:`，部分 ROM 不可用时回退 `smaps_rollup`），显示占比条、进程数与系统标记。
- **策略守护（v3.0）**：在策略页设置的「限制后台活动 / 不限制后台 / 限制后台数据」会持久化保存。Android 在你打开被限制的应用时会把它的待机分组移回 active，部分 ROM 也会重算 AppOps，导致限制过一段时间后"失效"；本应用每次打开、刷新或进入策略页时都会把系统当前状态与已保存策略比对，自动重新应用被系统重置的限制，并在顶部提示「已自动恢复 N 项被系统重置的后台策略」，恢复记录写入操作日志。
- **定时关闭**：
  - 单次：N 分钟后关闭（1 ～ 10080 分钟）；
  - 每天：指定 `HH:mm` 每天关闭；
  - `AlarmManager` + `BroadcastReceiver`（`setExactAndAllowWhileIdle`），Android 12+ 支持 `SCHEDULE_EXACT_ALARM` 精确闹钟授权，未授权时自动降级为 `setAndAllowWhileIdle`；
  - 任务持久化在 `SharedPreferences`（JSON），进程被杀 / 设备重启不丢失；`BOOT_COMPLETED` 后自动重排闹钟；
  - 独立的"定时任务"页可查看下次触发时间、类型并取消任务；
  - 执行结果通过通知反馈（Android 13+ 需通知权限）。
- **Shizuku 接入引导**：未安装 / 服务未运行 / 未授权 / 已授权四种状态 UI；支持请求权限、打开 Shizuku、跳转下载页；监听 binder 断开与重新收到，服务重启后自动重新绑定。

---

## 环境要求

| 项目 | 要求 |
| --- | --- |
| 设备 | Android 8.0（API 26）及以上 |
| Shizuku | 已安装并已启动服务（支持 Root / adb / Android 11+ 无线调试） |
| 构建 | JDK 17+、Android SDK Platform 34、Android Studio Ladybug 或更新版本 |

---

## 构建步骤

### Android Studio（推荐）

1. `File → Open`，选择本目录（含 `settings.gradle.kts` 的根目录）。
2. 等待 Gradle Sync 完成（首次会自动下载依赖；Android Studio 会生成 `local.properties` 指向本机 SDK）。
3. 连接 Android 8.0+ 设备，点击 Run 即可；或 `Build → Build Bundle(s) / APK(s) → Build APK(s)` 生成 debug APK。

### 命令行

```bash
# 需要 JDK 17+，并设置 ANDROID_HOME 或在根目录 local.properties 写入 sdk.dir
./gradlew assembleDebug

# 产物：app/build/outputs/apk/debug/app-debug.apk
```

`local.properties`（含本机 SDK 路径）已被 `.gitignore` 排除，请勿提交。

### GitHub Actions 自动构建

仓库包含 `.github/workflows/build-debug.yml`：

- **Debug 构建**：推送到 `main` 分支、提交 Pull Request、或手动 `workflow_dispatch`（非 tag）时触发；流程为 `ubuntu-latest` + JDK 17 + Android SDK 34 / build-tools 34.0.0 + Gradle 缓存，执行 `./gradlew assembleDebug`；产物在 Actions 运行页面的 Artifacts 中下载 `appkiller-debug-apk`（即 `app-debug.apk`）。
- **Release 发布**：推送 `v*` 标签（如 `git tag v1.0.0 && git push origin v1.0.0`）时触发；流程使用 Secrets `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 还原签名密钥并执行 `./gradlew assembleRelease`，随后自动创建与标签同名的 GitHub Release，并上传 `AppKiller-<tag>.apk`。

---

## Shizuku 安装与授权

### 1. 安装 Shizuku

- Google Play 搜索 **Shizuku**；或
- 官网下载：<https://shizuku.rikka.app/download/>；或
- GitHub Releases：<https://github.com/RikkaApps/Shizuku/releases>。

包名为 `moe.shizuku.privileged.api`。本应用启动时会检测是否已安装。

### 2. 启动 Shizuku 服务

- **已 Root**：打开 Shizuku → "通过 root 启动"。
- **Android 11+（无 Root）**：开发者选项 → 开启"无线调试" → 在 Shizuku 内使用"无线调试"配对并启动。
- **Android 10 及以下 / 无无线调试**：用 USB 连接电脑，执行：

  ```bash
  adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh
  ```

  （具体路径以 Shizuku 应用内"启动指南"为准。）

> Shizuku 服务依赖 adb/root 进程存活。**设备每次重启后都需要重新启动 Shizuku 服务**（Root 模式下可在 Shizuku 设置中开启开机自启）。

### 3. 在本应用中授权

1. 打开「进程猎手」，顶部状态卡会显示 Shizuku 状态；
2. 服务运行但未授权时，点击 **请求权限**；
3. 在 Shizuku 弹出的授权对话框中点 **允许**；
4. 状态卡变为"Shizuku 已连接，权限已授予"，列表自动加载。

若误点"拒绝且不再询问"，请打开 Shizuku → 应用管理 → 找到"进程猎手" → 允许授权。Shizuku 服务重启或设备重启后，本应用会自动重新绑定 binder；权限被系统/Shizuku 撤销时需要重新授权。

---

## 使用说明

1. **刷新列表**：右上角刷新按钮；授权成功后会自动加载一次。
2. **搜索**：输入应用名或包名关键字；"显示系统应用"开关控制是否展示系统应用（带"系统"标记）。
3. **立即关闭**：点击列表项右侧 **关闭**，执行 `am force-stop <包名>`，完成后自动刷新并提示结果。
4. **锁定应用**：点击列表项右侧锁形图标切换锁定；已锁定应用不会被"一键清后台"清理。
5. **一键清后台**：点击 **一键清后台 (N)**；开启"清后台前确认"（默认开启）时会先展示待清理清单，确认后逐个执行 `am force-stop`，自动跳过系统应用（除非在清单中勾选"同时清理系统应用"）和已锁定应用。
6. **查看内存**：切到"内存"标签页查看系统内存概览、内存走势与应用内存占用排行；右上角刷新会同时刷新内存数据。
7. **创建定时任务**：点击 **定时**，选择：
   - "N 分钟后关闭"：输入 1 ～ 10080 分钟；
   - "每天固定时间关闭"：输入小时（0-23）与分钟（0-59）。
8. **管理定时任务**：切到"定时任务"标签页，可查看类型、包名、下次触发时间，点击 **取消** 删除任务并撤销闹钟。
9. **精确闹钟权限（Android 12+）**：任务页或创建任务弹窗会提示，点击 **去授权** 跳转系统"闹钟和提醒"权限页。未授权时任务仍会执行，但可能延迟数分钟。
10. **通知权限（Android 13+）**：首次启动会请求；拒绝后任务仍会执行，但看不到结果通知（不影响功能）。
11. **后台策略**：切到"策略"标签页，可按应用开关「限制活动」「限制数据」或「不限制后台」；点「更多」可查看详情、停止 / 强制停止应用或跳转应用信息。顶部统计里的「守护 N」表示策略守护已记住策略的应用数。若系统重置了限制，下次打开或刷新时会自动恢复，可在说明弹窗 →「查看操作日志」里看到「自动恢复」记录；在策略页把应用改回「默认」并关闭「限制数据」即可解除守护。

---

## 技术实现要点

| 模块 | 说明 |
| --- | --- |
| Shizuku 接入 | `dev.rikka.shizuku:api:13.0.0` + `provider:13.0.0`，Manifest 中注册 `ShizukuProvider`（`${applicationId}.shizuku`），通过 `Shizuku.requestPermission()` 请求权限 |
| 执行命令 | `Shizuku.newProcess(arrayOf("sh", "-c", cmd), null, null)`，以 shell uid 运行 `ps -A` / `am force-stop` |
| 应用列表 | 解析 `ps -A` 最后一列进程名：`com.foo:service` 截断为 `com.foo`；非包名的进程名（如 `com.google.android.gms.persistent`）最多回退两段点分查找已安装包；再用 `PackageManager` 取名称/图标/系统标记 |
| 定时 | `AlarmManager.setExactAndAllowWhileIdle`（未授权精确闹钟时 `setAndAllowWhileIdle`）；`BroadcastReceiver` + `goAsync()` 在后台线程执行；每日任务执行后重排下一天 |
| 持久化 | `SharedPreferences` 中的 JSON 数组（任务列表 + 自增 ID），接收器写入使用 `commit()` |
| 开机恢复 | `BootReceiver` 监听 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` 重排全部任务 |
| UI | 单 Activity + Compose：顶部状态卡 + 底部导航栏（运行中 / 内存 / 策略 / 定时任务），支持左右滑动切换页面；搜索、列表、创建任务对话框 |
| 内存读取 | `/proc/meminfo` 解析系统内存；`dumpsys meminfo` 的 `Total PSS by process:` 计算进程 PSS（回退 `ps` + `grep -H '^Pss:' /proc/[0-9]*/smaps_rollup`），按包名聚合；纯解析逻辑在 `MemoryParsers` 中有 JVM 单元测试（CI 执行 `testDebugUnitTest`） |
| 后台策略 | 限制活动：先移出 Doze 白名单 → 同时写入 `RUN_ANY_IN_BACKGROUND` 与旧版 `RUN_IN_BACKGROUND` 两个 AppOps（`ignore`）→ `am set-standby-bucket <pkg> restricted`；限制数据：`cmd netpolicy add restrict-background-blacklist <uid>`；策略意图持久化在 `PolicyIntentStore`（SharedPreferences JSON），加载策略列表时 `loadAndReconcile` 负责比对并自动恢复漂移 |

---

## 项目结构

```
app-killer/
├── .github/workflows/build-debug.yml   # GitHub Actions：构建 debug APK
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/appkiller/
│       │   ├── App.kt                  # Application：通知渠道 + Shizuku 初始化
│       │   ├── MainActivity.kt
│       │   ├── alarm/
│       │   │   ├── TaskScheduler.kt    # AlarmManager 封装、下次每日触发计算
│       │   │   ├── TaskAlarmReceiver.kt
│       │   │   ├── TaskExecutor.kt     # 到点执行 am force-stop + 通知 + 重排
│       │   │   └── BootReceiver.kt
│       │   ├── data/
│       │   │   ├── AppRepository.kt    # ps 解析 + PackageManager 映射
│       │   │   ├── RunningApp.kt
│       │   │   ├── ScheduledTask.kt
│       │   │   ├── TaskStore.kt        # SharedPreferences JSON 持久化
│       │   │   ├── MemoryParsers.kt    # 内存解析（纯 Kotlin，带 JVM 单测）
│       │   │   ├── MemoryRepository.kt
│       │   │   ├── MemoryModels.kt / MemoryFormat.kt
│       │   │   ├── BackgroundPolicyRepository.kt # 后台策略读写 + 漂移恢复
│       │   │   ├── DesiredPolicy.kt    # 用户策略意图与漂移判断（纯 Kotlin，带 JVM 单测）
│       │   │   ├── PolicyIntent.kt     # 策略意图持久化（PolicyIntentStore）
│       │   │   ├── PolicyLog.kt        # 后台策略操作日志
│       │   │   └── ManagedApp.kt
│       │   ├── notification/NotificationHelper.kt
│       │   ├── shizuku/
│       │   │   ├── ShizukuManager.kt   # binder 生命周期 + 权限状态
│       │   │   └── ShizukuShell.kt     # 通过 Shizuku 执行 shell 命令
│       │   └── ui/
│       │       ├── MainScreen.kt       # Compose UI
│       │       ├── MainViewModel.kt
│       │       └── theme/Theme.kt
│       ├── res/                        # 图标、主题、字符串
│       └── test/java/com/appkiller/data/  # JVM 单元测试（MemoryParsersTest / DesiredPolicyTest）
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradle/wrapper/…                    # Gradle 8.7 wrapper
├── gradlew / gradlew.bat
└── README.md
```

---

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `moe.shizuku.manager.permission.API_V23` | 接收 Shizuku binder / 请求 Shizuku 授权 |
| `QUERY_ALL_PACKAGES` | Android 11+ 下查询全部已安装应用信息（列表映射、图标、名称） |
| `SCHEDULE_EXACT_ALARM` | Android 12+ 精确定时；未授权时自动降级 |
| `POST_NOTIFICATIONS` | Android 13+ 任务结果通知 |
| `RECEIVE_BOOT_COMPLETED` | 重启后恢复定时任务 |

本应用不声明 `INTERNET` 权限，不联网、不上传任何数据。

---

## 已知限制

1. **`force-stop` 等价于系统"强行停止"**：会立即杀死应用全部进程，未保存的数据可能丢失，账号可能被登出，推送/同步会中断。请勿对重要应用随意使用。
2. **部分应用杀不干净或会被自动拉起**：系统关键应用、带前台服务的应用、被系统/厂商自启动策略、JobScheduler、账户同步、推送服务拉起的应用，可能在强杀后重新启动；这是 Android 机制，不是本应用能保证的。
3. **Shizuku 服务生命周期**：设备重启、adb/root 进程退出后 Shizuku 服务会停止，必须重新启动；服务重启后本应用会自动重新绑定 binder，但**定时任务在 Shizuku 未运行时无法执行**，会发送失败通知。每日任务会保留并顺延到下一次，单次任务执行后删除。
4. **Doze / 省电策略**：未授予精确闹钟时使用 `setAndAllowWhileIdle`，可能延迟数分钟；即使授予，深度 Doze、厂商后台限制（MIUI/EMUI/ColorOS 等）仍可能延迟或拦截广播。建议在系统设置中关闭本应用的电池优化，并允许自启动/后台运行。
5. **闹钟会被系统清除**：设备重启、应用被系统"强行停止"、应用更新都会清除已设置的 AlarmManager 闹钟。应用在开机、更新、下次打开时会自动重排；单次任务若在关机期间过期，会在开机后约 10 秒执行。
6. **进程列表是启发式映射**：解析 `ps` 的进程名并回退匹配包名，个别进程名与包名不一致的进程可能被合并或漏掉；多用户 / 工作资料、隔离进程（isolated process）未单独处理，仅覆盖当前用户。
7. **系统应用保留展示**：默认显示系统应用（可关闭开关），系统应用通常无法被杀或会立即重启，界面上仅作标记。
8. **`QUERY_ALL_PACKAGES`**：这是应用商店敏感权限，本工程用于侧载/个人使用，不用于上架 Google Play。
9. **未使用前台服务**：定时任务依赖 `BroadcastReceiver + goAsync()` 执行数秒级的强杀与通知；极端情况下（系统在广播处理期间杀进程）可能失败，但任务会保留/重排。
10. **Shizuku API 版本**：使用 `13.0.0`（最后提供 `Shizuku.newProcess` 公开 API 的版本）；Shizuku 服务端向后兼容该 API。若未来升级到 API 14+，需改用 `transactRemote` / UserService 方案。
11. **验证范围**：本工程在云端环境编写，未连接 Android 真机验证 Shizuku 实际授权、`am force-stop` 与定时触发行为；编译结果请查看仓库 Actions 页面（workflow 会构建 debug APK）。
12. **后台限制仍可能被系统短暂重置**：打开被限制的应用时系统会把它移出 `restricted` 待机分组，部分 ROM 的省电策略也会重算 AppOps。"策略守护"会在每次打开应用、刷新或进入策略页时自动校验并恢复，但两次打开之间限制可能暂时失效；本应用不运行常驻前台服务。若直接在系统设置里改了同一应用的策略，下次校验时会被本应用记住的策略覆盖；要解除守护，请在策略页改回「默认」并关闭「限制数据」。
13. **策略守护范围**：只覆盖通过本应用策略页设置且当前仍安装的应用；卸载应用后对应记录会被自动清理。

---

## 鸣谢

本项目在实现过程中参考了以下开源项目与资料中的思路、命令用法或文档，在此致谢（仅借鉴思路与命令组合，未复制第三方源码；本项目保持 MIT 许可）：

- [Shizuku](https://github.com/RikkaApps/Shizuku)（RikkaApps）—— 核心运行机制：以 ADB shell / root 身份执行 `ps`、`am force-stop`、`appops`、`deviceidle` 等命令，以及 `ShizukuProvider` 与权限授权模型。
- [awesome-shizuku](https://github.com/timschneeb/awesome-shizuku)（timschneeb）—— Shizuku 生态项目索引，用于调研同类工具。
- [MineApp](https://github.com/henry-97/MineApp)（henry-97）—— 后台限制实践：先移出 Doze 白名单再写入 `restricted` 待机分组（否则白名单应用处于 EXEMPTED，写入会静默失败）；打开应用会把待机分组重置回 active，因此每次刷新都要对被限制应用重新施加；同时写入多个后台 AppOps。
- [BatteryWatch](https://github.com/FoxSoftware-code/BatteryWatch)（FoxSoftware-code）—— 通过 Shizuku 组合 `appops RUN_ANY_IN_BACKGROUND` + `am set-standby-bucket restricted` + `am force-stop` 做后台限制与强停的方案参考。
- [AppOpsX](https://github.com/8enet/AppOpsX)（8enet）—— 不同系统版本下 `RUN_IN_BACKGROUND` / `RUN_ANY_IN_BACKGROUND` 的兼容处理思路。
- [RunInBackgroundPermissionSetter](https://github.com/MrBIMC/RunInBackgroundPermissionSetter)（MrBIMC）—— `RUN_IN_BACKGROUND` AppOp 读写方式参考。
- [Hail](https://github.com/aistra0528/Hail)（aistra0528）—— 应用冻结 / 停用 / 暂停等"按需停止应用"的功能与交互设计启发（本项目借鉴了"停止 / 强制停止"的产品思路）。
- [Brevent（黑域）](https://github.com/brevent/Brevent)（brevent）—— 无 root 后台管控的产品思路启发。

---

## 常见问题

- **点"请求权限"没有反应**：确认 Shizuku 服务已启动（状态卡不应显示"服务未运行"）；若曾在 Shizuku 中拒绝并勾选不再询问，请到 Shizuku → 应用管理里手动允许。
- **列表为空**：确认已授权；尝试点击刷新；部分 ROM 的 `ps` 输出格式差异较大时可能解析不到，可在 Logcat 查看 `AppRepository` 相关错误。
- **定时任务不执行**：检查 Shizuku 是否仍在运行、是否授予精确闹钟、是否关闭了本应用的电池优化；任务页会显示下次触发时间。
- **重启后任务没执行**：确认已授予自启动/后台运行权限，且开机后 Shizuku 服务已重新启动。
