package com.aruncharak.gamestream

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogManager {

    private const val LOG_FILE_NAME = "crash_logs.txt"
    private const val MAX_LOG_SIZE_BYTES = 100 * 1024 // 100 KB cap
    private var isInstalled = false

    fun install(context: Context) {
        if (isInstalled) return
        isInstalled = true

        val appContext = context.applicationContext
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                saveCrash(appContext, thread.name, throwable)
            } catch (_: Exception) {
            } finally {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun saveCrash(context: Context, threadName: String, throwable: Throwable) {
        val logFile = File(context.filesDir, LOG_FILE_NAME)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val appVersion = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))

        val entry = buildString {
            appendLine("========================================")
            appendLine("Time: $timestamp")
            appendLine("App Version: $appVersion")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: $threadName")
            appendLine("----------------------------------------")
            appendLine(sw.toString())
        }

        if (logFile.exists() && logFile.length() > MAX_LOG_SIZE_BYTES) {
            logFile.writeText(entry)
        } else {
            logFile.appendText(entry)
        }
    }

    fun readLogs(context: Context): String {
        val logFile = File(context.filesDir, LOG_FILE_NAME)
        return if (logFile.exists()) {
            logFile.readText().ifBlank { "No crash logs recorded." }
        } else {
            "No crash logs recorded."
        }
    }

    fun clearLogs(context: Context) {
        val logFile = File(context.filesDir, LOG_FILE_NAME)
        if (logFile.exists()) {
            logFile.delete()
        }
    }
}