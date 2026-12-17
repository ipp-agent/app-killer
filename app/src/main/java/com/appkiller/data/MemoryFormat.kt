package com.appkiller.data

import java.util.Locale

/** Formats a byte count as "1.24 GB" / "150 MB" / "3.45 MB" for display. */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        mb >= 1024.0 -> String.format(Locale.US, "%.2f GB", mb / 1024.0)
        mb >= 100.0 -> String.format(Locale.US, "%.0f MB", mb)
        mb >= 10.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.2f MB", mb)
    }
}
