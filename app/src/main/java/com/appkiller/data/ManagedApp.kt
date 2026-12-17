package com.appkiller.data

import androidx.compose.ui.graphics.ImageBitmap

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
