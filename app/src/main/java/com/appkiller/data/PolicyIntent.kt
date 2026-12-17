package com.appkiller.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** One restriction that was re-applied (or failed to re-apply) during policy reconciliation. */
data class PolicyDriftFix(
    val packageName: String,
    val label: String,
    val action: String,
    val success: Boolean,
    val detail: String?
)

/** Result of loading installed apps and reconciling them with the persisted user intent. */
data class PolicyLoadResult(
    val apps: List<ManagedApp>,
    val restored: List<PolicyDriftFix>
)

/**
 * Persists the background policy the user chose in the policy page, keyed by package name.
 * Only non-default policies are kept, so removing a restriction forgets the entry again.
 */
class PolicyIntentStore private constructor(context: Context) {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getAll(): Map<String, DesiredPolicy> = read()

    @Synchronized
    fun update(packageName: String, transform: (DesiredPolicy) -> DesiredPolicy) {
        val current = read().toMutableMap()
        val next = transform(current[packageName] ?: DesiredPolicy())
        if (next.isEmpty) current.remove(packageName) else current[packageName] = next
        write(current)
    }

    /** Drops entries for packages that are no longer installed. */
    @Synchronized
    fun retainAll(installed: Set<String>) {
        val current = read()
        val pruned = current.filterKeys { it in installed }
        if (pruned.size != current.size) write(pruned)
    }

    private fun read(): Map<String, DesiredPolicy> {
        val raw = preferences.getString(KEY_POLICIES, null) ?: return emptyMap()
        return try {
            val array = JSONArray(raw)
            val result = LinkedHashMap<String, DesiredPolicy>()
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val packageName = obj.optString("packageName")
                if (packageName.isBlank()) continue
                val mode = runCatching {
                    BackgroundMode.valueOf(obj.optString("mode"))
                }.getOrDefault(BackgroundMode.DEFAULT)
                val policy = DesiredPolicy(
                    backgroundMode = mode,
                    restrictBackgroundData = obj.optBoolean("restrictBackgroundData")
                )
                if (!policy.isEmpty) result[packageName] = policy
            }
            result
        } catch (throwable: Throwable) {
            Log.w(TAG, "Failed to parse policy intent", throwable)
            emptyMap()
        }
    }

    private fun write(policies: Map<String, DesiredPolicy>) {
        val array = JSONArray()
        policies.forEach { (packageName, policy) ->
            array.put(JSONObject().apply {
                put("packageName", packageName)
                put("mode", policy.backgroundMode.name)
                put("restrictBackgroundData", policy.restrictBackgroundData)
            })
        }
        preferences.edit().putString(KEY_POLICIES, array.toString()).commit()
    }

    companion object {
        private const val TAG = "PolicyIntentStore"
        private const val PREFS_NAME = "policy_intent"
        private const val KEY_POLICIES = "policies"

        @Volatile
        private var instance: PolicyIntentStore? = null

        fun get(context: Context): PolicyIntentStore =
            instance ?: synchronized(this) {
                instance ?: PolicyIntentStore(context.applicationContext).also { instance = it }
            }
    }
}
