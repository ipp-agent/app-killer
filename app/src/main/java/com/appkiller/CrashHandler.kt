package com.appkiller

import android.content.Context
import android.util.Log

/**
 * Saves the last uncaught exception so the next launch can show it as selectable text.
 * This is intentionally tiny: it only writes SharedPreferences and never swallows the crash.
 */
object CrashHandler {

    private const val TAG = "CrashHandler"
    private const val PREFS_NAME = "crash_reports"
    private const val KEY_LAST = "last_crash"
    private const val MAX_LENGTH = 12_000

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception in ${thread.name}", throwable)
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST, format(throwable))
                    .commit()
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Returns the last crash report (and clears it), or null when the previous run was clean. */
    fun consume(context: Context): String? {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val report = preferences.getString(KEY_LAST, null) ?: return null
        preferences.edit().remove(KEY_LAST).commit()
        return report
    }

    private fun format(throwable: Throwable): String =
        buildString {
            append(throwable.toString()).append('\n')
            append(throwable.stackTraceToString())
        }.take(MAX_LENGTH)
}
