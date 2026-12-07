package com.appkiller.data

import androidx.compose.ui.graphics.ImageBitmap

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
 * An installed app together with its two independent background policies.
 *
 * [backgroundDataRestricted] is true when the app's UID is in the system's
 * `restrict-background-blacklist` (background mobile data only).
 */
data class ManagedApp(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    val icon: ImageBitmap?,
    val backgroundMode: BackgroundMode,
    val backgroundDataRestricted: Boolean
)
