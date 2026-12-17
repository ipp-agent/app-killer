package com.appkiller.data

import androidx.compose.ui.graphics.ImageBitmap

data class RunningApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val processCount: Int,
    val icon: ImageBitmap?,
    val memoryBytes: Long = 0L
)
