package com.appkiller.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.appkiller.data.ScheduledTask
import com.appkiller.data.TaskStore
import com.appkiller.data.TaskType
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Wraps AlarmManager. Exact alarms are used when the system allows it (SCHEDULE_EXACT_ALARM),
 * otherwise the task falls back to setAndAllowWhileIdle which may be delayed by Doze.
 */
object TaskScheduler {

    const val EXTRA_TASK_ID = "extra_task_id"
    private const val ACTION_FIRE = "com.appkiller.action.FIRE_TASK"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * Arms the alarm for [task]. Returns true when an exact alarm was scheduled.
     */
    fun schedule(context: Context, task: ScheduledTask): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = maxOf(task.triggerAt, System.currentTimeMillis() + 1_000L)
        val operation = pendingIntent(context, task.id)
        val exactAllowed = canScheduleExactAlarms(context)
        return try {
            if (exactAllowed) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            }
            exactAllowed
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            false
        }
    }

    fun cancel(context: Context, taskId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { alarmManager.cancel(pendingIntent(context, taskId)) }
    }

    /**
     * Re-arms every stored task. Called at boot / app update and when the app starts, because
     * alarms are cleared when the app is force-stopped or the device reboots.
     * One-off tasks that expired while the device was off run shortly after boot.
     */
    fun rescheduleAll(context: Context) {
        val store = TaskStore.get(context)
        val now = System.currentTimeMillis()
        store.getAll().forEach { task ->
            val updated = when {
                task.type == TaskType.ONCE && task.triggerAt <= now ->
                    task.copy(triggerAt = now + 10_000L)
                task.type == TaskType.DAILY ->
                    task.copy(triggerAt = nextDailyTrigger(task.hour, task.minute, now))
                else -> task
            }
            if (updated != task) store.upsert(updated)
            schedule(context, updated)
        }
    }

    /** Next epoch millis at [hour]:[minute] local time strictly after [now]. */
    fun nextDailyTrigger(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long {
        val zone = ZoneId.systemDefault()
        val nowZoned = Instant.ofEpochMilli(now).atZone(zone)
        var target = nowZoned.toLocalDate().atTime(LocalTime.of(hour, minute)).atZone(zone)
        if (target.toInstant().toEpochMilli() <= now + 1_000L) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    private fun pendingIntent(context: Context, taskId: Long): PendingIntent {
        val intent = Intent(context, TaskAlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_TASK_ID, taskId)
        return PendingIntent.getBroadcast(
            context,
            requestCode(taskId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun requestCode(taskId: Long): Int = (taskId xor (taskId ushr 32)).toInt()
}
