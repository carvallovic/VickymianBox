package com.vickymianbox.rommanager.analytics

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class BugReport(
    val source: String,
    val platform: String = "android",
    val appVersion: String,
    val deviceManufacturer: String,
    val deviceModel: String,
    val console: String,
    val game: String,
    val core: String = "",
    val description: String
)

class BugReportClient(
    private val appVersion: String,
    private val manufacturer: String,
    private val model: String,
    private val isAnalyticsEnabled: () -> Boolean,
    private val endpoint: String = "https://vickymianbox-analytics.vickymianbox.workers.dev/v1/bugs",
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS).build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { encodeDefaults = true }

    internal fun buildReport(source: String, console: String, game: String, core: String, description: String): BugReport? {
        fun clean(value: String, max: Int) = value.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").trim().take(max)
        if (source !in setOf("manual", "automatic")) return null
        val consoleValue = clean(console, 64)
        val gameValue = clean(game, 120)
        val descriptionValue = clean(description, 2000)
        if (consoleValue.isEmpty() || gameValue.isEmpty() || descriptionValue.isEmpty()) return null
        return BugReport(
            source = source,
            appVersion = clean(appVersion, 24).ifEmpty { "No disponible" },
            deviceManufacturer = clean(manufacturer, 64).ifEmpty { "No disponible" },
            deviceModel = clean(model, 64).ifEmpty { "No disponible" },
            console = consoleValue,
            game = gameValue,
            core = clean(core, 80),
            description = descriptionValue
        )
    }

    suspend fun sendManual(console: String, game: String, description: String): Boolean {
        val report = buildReport("manual", console, game, "", description) ?: return false
        return withContext(Dispatchers.IO) { send(report) }
    }

    fun reportAutomatic(console: String, game: String, core: String, description: String) {
        if (!isAnalyticsEnabled()) return
        val report = buildReport("automatic", console.ifBlank { "No disponible" },
            game.ifBlank { "No disponible" }, core, description) ?: return
        scope.launch {
            if (isAnalyticsEnabled() && !send(report)) Log.w(TAG, "No se pudo enviar el reporte automático")
        }
    }

    fun saveUncaughtException(directory: File, console: String, game: String, core: String, error: Throwable) {
        if (!isAnalyticsEnabled()) return
        val exceptionType = error.javaClass.name.replace(Regex("[^A-Za-z0-9_.$]"), "").take(160)
        val frame = error.stackTrace.firstOrNull { it.className.startsWith("com.vickymianbox.") }
        val location = frame?.let {
            "${it.className}.${it.methodName}:${it.lineNumber}".replace(Regex("[^A-Za-z0-9_.$:-]"), "").take(220)
        }.orEmpty()
        val report = buildReport("automatic", console.ifBlank { "No disponible" },
            game.ifBlank { "No disponible" }, core,
            "Cierre inesperado de la aplicación: $exceptionType ${location}".trim()) ?: return
        try {
            if (!directory.exists() && !directory.mkdirs()) throw IOException("No se pudo crear el directorio")
            File(directory, "${UUID.randomUUID()}.json").writeText(json.encodeToString(report), Charsets.UTF_8)
        } catch (e: IOException) {
            Log.e(TAG, "No se pudo guardar el reporte del cierre", e)
        }
    }

    fun retrySavedCrashes(directory: File) {
        scope.launch {
            val files = directory.listFiles { file -> file.isFile && file.extension == "json" }.orEmpty()
            for (file in files) {
                if (!isAnalyticsEnabled()) {
                    if (!file.delete()) Log.w(TAG, "No se pudo borrar un reporte pendiente")
                    continue
                }
                val report = try {
                    json.decodeFromString<BugReport>(file.readText(Charsets.UTF_8))
                } catch (e: IOException) {
                    Log.e(TAG, "No se pudo leer un reporte pendiente", e)
                    continue
                } catch (e: SerializationException) {
                    Log.e(TAG, "No se pudo leer un reporte pendiente", e)
                    continue
                }
                if (send(report) && !file.delete()) Log.w(TAG, "No se pudo borrar un reporte enviado")
            }
        }
    }

    internal fun send(report: BugReport): Boolean {
        if (!endpoint.startsWith("https://")) {
            Log.e(TAG, "El endpoint de reportes debe usar HTTPS")
            return false
        }
        return try {
            val request = Request.Builder().url(endpoint)
                .post(json.encodeToString(report).toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) Log.w(TAG, "Servidor rechazó reporte: HTTP ${response.code}")
                response.isSuccessful
            }
        } catch (e: IOException) {
            Log.w(TAG, "Error enviando reporte", e)
            false
        }
    }

    companion object {
        private const val TAG = "BugReportClient"
    }
}
