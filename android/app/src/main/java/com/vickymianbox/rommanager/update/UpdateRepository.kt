package com.vickymianbox.rommanager.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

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
    context: Context,
    private val manifestUrl: String = DEFAULT_UPDATE_MANIFEST_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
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

    suspend fun downloadAndVerifyApk(
        artifact: AndroidArtifact,
        version: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val expectedHost = manifestUrl.toHttpUrlOrNull()?.host.orEmpty()
        validateTrustedHttpsUrl(artifact.url, expectedHost)
        require(SHA256_REGEX.matches(artifact.sha256.lowercase())) {
            "El manifiesto no incluye una firma SHA-256 válida para el APK."
        }

        updatesDir.mkdirs()
        // Limpiar APKs antiguos en caché antes de bajar el nuevo
        updatesDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }

        val cleanVersion = version.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetFile = File(updatesDir, "VickymianBox-$cleanVersion.apk")
        val tempFile = File(updatesDir, "VickymianBox-$cleanVersion.apk.tmp")

        val req = Request.Builder()
            .url(artifact.url)
            .header("Accept", "application/vnd.android.package-archive,*/*")
            .header("User-Agent", "VickymianBox-Updater/1.0 (Android)")
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("No se pudo descargar la actualización (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IOException("El servidor devolvió un APK vacío.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: artifact.size
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmitMs = 0L

                FileOutputStream(tempFile).use { fos ->
                    val buffer = ByteArray(128 * 1024)
                    val stream = body.byteStream()
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = stream.read(buffer)
                        if (read == -1) break
                        fos.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 150L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            val pct = if (totalBytes > 0L) ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
                            onProgress(downloaded, totalBytes, pct)
                        }
                    }
                    fos.fd.sync()
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(artifact.sha256, ignoreCase = true)) {
                    throw IOException("La verificación SHA-256 del APK falló. Actualización descartada por seguridad.")
                }

                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(downloaded, downloaded, 100)
                targetFile
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    companion object {
        const val DEFAULT_UPDATE_MANIFEST_URL =
            "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/releases/latest.json"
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
