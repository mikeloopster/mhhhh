package com.example.security

import android.content.Context
import android.os.SystemClock

private const val PREFS_NAME = "xmarkets_screen_time"

/**
 * Tracks foreground in-app session duration strictly for XMARKETS without requesting
 * Android Usage Access (PACKAGE_USAGE_STATS) permissions.
 */
class ScreenTimeTracker(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var activeUserId: String = ""
    private var sessionStartElapsedMs: Long = 0L

    fun onForeground(userId: String) {
        if (userId.isBlank()) return
        if (sessionStartElapsedMs > 0L && activeUserId == userId) return
        flushCurrentSession()
        activeUserId = userId
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
    }

    fun onBackground() {
        flushCurrentSession()
    }

    fun getTotalMinutes(userId: String): Int {
        if (userId.isBlank()) return 0
        val storedMs = prefs.getLong(keyFor(userId), 0L)
        val liveMs = if (activeUserId == userId && sessionStartElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - sessionStartElapsedMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return ((storedMs + liveMs) / 60_000L).toInt().coerceAtLeast(0)
    }

    fun getFormattedDuration(userId: String): String {
        val totalMinutes = getTotalMinutes(userId)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            totalMinutes == 0 -> "< 1m"
            else -> "${minutes}m"
        }
    }

    private fun flushCurrentSession() {
        if (activeUserId.isNotBlank() && sessionStartElapsedMs > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - sessionStartElapsedMs).coerceAtLeast(0L)
            val prev = prefs.getLong(keyFor(activeUserId), 0L)
            prefs.edit().putLong(keyFor(activeUserId), prev + elapsed).apply()
        }
        sessionStartElapsedMs = 0L
    }

    private fun keyFor(userId: String): String = "fg_ms_$userId"
}
