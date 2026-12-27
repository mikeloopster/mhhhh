package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Debug
import android.provider.Settings
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * Operator account allowed to view and edit managed Vendor Path Daraja keys.
 * This constant controls UI visibility only; actual authorization is strictly
 * enforced on the backend and in Firestore security rules with email_verified.
 */
const val ADMIN_EMAIL = "evansonmarechu@gmail.com"

fun isVerifiedAdmin(email: String, isEmailVerified: Boolean): Boolean {
    return isEmailVerified && email.trim().equals(ADMIN_EMAIL, ignoreCase = true)
}

data class IntegrityReport(
    val isBlocked: Boolean,
    val criticalFindings: List<String>,
    val warnings: List<String>,
    val checkedAtMillis: Long
)

data class ThreatCleanupResult(
    val report: IntegrityReport,
    val clearedCacheFiles: Int,
    val unresolvedExternalThreats: Boolean
)

object SecurityGuard {
    private val secureRandom = SecureRandom()
    private const val CAPTCHA_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val PREFS_NAME = "xmarkets_integrity_prefs"
    private const val KEY_NOTICE_ACCEPTED = "integrity_notice_accepted_v1"
    private const val KEY_EXIT_LOCK_ACTIVE = "integrity_exit_lock_active_v1"
    private const val KEY_LAST_LOCK_REASONS = "integrity_last_lock_reasons_v1"
    private const val MAX_MAPS_LINES = 4_096
    private const val FRIDA_PROBE_TIMEOUT_MS = 120
    const val CONTINUOUS_SCAN_INTERVAL_MS = 4_000L

    private val ROOT_INDICATOR_PATHS = listOf(
        "/system/app/Superuser.apk",
        "/sbin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/system/sd/xbin/su",
        "/su/bin/su",
        "/sbin/.magisk",
        "/data/adb/magisk"
    )

    private val HOOK_INDICATOR_PATHS = listOf(
        "/data/local/tmp/frida-server",
        "/data/local/tmp/re.frida.server"
    )

    private val HOOK_CLASSES = listOf(
        "de.robv.android.xposed.XposedBridge",
        "de.robv.android.xposed.XposedHelpers"
    )

    // Unambiguous hooking/injection markers scanned strictly inside THIS app's own /proc/self/maps.
    private val SELF_MAP_THREAT_MARKERS = listOf(
        "frida-agent",
        "frida-gadget",
        "frida-server",
        "re.frida",
        "gum-js-loop",
        "linjector",
        "xposedbridge",
        "lsposed",
        "edxposed",
        "libsubstrate",
        "cynject",
        "libzygisk",
        "zygisk_gadget",
        "libshadowhook",
        "libpine"
    )

    private val FRIDA_DEFAULT_PORTS = listOf(27042, 27043)

    fun hasAcceptedIntegrityNotice(context: Context): Boolean {
        return runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_NOTICE_ACCEPTED, false)
        }.getOrDefault(false)
    }

    fun markIntegrityNoticeAccepted(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOTICE_ACCEPTED, true)
                .apply()
        }
    }

    fun isExitLockActive(context: Context): Boolean {
        return runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_EXIT_LOCK_ACTIVE, false)
        }.getOrDefault(false)
    }

    fun setExitLockActive(context: Context, locked: Boolean, reasons: List<String> = emptyList()) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putBoolean(KEY_EXIT_LOCK_ACTIVE, locked)
                if (locked && reasons.isNotEmpty()) {
                    putStringSet(KEY_LAST_LOCK_REASONS, reasons.toSet())
                } else if (!locked) {
                    remove(KEY_LAST_LOCK_REASONS)
                }
            }.apply()
        }
    }

    fun getLastLockReasons(context: Context): List<String> {
        return runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_LAST_LOCK_REASONS, emptySet())
                ?.toList()
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * Option A: Cleans up temporary files inside THIS app's own sandbox cache and drops
     * transient in-app buffers, then re-scans runtime integrity.
     *
     * Note: Android's OS sandbox strictly forbids non-root apps from terminating other
     * apps, root daemons, or external debuggers. If a threat remains active after cleanup,
     * [ThreatCleanupResult.unresolvedExternalThreats] is true so the UI can inform the user
     * honestly instead of faking process termination.
     */
    suspend fun attemptCloseThreatsAndRescan(context: Context): ThreatCleanupResult =
        withContext(Dispatchers.IO) {
            val cleared = clearAppTempCache(context.cacheDir)
            System.gc()
            val report = runIntegrityScan(context)
            if (!report.isBlocked) {
                setExitLockActive(context, locked = false)
            } else {
                setExitLockActive(context, locked = true, reasons = report.criticalFindings)
            }
            ThreatCleanupResult(
                report = report,
                clearedCacheFiles = cleared,
                unresolvedExternalThreats = report.isBlocked
            )
        }

    private fun clearAppTempCache(dir: File?): Int {
        if (dir == null || !dir.exists()) return 0
        var deletedCount = 0
        runCatching {
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    deletedCount += clearAppTempCache(child)
                    if (child.delete()) deletedCount++
                } else if (child.delete()) {
                    deletedCount++
                }
            }
        }
        return deletedCount
    }

    fun isDeveloperOptionsEnabled(context: Context): Boolean {
        return runCatching {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                0
            ) == 1
        }.getOrDefault(false)
    }

    /**
     * Checks runtime environment for tampering indicators on release builds.
     * Skipped in DEBUG builds so local testing and preview emulators are not falsely locked out.
     *
     * Note: Build.TAGS containing "test-keys" is intentionally NOT a hard lock here because
     * many legitimate budget Android TV ROMs (e.g., Vitron Android 11 TV) ship with test-keys.
     */
    fun detectTamperReasons(): List<String> {
        if (BuildConfig.DEBUG) return emptyList()
        val reasons = mutableListOf<String>()
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            reasons.add("Active debugger attached.")
        }
        if (ROOT_INDICATOR_PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            reasons.add("Root access indicators detected.")
        }
        val hasHookBinary = HOOK_INDICATOR_PATHS.any {
            runCatching { File(it).exists() }.getOrDefault(false)
        }
        val hasHookClass = HOOK_CLASSES.any { className ->
            runCatching { Class.forName(className, false, ClassLoader.getSystemClassLoader()) }.isSuccess
        }
        if (hasHookBinary || hasHookClass || detectSelfMemoryHooking()) {
            reasons.add("Runtime instrumentation or hooking code detected in app memory.")
        }
        if (detectTracerPid()) {
            reasons.add("Unauthorized process tracer attached to this app.")
        }
        return reasons
    }

    /**
     * Zero-permission integrity scan of THIS app's own memory mappings, tracer state,
     * build tamper flags, hooking libraries, and local instrumentation ports.
     * Respects Android 11+ & Google Play policies (never requests broad storage or package access).
     */
    suspend fun runIntegrityScan(context: Context): IntegrityReport = withContext(Dispatchers.IO) {
        val critical = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // 1. Always scan this app's own process memory for active hooking frameworks.
        if (detectSelfMemoryHooking()) {
            critical.add("Injected hooking code detected inside app memory.")
        }
        if (HOOK_CLASSES.any { name ->
                runCatching { Class.forName(name, false, ClassLoader.getSystemClassLoader()) }.isSuccess
            }
        ) {
            critical.add("Runtime hooking bridge detected (Xposed/LSPosed).")
        }
        if (isFridaPortOpen()) {
            critical.add("Active instrumentation server detected on local port.")
        }

        // 2. Release-only checks (skipped in debug builds so dev/preview emulators still run).
        if (!BuildConfig.DEBUG) {
            if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
                critical.add("Active debugger attached to XMARKETS.")
            }
            if (detectTracerPid()) {
                critical.add("External process tracer attached to XMARKETS.")
            }
            val isDebuggableFlagSet = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (isDebuggableFlagSet) {
                critical.add("Modified/debuggable release package detected.")
            }
            if (HOOK_INDICATOR_PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
                critical.add("Hooking binary found on device.")
            }
            if (ROOT_INDICATOR_PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
                critical.add("Rooted device environment detected.")
            }
        }

        // 3. Advisory-only ROM check (never bricks legitimate budget Android TV ROMs like Vitron).
        if (Build.TAGS?.contains("test-keys", ignoreCase = true) == true) {
            warnings.add("Custom or test-signed system firmware detected (common on some Android TVs).")
        }

        IntegrityReport(
            isBlocked = critical.isNotEmpty(),
            criticalFindings = critical.distinct(),
            warnings = warnings.distinct(),
            checkedAtMillis = System.currentTimeMillis()
        )
    }

    private fun detectSelfMemoryHooking(): Boolean {
        return runCatching {
            val mapsFile = File("/proc/self/maps")
            if (!mapsFile.exists() || !mapsFile.canRead()) return@runCatching false
            BufferedReader(FileReader(mapsFile)).use { reader ->
                var lines = 0
                while (lines < MAX_MAPS_LINES) {
                    val line = reader.readLine() ?: break
                    lines++
                    val lower = line.lowercase()
                    if (SELF_MAP_THREAT_MARKERS.any { marker -> lower.contains(marker) }) {
                        return@runCatching true
                    }
                }
            }
            false
        }.getOrDefault(false)
    }

    private fun detectTracerPid(): Boolean {
        return runCatching {
            val statusFile = File("/proc/self/status")
            if (!statusFile.exists() || !statusFile.canRead()) return@runCatching false
            BufferedReader(FileReader(statusFile)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val current = line ?: continue
                    if (current.startsWith("TracerPid:")) {
                        val pid = current.substringAfter(":").trim().toIntOrNull() ?: 0
                        return@runCatching pid > 0
                    }
                }
            }
            false
        }.getOrDefault(false)
    }

    private fun isFridaPortOpen(): Boolean {
        return FRIDA_DEFAULT_PORTS.any { port ->
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), FRIDA_PROBE_TIMEOUT_MS)
                    true
                }
            }.getOrDefault(false)
        }
    }

    fun generateCaptchaCode(length: Int = 5): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(CAPTCHA_ALPHABET[secureRandom.nextInt(CAPTCHA_ALPHABET.length)])
        }
        return sb.toString()
    }
}
