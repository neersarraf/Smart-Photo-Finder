package com.example.presentation.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
    private val dateTimeFormatter = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
    private val shortDateFormatter = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDateTime(millis: Long): String {
        if (millis <= 0L) return "Unknown date"
        return dateTimeFormatter.format(Date(millis))
    }

    fun formatShortDate(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        return shortDateFormatter.format(Date(millis))
    }

    fun formatResolution(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "Unknown"
        val mp = (width.toLong() * height.toLong()) / 1_000_000.0
        return if (mp >= 1.0) {
            String.format(Locale.US, "%d × %d (%.1f MP)", width, height, mp)
        } else {
            "$width × $height"
        }
    }

    fun formatCoordinates(lat: Double?, lng: Double?): String {
        if (lat == null || lng == null) return "No GPS data"
        val latDir = if (lat >= 0) "N" else "S"
        val lngDir = if (lng >= 0) "E" else "W"
        return String.format(Locale.US, "%.4f° %s, %.4f° %s", kotlin.math.abs(lat), latDir, kotlin.math.abs(lng), lngDir)
    }
}
