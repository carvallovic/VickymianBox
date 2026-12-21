package com.vickymianbox.rommanager.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class UpdateManifest(
    val version: String = "",
    val releasedAt: String = "",
    val notes: String = "",
    val android: AndroidArtifact? = null
)

@Serializable
data class AndroidArtifact(
    val url: String = "",
    val filename: String = "",
    val versionCode: Int = 0,
    val sha256: String = "",
    val size: Long = 0L
)

data class UpdateCheckResult(
    val available: Boolean,
    val currentVersion: String,
    val latestVersion: String,
    val notes: String = "",
    val artifact: AndroidArtifact? = null
)

class UpdateRepository(
    private val manifestUrl: String = DEFAULT_UPDATE_MANIFEST_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun checkForUpdate(currentVersionName: String, currentVersionCode: Int): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val baseUrl = manifestUrl.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("URL de manifiesto de actualización inválida.")
            val requestUrl = baseUrl.newBuilder()
                .addQueryParameter("t", System.currentTimeMillis().toString())
                .build()
            val req = Request.Builder()
                .url(requestUrl)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "VickymianBox/$currentVersionName (Android)")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult(
                        available = false,
                        currentVersion = currentVersionName,
                        latestVersion = currentVersionName
                    )
                }
                if (!resp.isSuccessful) {
                    throw IOException("No se pudo consultar actualizaciones (HTTP ${resp.code}).")
                }
                val body = resp.body?.string().orEmpty()
                return@withContext evaluateManifest(
                    body = body,
                    expectedHost = baseUrl.host,
                    currentVersionName = currentVersionName,
                    currentVersionCode = currentVersionCode,
                    json = json
                )
            }
        }

    fun trustedHost(): String = manifestUrl.toHttpUrlOrNull()?.host.orEmpty()

    companion object {
        const val DEFAULT_UPDATE_MANIFEST_URL =
            "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/releases/vickymianbox/latest.json"
        private val SHA256_REGEX = Regex("^[a-f0-9]{64}$")

        fun compareSemver(a: String, b: String): Int {
            val pa = parseSemver(a) ?: return 0
            val pb = parseSemver(b) ?: return 0
            for (i in 0..2) {
                if (pa[i] != pb[i]) return if (pa[i] > pb[i]) 1 else -1
            }
            return 0
        }

        private fun parseSemver(value: String): IntArray? {
            val cleaned = value.trim().removePrefix("v").removePrefix("V").substringBefore("-")
            val parts = cleaned.split(".")
            if (parts.size !in 2..3) return null
            val nums = parts.map { it.toIntOrNull() ?: return null }
            return intArrayOf(nums.getOrElse(0) { 0 }, nums.getOrElse(1) { 0 }, nums.getOrElse(2) { 0 })
        }

        fun validateTrustedHttpsUrl(url: String, expectedHost: String) {
            val parsed = url.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("La URL de descarga de la actualización no es válida.")
            require(parsed.scheme == "https" && parsed.username.isEmpty() && parsed.password.isEmpty()) {
                "Solo se permiten actualizaciones por HTTPS seguro."
            }
            if (expectedHost.isNotBlank()) {
                require(parsed.host.equals(expectedHost, ignoreCase = true)) {
                    "El origen de actualización (${parsed.host}) no está autorizado."
                }
            }
        }

        internal fun evaluateManifest(
            body: String,
            expectedHost: String,
            currentVersionName: String,
            currentVersionCode: Int,
            json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
        ): UpdateCheckResult {
            val manifest = json.decodeFromString<UpdateManifest>(body)
            val remoteVersion = manifest.version.trim().removePrefix("v").removePrefix("V")
            if (parseSemver(remoteVersion) == null) {
                throw IllegalStateException("La versión del manifiesto no es válida.")
            }
            val artifact = manifest.android ?: return UpdateCheckResult(
                available = false,
                currentVersion = currentVersionName,
                latestVersion = remoteVersion,
                notes = manifest.notes
            )
            validateTrustedHttpsUrl(artifact.url, expectedHost)
            if (!SHA256_REGEX.matches(artifact.sha256.trim().lowercase())) {
                throw IllegalStateException("El manifiesto no incluye una firma SHA-256 válida.")
            }

            val isNewer = (artifact.versionCode > 0 && artifact.versionCode > currentVersionCode) ||
                compareSemver(remoteVersion, currentVersionName) > 0
            return UpdateCheckResult(
                available = isNewer,
                currentVersion = currentVersionName,
                latestVersion = remoteVersion,
                notes = manifest.notes.trim(),
                artifact = if (isNewer) artifact.copy(sha256 = artifact.sha256.trim().lowercase()) else null
            )
        }
    }
}
