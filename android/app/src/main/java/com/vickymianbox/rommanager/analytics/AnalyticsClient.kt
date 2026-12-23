package com.vickymianbox.rommanager.analytics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
data class AnalyticsEventPayload(
    val event: String,
    val platform: String = "android",
    val appVersion: String,
    val consoleId: String = "",
    val gameName: String = "",
    val core: String = "",
    val detail: String = "",
    val durationSec: Int = 0,
    val sessionToken: String = "",
    val deviceManufacturer: String = "",
    val deviceModel: String = ""
)

/**
 * Cliente de telemetría con datos minimizados (compatible con Google Play Protect):
 * - Cero SDKs de terceros y cero permisos nuevos (solo HTTPS con OkHttp).
 * - Cero PII: nunca lee ANDROID_ID, IMEI, MAC, cuentas ni datos personales.
 * - Usa un token de sesión efímero en memoria que se descarta al cerrar la app.
 * - Envío fire-and-forget en segundo plano; si no hay conexión o el usuario lo desactiva en Ajustes, no envía nada.
 */
class AnalyticsClient(
    private val appVersion: String,
    private val isEnabledProvider: () -> Boolean,
    private val deviceManufacturer: String = "",
    private val deviceModel: String = "",
    private val endpointUrl: String = DEFAULT_ENDPOINT_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val sessionToken: String = UUID.randomUUID().toString().replace("-", "").take(12)
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun track(
        event: String,
        consoleId: String = "",
        gameName: String = "",
        core: String = "",
        detail: String = "",
        durationSec: Int = 0
    ) {
        if (!isEnabledProvider()) return
        val payload = buildSanitizedPayload(
            event = event,
            consoleId = consoleId,
            gameName = gameName,
            core = core,
            detail = detail,
            durationSec = durationSec
        ) ?: return

        scope.launch {
            sendBlocking(payload)
        }
    }

    internal fun buildSanitizedPayload(
        event: String,
        consoleId: String = "",
        gameName: String = "",
        core: String = "",
        detail: String = "",
        durationSec: Int = 0
    ): AnalyticsEventPayload? {
        val cleanEvent = event.trim()
        if (cleanEvent !in ALLOWED_EVENTS) return null
        return AnalyticsEventPayload(
            event = cleanEvent,
            platform = "android",
            appVersion = appVersion.trim().take(24).ifEmpty { "0.0.0" },
            consoleId = consoleId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "").take(32),
            gameName = gameName.replace(Regex("[\\u0000-\\u001F]"), " ").trim().take(120),
            core = core.trim().lowercase().replace(Regex("[^a-z0-9_.-]"), "").take(48),
            detail = detail.replace(Regex("[\\u0000-\\u001F]"), " ").trim().take(80),
            durationSec = durationSec.coerceIn(0, 86400),
            sessionToken = sessionToken,
            deviceManufacturer = if (cleanEvent == EVENT_APP_OPEN) cleanDeviceField(deviceManufacturer) else "",
            deviceModel = if (cleanEvent == EVENT_APP_OPEN) cleanDeviceField(deviceModel) else ""
        )
    }

    internal fun sendBlocking(payload: AnalyticsEventPayload): Boolean {
        if (!endpointUrl.startsWith("https://")) return false
        return runCatching {
            val body = json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(endpointUrl)
                .post(body)
                .header("Accept", "application/json")
                .header("User-Agent", "VickymianBox/$appVersion (Android)")
                .build()
            httpClient.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    companion object {
        private fun cleanDeviceField(value: String): String =
            value.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").trim().take(64)

        const val DEFAULT_ENDPOINT_URL = "https://vickymianbox-analytics.vickymianbox.workers.dev/v1/events"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        const val EVENT_APP_OPEN = "app_open"
        const val EVENT_CONSOLE_OPEN = "console_open"
        const val EVENT_DOWNLOAD_START = "download_start"
        const val EVENT_DOWNLOAD_COMPLETE = "download_complete"
        const val EVENT_DOWNLOAD_FAIL = "download_fail"
        const val EVENT_GAME_PLAY_START = "game_play_start"
        const val EVENT_GAME_PLAY_END = "game_play_end"
        const val EVENT_CORE_SWITCH = "core_switch"
        const val EVENT_FEATURE_USED = "feature_used"

        val ALLOWED_EVENTS = setOf(
            EVENT_APP_OPEN,
            EVENT_CONSOLE_OPEN,
            EVENT_DOWNLOAD_START,
            EVENT_DOWNLOAD_COMPLETE,
            EVENT_DOWNLOAD_FAIL,
            EVENT_GAME_PLAY_START,
            EVENT_GAME_PLAY_END,
            EVENT_CORE_SWITCH,
            EVENT_FEATURE_USED
        )
    }
}
