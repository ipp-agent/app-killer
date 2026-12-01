package com.appkiller.data

enum class TaskType { ONCE, DAILY }

data class ScheduledTask(
    val id: Long,
    val packageName: String,
    val label: String,
    val type: TaskType,
    /** Next planned trigger time (epoch millis). */
    val triggerAt: Long,
    /** Local time for DAILY tasks. */
    val hour: Int,
    val minute: Int,
    val createdAt: Long
)
