package com.appkiller.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class TaskAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(TaskScheduler.EXTRA_TASK_ID, -1L)
        if (taskId <= 0L) return

        // The receiver may be the only component running; keep the process alive until the
        // force-stop command and the notification are done.
        val pendingResult = goAsync()
        Thread({
            try {
                TaskExecutor.execute(context.applicationContext, taskId)
            } catch (throwable: Throwable) {
                Log.e(TAG, "Scheduled task $taskId failed", throwable)
            } finally {
                pendingResult.finish()
            }
        }, "appkiller-task-$taskId").start()
    }

    private companion object {
        const val TAG = "TaskAlarmReceiver"
    }
}
