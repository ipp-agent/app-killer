package com.appkiller.data

import androidx.compose.ui.graphics.ImageBitmap

/**
 * An installed app together with its two independent background policies.
 *
 * [backgroundRestricted] is true when the app op `RUN_ANY_IN_BACKGROUND` is set to `ignore`;
 * [backgroundDataRestricted] is true when the app's UID is in the system's
 * `restrict-background-blacklist` (background mobile data only).
 */
data class ManagedApp(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    val icon: ImageBitmap?,
    val backgroundRestricted: Boolean,
    val backgroundDataRestricted: Boolean
)
