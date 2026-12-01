package com.appkiller.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists scheduled tasks as JSON in SharedPreferences so they survive process death and reboots.
 * Writes use commit() because a broadcast receiver thread may be killed right after it returns.
 */
class TaskStore private constructor(context: Context) {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getAll(): List<ScheduledTask> = read().sortedBy { it.triggerAt }

    @Synchronized
    fun find(id: Long): ScheduledTask? = read().firstOrNull { it.id == id }

    @Synchronized
    fun upsert(task: ScheduledTask) {
        val tasks = read().filterNot { it.id == task.id }.toMutableList()
        tasks.add(task)
        write(tasks)
    }

    @Synchronized
    fun remove(id: Long) {
        write(read().filterNot { it.id == id })
    }

    @Synchronized
    fun nextId(): Long {
        val id = preferences.getLong(KEY_NEXT_ID, 1L)
        preferences.edit().putLong(KEY_NEXT_ID, id + 1).commit()
        return id
    }

    private fun read(): MutableList<ScheduledTask> {
        val raw = preferences.getString(KEY_TASKS, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            val tasks = mutableListOf<ScheduledTask>()
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val packageName = obj.optString("packageName")
                if (packageName.isBlank()) continue
                val type = runCatching { TaskType.valueOf(obj.optString("type")) }
                    .getOrDefault(TaskType.ONCE)
                tasks.add(
                    ScheduledTask(
                        id = obj.optLong("id"),
                        packageName = packageName,
                        label = obj.optString("label", packageName),
                        type = type,
                        triggerAt = obj.optLong("triggerAt"),
                        hour = obj.optInt("hour"),
                        minute = obj.optInt("minute"),
                        createdAt = obj.optLong("createdAt")
                    )
                )
            }
            tasks
        } catch (throwable: Throwable) {
            Log.w(TAG, "Failed to parse stored tasks", throwable)
            mutableListOf()
        }
    }

    private fun write(tasks: List<ScheduledTask>) {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(JSONObject().apply {
                put("id", task.id)
                put("packageName", task.packageName)
                put("label", task.label)
                put("type", task.type.name)
                put("triggerAt", task.triggerAt)
                put("hour", task.hour)
                put("minute", task.minute)
                put("createdAt", task.createdAt)
            })
        }
        preferences.edit().putString(KEY_TASKS, array.toString()).commit()
    }

    companion object {
        private const val TAG = "TaskStore"
        private const val PREFS_NAME = "scheduled_tasks"
        private const val KEY_TASKS = "tasks"
        private const val KEY_NEXT_ID = "next_id"

        @Volatile
        private var instance: TaskStore? = null

        fun get(context: Context): TaskStore =
            instance ?: synchronized(this) {
                instance ?: TaskStore(context.applicationContext).also { instance = it }
            }
    }
}
