package com.vickymianbox.rommanager.emulator

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class BiosManifestItem(
    val consoleId: String = "",
    val storageFolder: String = "",
    val filename: String = "",
    val required: Boolean = false,
    val description: String = "",
    val md5: String = "",
    val sha256: String = "",
    val size: Long = 0L,
    val url: String = ""
)

@Serializable
data class BiosManifest(
    val schemaVersion: Int = 1,
    val generatedAt: String = "",
    val baseUrl: String = "",
    val items: List<BiosManifestItem> = emptyList()
)

data class BiosEnsureResult(
    val downloadedFilenames: List<String>,
    val stillMissing: List<BiosFileStatus>,
    val errorMessage: String? = null
)

data class BiosSyncSummary(
    val downloadedCount: Int,
    val alreadyPresentCount: Int,
    val notPublishedCount: Int,
    val failedMessages: List<String> = emptyList()
)

class BiosRepository(
    private val manifestUrl: String = DEFAULT_BIOS_MANIFEST_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var cachedManifest: BiosManifest? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    fun trustedHost(): String = manifestUrl.toHttpUrlOrNull()?.host.orEmpty()

    suspend fun fetchManifest(forceRefresh: Boolean = false): BiosManifest = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = cachedManifest
        if (!forceRefresh && cached != null && (now - cachedAtMs) < CACHE_TTL_MS) {
            return@withContext cached
        }

        val baseUrl = manifestUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("URL de manifiesto de BIOS inválida.")
        val requestUrl = baseUrl.newBuilder()
            .addQueryParameter("t", now.toString())
            .build()
        val req = Request.Builder()
            .url(requestUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "VickymianBox-Android")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) {
                val empty = BiosManifest()
                cachedManifest = empty
                cachedAtMs = now
                return@withContext empty
            }
            if (!resp.isSuccessful) {
                throw IOException("No se pudo consultar el manifiesto de BIOS (HTTP ${resp.code}).")
            }
            val body = resp.body?.string().orEmpty()
            val parsed = parseAndValidateManifest(body, expectedHost = baseUrl.host, json = json)
            cachedManifest = parsed
            cachedAtMs = now
            parsed
        }
    }

    suspend fun downloadItem(
        item: BiosManifestItem,
        storageLayout: VickymianStorageLayout
    ): BiosImportResult = withContext(Dispatchers.IO) {
        validateTrustedHttpsUrl(item.url, trustedHost())
        val safeFilename = validateSafeFilename(item.filename)
        val safeFolder = SystemRuntimeRegistry.normalizeKey(item.storageFolder.ifBlank { item.consoleId })
        require(safeFolder.isNotEmpty()) { "Carpeta de consola inválida para BIOS." }

        val dir = storageLayout.biosDir(safeFolder).apply { mkdirs() }
        val targetFile = File(dir, safeFilename)
        val tmpFile = File(dir, "$safeFilename.tmp")

        val req = Request.Builder()
            .url(item.url)
            .header("User-Agent", "VickymianBox-Android")
            .build()

        val md5Digest = MessageDigest.getInstance("MD5")
        val sha256Digest = MessageDigest.getInstance("SHA-256")
        var bytesWritten = 0L

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Error descargando ${safeFilename} (HTTP ${resp.code}).")
                }
                val stream = resp.body?.byteStream()
                    ?: throw IOException("Respuesta vacía descargando $safeFilename.")
                tmpFile.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        md5Digest.update(buffer, 0, read)
                        sha256Digest.update(buffer, 0, read)
                        bytesWritten += read
                        if (bytesWritten > MAX_BIOS_BYTES) {
                            throw IOException("El archivo BIOS supera el límite máximo permitido.")
                        }
                    }
                }
            }

            if (bytesWritten <= 0L) {
                throw IOException("El archivo BIOS descargado está vacío.")
            }

            val actualMd5 = md5Digest.digest().toHexLower()
            val actualSha256 = sha256Digest.digest().toHexLower()
            val expectedSha256 = item.sha256.trim().lowercase()
            if (expectedSha256.isNotEmpty() && actualSha256 != expectedSha256) {
                throw IOException("La verificación SHA-256 falló para $safeFilename.")
            }

            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }

            val expectedMd5 = item.md5.trim().lowercase()
            BiosImportResult(
                file = targetFile,
                md5Actual = actualMd5,
                md5Expected = expectedMd5,
                md5Matches = expectedMd5.isEmpty() || actualMd5 == expectedMd5
            )
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            throw e
        }
    }

    suspend fun ensureRequiredBiosForConsole(
        runtime: ResolvedSystemRuntime,
        storageLayout: VickymianStorageLayout
    ): BiosEnsureResult = withContext(Dispatchers.IO) {
        val initialMissing = storageLayout.checkBiosStatus(runtime)
            .filter { it.requirement.required && !it.isReady }
        if (initialMissing.isEmpty()) {
            return@withContext BiosEnsureResult(emptyList(), emptyList())
        }

        val manifest = try {
            fetchManifest(forceRefresh = false)
        } catch (e: Exception) {
            return@withContext BiosEnsureResult(
                downloadedFilenames = emptyList(),
                stillMissing = initialMissing,
                errorMessage = e.message
            )
        }

        val downloaded = mutableListOf<String>()
        var lastError: String? = null
        for (status in initialMissing) {
            val match = findManifestItem(manifest, runtime.storageFolder, status.requirement.filename)
                ?: continue
            try {
                downloadItem(match, storageLayout)
                downloaded.add(status.requirement.filename)
            } catch (e: Exception) {
                lastError = e.message
            }
        }

        val remaining = storageLayout.checkBiosStatus(runtime)
            .filter { it.requirement.required && !it.isReady }
        BiosEnsureResult(
            downloadedFilenames = downloaded,
            stillMissing = remaining,
            errorMessage = lastError
        )
    }

    suspend fun downloadSingleBios(
        storageFolder: String,
        filename: String,
        storageLayout: VickymianStorageLayout
    ): BiosImportResult {
        val manifest = fetchManifest(forceRefresh = true)
        val item = findManifestItem(manifest, storageFolder, filename)
            ?: throw IOException("La BIOS $filename aún no está publicada en tu manifiesto R2.")
        return downloadItem(item, storageLayout)
    }

    suspend fun syncAllMissingBios(
        registry: SystemRuntimeRegistry,
        storageLayout: VickymianStorageLayout
    ): BiosSyncSummary = withContext(Dispatchers.IO) {
        val manifest = fetchManifest(forceRefresh = true)
        var downloaded = 0
        var alreadyPresent = 0
        var notPublished = 0
        val failures = mutableListOf<String>()

        val supportedSystems = registry.allSystems()
            .filter { it.isSupportedOnAndroid && it.spec.bios.isNotEmpty() }

        for (runtime in supportedSystems) {
            val statuses = storageLayout.checkBiosStatus(runtime)
            for (status in statuses) {
                if (status.isReady) {
                    alreadyPresent++
                    continue
                }
                val match = findManifestItem(manifest, runtime.storageFolder, status.requirement.filename)
                if (match == null) {
                    notPublished++
                    continue
                }
                try {
                    downloadItem(match, storageLayout)
                    downloaded++
                } catch (e: Exception) {
                    failures.add("${status.requirement.filename}: ${e.message ?: "error"}")
                }
            }
        }

        BiosSyncSummary(
            downloadedCount = downloaded,
            alreadyPresentCount = alreadyPresent,
            notPublishedCount = notPublished,
            failedMessages = failures
        )
    }

    companion object {
        const val DEFAULT_BIOS_MANIFEST_URL =
            "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/manifest.json"
        private const val CACHE_TTL_MS = 10 * 60 * 1000L
        private const val MAX_BIOS_BYTES = 1024L * 1024L * 1024L
        private val SHA256_REGEX = Regex("^[a-f0-9]{64}$")

        fun findManifestItem(
            manifest: BiosManifest,
            storageFolder: String,
            filename: String
        ): BiosManifestItem? {
            val targetFolder = SystemRuntimeRegistry.normalizeKey(storageFolder)
            val targetName = filename.trim().lowercase()
            return manifest.items.firstOrNull { item ->
                val itemFolder = SystemRuntimeRegistry.normalizeKey(item.storageFolder.ifBlank { item.consoleId })
                itemFolder == targetFolder && item.filename.trim().lowercase() == targetName
            }
        }

        fun validateSafeFilename(filename: String): String {
            val cleaned = filename.trim()
            require(
                cleaned.isNotEmpty() &&
                    !cleaned.contains('/') &&
                    !cleaned.contains('\\') &&
                    !cleaned.contains("..") &&
                    cleaned.none { it.code < 32 }
            ) {
                "Nombre de archivo BIOS inválido: $filename"
            }
            return cleaned
        }

        fun validateTrustedHttpsUrl(url: String, expectedHost: String) {
            val parsed = url.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("URL de BIOS inválida.")
            require(parsed.scheme == "https" && parsed.username.isEmpty() && parsed.password.isEmpty()) {
                "Solo se permiten descargas de BIOS por HTTPS seguro."
            }
            if (expectedHost.isNotBlank()) {
                require(parsed.host.equals(expectedHost, ignoreCase = true)) {
                    "Origen de BIOS (${parsed.host}) no autorizado."
                }
            }
        }

        internal fun parseAndValidateManifest(
            body: String,
            expectedHost: String,
            json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
        ): BiosManifest {
            val parsed = json.decodeFromString<BiosManifest>(body)
            val validItems = parsed.items.filter { item ->
                runCatching {
                    validateTrustedHttpsUrl(item.url, expectedHost)
                    validateSafeFilename(item.filename)
                    val sha = item.sha256.trim().lowercase()
                    require(sha.isEmpty() || SHA256_REGEX.matches(sha))
                    true
                }.getOrDefault(false)
            }
            return parsed.copy(items = validItems)
        }

        private fun ByteArray.toHexLower(): String {
            val sb = StringBuilder(size * 2)
            for (b in this) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }
    }
}
