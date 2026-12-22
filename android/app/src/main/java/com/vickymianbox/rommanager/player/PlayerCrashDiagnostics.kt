package com.vickymianbox.rommanager.player

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Recolecta diagnósticos de cierre inesperado del proceso aislado `:player`
 * usando `ActivityManager.getHistoricalProcessExitReasons` (Android 11+, sin permisos extra)
 * junto con los hitos escritos por `PlayerActivity`.
 */
object PlayerCrashDiagnostics {
    const val LAST_SESSION_LOG = "last_player_session.log"
    const val LAST_CRASH_LOG = "last_player_crash.txt"

    fun resetSessionLogs(logsDir: File) {
        runCatching {
            logsDir.mkdirs()
            File(logsDir, LAST_SESSION_LOG).writeText("", Charsets.UTF_8)
            File(logsDir, LAST_CRASH_LOG).delete()
        }
    }

    fun appendMilestone(logsDir: File, line: String) {
        runCatching {
            logsDir.mkdirs()
            File(logsDir, LAST_SESSION_LOG).appendText("$line\n", Charsets.UTF_8)
        }
    }

    fun writeUncaughtException(logsDir: File, throwable: Throwable) {
        runCatching {
            logsDir.mkdirs()
            File(logsDir, LAST_CRASH_LOG).writeText(throwable.stackTraceToString(), Charsets.UTF_8)
        }
    }

    fun collectCrashReport(
        context: Context,
        logsDir: File,
        consoleId: String,
        coreLibrary: String,
        romName: String,
        launchTimeMs: Long
    ): String {
        val sb = StringBuilder()
        sb.appendLine("VickymianBox · Diagnóstico de emulador")
        sb.appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
        sb.appendLine("Consola: $consoleId | Core: $coreLibrary")
        sb.appendLine("ROM: $romName")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val exits = am?.getHistoricalProcessExitReasons(context.packageName, 0, 10).orEmpty()
                val match = exits.firstOrNull { info ->
                    info.processName.endsWith(":player") && info.timestamp >= (launchTimeMs - 5_000L)
                } ?: exits.firstOrNull { it.processName.endsWith(":player") }

                if (match != null) {
                    sb.appendLine("Motivo salida: ${formatReason(match.reason)} (${formatSignal(match.reason, match.status)})")
                    if (!match.description.isNullOrBlank()) {
                        sb.appendLine("Descripción: ${match.description}")
                    }
                    if (match.rss > 0L || match.pss > 0L) {
                        sb.appendLine("Memoria proceso: PSS=${match.pss / 1024} MB · RSS=${match.rss / 1024} MB")
                    }
                    val traceText = runCatching {
                        match.traceInputStream?.use { stream ->
                            val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                            val buf = CharArray(64 * 1024)
                            val read = reader.read(buf)
                            if (read > 0) String(buf, 0, read) else ""
                        }.orEmpty()
                    }.getOrDefault("")

                    val highlights = extractTombstoneHighlights(traceText)
                    if (highlights.isNotEmpty()) {
                        sb.appendLine()
                        sb.appendLine("--- Traza nativa ---")
                        highlights.forEach { sb.appendLine(it) }
                    }
                } else {
                    sb.appendLine("Motivo salida: sin registro de proceso :player")
                }
            }.onFailure { err ->
                sb.appendLine("Error consultando ApplicationExitInfo: ${err.message}")
            }
        }

        val crashFile = File(logsDir, LAST_CRASH_LOG)
        if (crashFile.exists() && crashFile.length() > 0L) {
            val content = runCatching { crashFile.readText(Charsets.UTF_8).take(1500) }.getOrDefault("")
            if (content.isNotBlank()) {
                sb.appendLine()
                sb.appendLine("--- Excepción JVM ---")
                sb.appendLine(content.trim())
            }
        }

        val sessionFile = File(logsDir, LAST_SESSION_LOG)
        if (sessionFile.exists() && sessionFile.length() > 0L) {
            val lines = runCatching { sessionFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            if (lines.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("--- Últimos pasos del reproductor ---")
                lines.takeLast(14).forEach { sb.appendLine(it) }
            }
        }

        return sb.toString().trim()
    }

    internal fun extractTombstoneHighlights(rawTrace: String): List<String> {
        if (rawTrace.isBlank()) return emptyList()
        val lines = rawTrace.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val result = mutableListOf<String>()
        var backtraceCount = 0

        for (line in lines) {
            when {
                line.startsWith("signal ", ignoreCase = true) ||
                    line.startsWith("Abort message:", ignoreCase = true) ||
                    line.startsWith("Cause:", ignoreCase = true) ||
                    line.startsWith("ABI:", ignoreCase = true) ||
                    line.startsWith("fault addr", ignoreCase = true) -> {
                    if (result.size < 20) result.add(line)
                }
                line.startsWith("#") && line.contains(" pc ") -> {
                    if (backtraceCount < 12) {
                        result.add(line)
                        backtraceCount++
                    }
                }
            }
        }

        if (result.isEmpty()) {
            return lines.take(12)
        }
        return result
    }

    private fun formatReason(reason: Int): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "code=$reason"
        return when (reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE (código C/C++)"
            ApplicationExitInfo.REASON_CRASH -> "CRASH (excepción JVM)"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY (sin RAM)"
            ApplicationExitInfo.REASON_ANR -> "ANR (bloqueo)"
            ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
            ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
            else -> "REASON_$reason"
        }
    }

    private fun formatSignal(reason: Int, status: Int): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            (reason == ApplicationExitInfo.REASON_CRASH_NATIVE || reason == ApplicationExitInfo.REASON_SIGNALED)
        ) {
            val sigName = when (status) {
                4 -> "SIGILL"
                6 -> "SIGABRT"
                7 -> "SIGBUS"
                8 -> "SIGFPE"
                9 -> "SIGKILL"
                11 -> "SIGSEGV"
                else -> "sig=$status"
            }
            return "$sigName ($status)"
        }
        return "status=$status"
    }
}
