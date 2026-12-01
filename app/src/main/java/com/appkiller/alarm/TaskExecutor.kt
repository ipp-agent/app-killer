package com.appkiller.alarm

import android.content.Context
import com.appkiller.data.TaskStore
import com.appkiller.data.TaskType
import com.appkiller.notification.NotificationHelper
import com.appkiller.shizuku.ShizukuShell

object TaskExecutor {

    private const val BINDER_WAIT_MS = 8_000L
    private const val COMMAND_TIMEOUT_MS = 20_000L

    fun execute(context: Context, taskId: Long) {
        val store = TaskStore.get(context)
        val task = store.find(taskId) ?: return

        val result = runCatching {
            if (!ShizukuShell.waitForBinder(BINDER_WAIT_MS)) {
                throw IllegalStateException("Shizuku 服务未运行，请重新启动 Shizuku")
            }
            if (!ShizukuShell.hasPermission()) {
                throw IllegalStateException("Shizuku 权限已被撤销，请重新授权")
            }
            val shellResult = ShizukuShell.exec("am force-stop ${task.packageName}", COMMAND_TIMEOUT_MS)
            if (!shellResult.success) {
                throw IllegalStateException(
                    shellResult.combined.ifBlank { "am force-stop 退出码 ${shellResult.exitCode}" }
                )
            }
        }

        NotificationHelper.showTaskResult(
            context = context,
            task = task,
            success = result.isSuccess,
            error = result.exceptionOrNull()?.message
        )

        when (task.type) {
            TaskType.DAILY -> {
                val next = task.copy(triggerAt = TaskScheduler.nextDailyTrigger(task.hour, task.minute))
                store.upsert(next)
                TaskScheduler.schedule(context, next)
            }
            TaskType.ONCE -> store.remove(taskId)
        }
    }
}
