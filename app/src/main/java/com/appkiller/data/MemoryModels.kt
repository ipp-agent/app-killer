package com.appkiller.data

import androidx.compose.ui.graphics.ImageBitmap

data class SystemMemory(
    val totalBytes: Long,
    val availableBytes: Long,
    val freeBytes: Long,
    val cacheBytes: Long,
    val swapTotalBytes: Long,
    val swapUsedBytes: Long,
    val thresholdBytes: Long,
    val detailed: Boolean
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else (usedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    val swapFraction: Float
        get() = if (swapTotalBytes <= 0L) 0f
        else (swapUsedBytes.toFloat() / swapTotalBytes).coerceIn(0f, 1f)
}

/** One point of the in-memory memory-usage trend chart. */
data class MemorySample(
    val timestamp: Long,
    val usedBytes: Long,
    val availableBytes: Long
)

/** A running package's aggregated proportional memory (PSS) across its processes. */
data class AppMemory(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val icon: ImageBitmap?,
    val pssBytes: Long,
    val processCount: Int
)

/** Aggregated proportional memory of one package before labels / icons are resolved. */
data class PackageMemory(
    val pssBytes: Long,
    val processCount: Int
)
