package com.appkiller.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.appkiller.MainActivity
import com.appkiller.R
import com.appkiller.data.ScheduledTask

object NotificationHelper {

    private const val TAG = "NotificationHelper"
    private const val CHANNEL_ID = "scheduled_task_results"
    private const val CHANNEL_NAME = "定时任务结果"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "定时关闭任务的执行结果"
        }
        manager.createNotificationChannel(channel)
    }

    fun showTaskResult(context: Context, task: ScheduledTask, success: Boolean, error: String?) {
        ensureChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (success) {
            "已按计划关闭 ${task.label}"
        } else {
            "定时关闭 ${task.label} 失败"
        }
        val text = if (success) {
            "执行 am force-stop ${task.packageName} 成功"
        } else {
            error ?: "未知错误"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(task.id.toInt(), notification)
        } catch (throwable: Throwable) {
            Log.w(TAG, "Failed to post task result notification", throwable)
        }
    }
}
