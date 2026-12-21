package com.lokal.music.nativeapp.core

import android.content.Context
import android.os.Build
import android.os.Process
import com.lokal.music.nativeapp.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Persistent crash + runtime diagnostic logger for Lokal Native Android.
 * Captures uncaught exceptions synchronously (with recent breadcrumbs) into
 * `filesDir/diagnostics/last_crash.txt` and rotates `lokal_runtime.log`.
 */
object LokalDiagnostics {
    private const val MAX_RING_LINES = 800
    private const val MAX_LOG_BYTES = 512 * 1024L
    private const val MAX_CRASH_BREADCRUMBS = 150
    private const val DIR_NAME = "diagnostics"
    private const val LOG_FILE = "lokal_runtime.log"
    private const val CRASH_FILE = "last_crash.txt"

    private val lock = Any()
    private val ringBuffer = ArrayDeque<String>(MAX_RING_LINES)
    @Volatile private var diagDir: File? = null
    @Volatile private var installed = false

    private val SECRET_QUERY_REGEX = Regex(
        """(?i)([?&](?:sp_dc|sapisid|authorization|x-api-key|api_key|apikey|cookie|token|access_token|sig|signature|n|pot|po_token)=)([^&#\s]*)"""
    )
    private val SECRET_HEADER_REGEX = Regex(
        """(?i)\b(sp_dc|sapisid|__secure-3psapisid|authorization|x-api-key|cookie|set-cookie|token|access_token|api_key)\s*[:=]\s*([^\s;,&"']+)"""
    )

    private fun utcTimestamp(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    fun fileTimestamp(): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        return fmt.format(Date())
    }

    private fun ensureDir(context: Context?): File? {
        diagDir?.let { if (it.exists() || it.mkdirs()) return it }
        val base = context?.applicationContext?.filesDir ?: return null
        val dir = File(base, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        diagDir = dir
        return dir
    }

    fun install(context: Context) {
        val appCtx = context.applicationContext
        val dir = ensureDir(appCtx)
        if (installed) return
        synchronized(lock) {
            if (installed) return
            installed = true
            val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    recordCrashSync(dir, thread, throwable)
                } catch (_: Throwable) {
                }
                prevHandler?.uncaughtException(thread, throwable)
            }
        }
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        info(
            "Startup",
            "Lokal Native ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
                "pkg=${appCtx.packageName} Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) " +
                "device=${Build.MANUFACTURER} ${Build.MODEL} abi=[$abis] prevCrash=${hasCrashReport(appCtx)}"
        )
    }

    private fun recordCrashSync(dir: File?, thread: Thread, throwable: Throwable) {
        if (dir == null) return
        if (!dir.exists()) dir.mkdirs()
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val breadcrumbs = synchronized(lock) {
            ringBuffer.takeLast(MAX_CRASH_BREADCRUMBS)
        }
        val body = buildString {
            appendLine("=== LOKAL NATIVE UNCAUGHT CRASH ===")
            appendLine("Timestamp (UTC): ${utcTimestamp()}")
            appendLine("App: Lokal Native ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine()
            appendLine("--- Exception & Cause Chain ---")
            appendLine(redact(sw.toString()))
            appendLine("--- Recent Breadcrumbs (${breadcrumbs.size}) ---")
            for (line in breadcrumbs) {
                appendLine(line)
            }
        }
        File(dir, CRASH_FILE).writeText(body)
        appendToLogFile(dir, "${utcTimestamp()} [FATAL/Crash] ${thread.name}: ${redact(throwable.toString())}")
    }

    fun redact(raw: String): String {
        val step1 = SECRET_QUERY_REGEX.replace(raw) { m -> "${m.groupValues[1]}<REDACTED>" }
        return SECRET_HEADER_REGEX.replace(step1) { m -> "${m.groupValues[1]}=<REDACTED>" }
    }

    fun redactUri(raw: String?): String {
        if (raw.isNullOrBlank()) return "<none>"
        return try {
            val qIdx = raw.indexOf('?')
            if (qIdx >= 0) {
                redact(raw.substring(0, qIdx) + "?<query>")
            } else {
                redact(raw)
            }
        } catch (_: Throwable) {
            "<invalid-uri>"
        }
    }

    fun info(tag: String, msg: String) = log("INFO", tag, msg, null)

    fun warn(tag: String, msg: String, throwable: Throwable? = null) = log("WARN", tag, msg, throwable)

    fun error(tag: String, msg: String, throwable: Throwable? = null) = log("ERROR", tag, msg, throwable)

    private fun log(level: String, tag: String, msg: String, throwable: Throwable?) {
        val safeMsg = redact(msg)
        val line = buildString {
            append("${utcTimestamp()} [$level/$tag] $safeMsg")
            if (throwable != null) {
                append(" | ${throwable.javaClass.simpleName}: ${redact(throwable.message.orEmpty())}")
            }
        }
        val dir = diagDir
        synchronized(lock) {
            if (ringBuffer.size >= MAX_RING_LINES) ringBuffer.removeFirst()
            ringBuffer.addLast(line)
            if (dir != null) {
                appendToLogFile(dir, line)
            }
        }
    }

    private fun appendToLogFile(dir: File, line: String) {
        try {
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, LOG_FILE)
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                val tail = file.readLines().takeLast(600).joinToString("\n", postfix = "\n")
                file.writeText(tail)
            }
            file.appendText(line + "\n")
        } catch (_: Throwable) {
        }
    }

    fun hasCrashReport(context: Context): Boolean {
        val dir = ensureDir(context) ?: return false
        val f = File(dir, CRASH_FILE)
        return f.exists() && f.length() > 0L
    }

    fun clearLogs(context: Context) {
        val dir = ensureDir(context)
        synchronized(lock) {
            ringBuffer.clear()
            if (dir != null) {
                try { File(dir, CRASH_FILE).delete() } catch (_: Throwable) {}
                try { File(dir, LOG_FILE).delete() } catch (_: Throwable) {}
            }
        }
    }

    private fun collectLogcat(): String {
        return try {
            val pid = Process.myPid().toString()
            val proc = ProcessBuilder("logcat", "-d", "-t", "800", "-v", "threadtime", "--pid=$pid")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor(3, TimeUnit.SECONDS)
            if (output.isBlank()) "(logcat returned empty output)" else redact(output)
        } catch (t: Throwable) {
            "(logcat unavailable: ${t.javaClass.simpleName}: ${t.message})"
        }
    }

    fun buildExportReport(context: Context, stateSummary: String? = null): String {
        val dir = ensureDir(context)
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)
        val rustVer = try {
            if (LokalCoreBridge.isNativeLoaded) LokalCoreBridge.nativeVersion() else "not-loaded"
        } catch (_: Throwable) {
            "error"
        }
        val crashText = try {
            val cf = dir?.let { File(it, CRASH_FILE) }
            if (cf != null && cf.exists() && cf.length() > 0L) redact(cf.readText())
            else "No uncaught crash recorded."
        } catch (t: Throwable) {
            "(failed to read crash file: ${t.message})"
        }
        val persistedLog = try {
            val lf = dir?.let { File(it, LOG_FILE) }
            if (lf != null && lf.exists() && lf.length() > 0L) redact(lf.readText())
            else ""
        } catch (_: Throwable) {
            ""
        }
        val memLines = synchronized(lock) { ringBuffer.toList() }

        return buildString {
            appendLine("=== LOKAL NATIVE DIAGNOSTIC REPORT ===")
            appendLine("Generated (UTC): ${utcTimestamp()}")
            appendLine("App: Lokal Native ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            appendLine("Package: ${context.packageName}")
            appendLine("Rust Core: $rustVer")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("OS: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Heap: ${usedMb}MB / ${maxMb}MB max")
            if (!stateSummary.isNullOrBlank()) {
                appendLine()
                appendLine("=== CURRENT STATE ===")
                appendLine(redact(stateSummary))
            }
            appendLine()
            appendLine("=== LAST CRASH REPORT ===")
            appendLine(crashText.trimEnd())
            appendLine()
            appendLine("=== PERSISTED RUNTIME LOG ===")
            if (persistedLog.isNotBlank()) {
                appendLine(persistedLog.trimEnd())
            } else if (memLines.isNotEmpty()) {
                memLines.forEach { appendLine(it) }
            } else {
                appendLine("(empty)")
            }
            appendLine()
            appendLine("=== LOGCAT (PID ${Process.myPid()}, last 800 lines) ===")
            appendLine(collectLogcat().trimEnd())
        }
    }
}
