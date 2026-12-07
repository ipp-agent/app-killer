package com.appkiller.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

data class PolicyLogEntry(
    val timestamp: Long,
    val packageName: String,
    val label: String,
    val action: String,
    val success: Boolean,
    val detail: String?
)

/**
 * Persists the most recent background-policy operations so the user can tell whether the system
 * accepted a command. Kept small (last [MAX_ENTRIES]) and written with commit() from UI coroutines.
 */
class PolicyLogStore private constructor(context: Context) {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getAll(): List<PolicyLogEntry> = read()

    @Synchronized
    fun add(entry: PolicyLogEntry) {
        val entries = read().toMutableList()
        entries.add(0, entry)
        write(entries.take(MAX_ENTRIES))
    }

    private fun read(): List<PolicyLogEntry> {
        val raw = preferences.getString(KEY_ENTRIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val packageName = obj.optString("packageName")
                    if (packageName.isBlank()) continue
                    add(
                        PolicyLogEntry(
                            timestamp = obj.optLong("timestamp"),
                            packageName = packageName,
                            label = obj.optString("label", packageName),
                            action = obj.optString("action"),
                            success = obj.optBoolean("success"),
                            detail = obj.optString("detail").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        } catch (throwable: Throwable) {
            Log.w(TAG, "Failed to parse policy log", throwable)
            emptyList()
        }
    }

    private fun write(entries: List<PolicyLogEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().apply {
                put("timestamp", entry.timestamp)
                put("packageName", entry.packageName)
                put("label", entry.label)
                put("action", entry.action)
                put("success", entry.success)
                put("detail", entry.detail.orEmpty())
            })
        }
        preferences.edit().putString(KEY_ENTRIES, array.toString()).commit()
    }

    companion object {
        private const val TAG = "PolicyLogStore"
        private const val PREFS_NAME = "policy_log"
        private const val KEY_ENTRIES = "entries"
        private const val MAX_ENTRIES = 50

        @Volatile
        private var instance: PolicyLogStore? = null

        fun get(context: Context): PolicyLogStore =
            instance ?: synchronized(this) {
                instance ?: PolicyLogStore(context.applicationContext).also { instance = it }
            }
    }
}
