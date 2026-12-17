package com.appkiller.data

/** How much freedom the system gives an app to run in the background. */
enum class BackgroundMode {
    /** System default / Doze managed. */
    DEFAULT,

    /** app op `RUN_ANY_IN_BACKGROUND` = ignore. */
    RESTRICTED,

    /** Doze/deviceidle whitelist: never restricted by the system. */
    UNRESTRICTED
}

/**
 * The background policy the user explicitly applied to one package.
 *
 * The system can silently drop restrictions: launching an app moves it out of the `restricted`
 * standby bucket, and some ROMs recompute app-ops. Persisting the user's intent lets the app
 * detect that drift and re-apply the policy the next time it loads the policy list.
 */
data class DesiredPolicy(
    val backgroundMode: BackgroundMode = BackgroundMode.DEFAULT,
    val restrictBackgroundData: Boolean = false
) {
    /** Nothing to remember: the package is back to system defaults and unrestricted data. */
    val isEmpty: Boolean
        get() = backgroundMode == BackgroundMode.DEFAULT && !restrictBackgroundData

    /** True when a non-default background activity level must be re-applied. */
    fun modeDrifted(current: BackgroundMode): Boolean =
        backgroundMode != BackgroundMode.DEFAULT && current != backgroundMode

    /** True when background data should stay restricted but the system currently allows it. */
    fun dataDrifted(currentRestricted: Boolean): Boolean =
        restrictBackgroundData && !currentRestricted
}
