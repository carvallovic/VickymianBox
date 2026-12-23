package com.vickymianbox.rommanager.emulator

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

data class SwitchSetupProgress(
    val stepTitle: String,
    val detail: String = "",
    val progressFraction: Float? = null
)

data class SwitchSetupSummary(
    val keysInstalled: Int,
    val firmwareFilesInstalled: Int,
    val firmwareFilesSkipped: Int,
    val spanishConfigured: Boolean
)

/**
 * Configurador automático de Nintendo Switch (Eden / Citron / Sudachi / Yuzu) usando el
 * `DocumentsProvider` oficial (`<paquete>.user`) que el propio emulador expone en Android SAF.
 *
 * El usuario únicamente autoriza una vez la carpeta del emulador ("USAR ESTA CARPETA" → "PERMITIR")
 * y VickymianBox descarga desde Cloudflare R2 e instala automáticamente:
 * 1. `keys/prod.keys` y `keys/title.keys`
 * 2. Todos los `.nca` de `Firmware 22.5.0.zip` en `nand/system/Contents/registered/`
 * 3. Idioma Español (`language_index=5`) en `config/config.ini`
 */
object SwitchAutoConfigurator {
    private const val ROOT_ID = "root"
    private const val BUFFER_SIZE = 128 * 1024
    private const val MIN_FIRMWARE_NCA_COUNT = 50
    private const val DEFAULT_PROD_KEYS_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/prod.keys"
    private const val DEFAULT_TITLE_KEYS_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/title.keys"
    private const val DEFAULT_FIRMWARE_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/firmware.zip"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun documentProviderAuthority(packageName: String): String = "${packageName.trim()}.user"

    fun buildInitialTreeUri(packageName: String): Uri {
        return DocumentsContract.buildRootUri(documentProviderAuthority(packageName), ROOT_ID)
    }

    fun isMatchingEmulatorTreeUri(treeUri: Uri, installedPackage: String): Boolean {
        val auth = treeUri.authority.orEmpty().lowercase()
        val expected = documentProviderAuthority(installedPackage).lowercase()
        if (auth == expected) return true
        return auth.endsWith(".user") && StandaloneEmulatorLauncher.isYuzuFamilyPackage(auth.removeSuffix(".user"))
    }

    internal fun isRootDocumentId(treeDocId: String?): Boolean {
        if (treeDocId.isNullOrBlank()) return false
        return treeDocId.trim().trimEnd('/').equals(ROOT_ID, ignoreCase = true)
    }

    fun isRootEmulatorTreeUri(treeUri: Uri): Boolean {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        return isRootDocumentId(docId)
    }

    fun extractTreeSubfolder(treeUri: Uri): String? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()?.trim() ?: return null
        if (isRootDocumentId(docId)) return null
        return docId.removePrefix("root/").removePrefix("root").trim('/').ifBlank { docId }
    }

    fun supportsAutomaticProvisioning(packageName: String): Boolean {
        return StandaloneEmulatorLauncher.isYuzuFamilyPackage(packageName)
    }

    suspend fun verifyAlreadyProvisioned(context: Context, treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!isRootEmulatorTreeUri(treeUri)) return@withContext false
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
            if (!root.exists() || !root.canRead()) return@withContext false

            val keysDir = root.findFile("keys") ?: return@withContext false
            val prodKeys = keysDir.findFile("prod.keys") ?: return@withContext false
            if (!prodKeys.exists() || prodKeys.length() < 1024L) return@withContext false

            val registered = root.findFile("nand")
                ?.findFile("system")
                ?.findFile("Contents")
                ?.findFile("registered")
                ?: return@withContext false
            val ncaCount = registered.listFiles().count { f ->
                f.isFile && f.name.orEmpty().endsWith(".nca", ignoreCase = true)
            }
            ncaCount >= MIN_FIRMWARE_NCA_COUNT
        }.getOrDefault(false)
    }

    suspend fun collectEdenDiagnostic(
        context: Context,
        treeUri: Uri?,
        installedPackage: String
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val displayName = StandaloneEmulatorLauncher.friendlyEmulatorName(installedPackage, "Eden")
        val appVersion = runCatching {
            val pi = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(installedPackage, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(installedPackage, 0)
            }
            pi.versionName.orEmpty().ifBlank { "?" }
        }.getOrDefault("?")

        sb.appendLine("=== Diagnóstico Nintendo Switch ($displayName) ===")
        sb.appendLine("Paquete: $installedPackage (v$appVersion)")

        if (treeUri == null) {
            sb.appendLine("Carpeta autorizada: NO autorizada todavía.")
            sb.appendLine("Acción: pulsa «Configurar automáticamente» en Ajustes → Nintendo Switch y selecciona la carpeta raíz de $displayName.")
            return@withContext sb.toString().trimEnd()
        }

        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val isRoot = isRootDocumentId(docId)
        sb.appendLine("Tree URI: $treeUri")
        sb.appendLine("DocumentId: '${docId.ifBlank { "?" }}' -> ${if (isRoot) "RAÍZ OK" else "ADVERTENCIA: SUBCARPETA (debe ser raíz 'root/')"}")

        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null || !root.exists() || !root.canRead()) {
            sb.appendLine("Estado SAF: SIN PERMISO DE LECTURA (vuelve a autorizar la carpeta de $displayName).")
            return@withContext sb.toString().trimEnd()
        }

        val rootEntries = runCatching {
            root.listFiles().mapNotNull { f ->
                val n = f.name ?: return@mapNotNull null
                if (f.isDirectory) "$n/" else n
            }.sorted()
        }.getOrDefault(emptyList())
        sb.appendLine("Raíz (${rootEntries.size}): ${rootEntries.take(15).joinToString(", ").ifBlank { "(vacía)" }}")

        val keysDir = root.findFile("keys")
        val prodDoc = keysDir?.findFile("prod.keys")
        val titleDoc = keysDir?.findFile("title.keys")
        sb.appendLine(
            "keys/prod.keys: " + when {
                prodDoc == null || !prodDoc.exists() -> "FALTA"
                prodDoc.length() <= 0L -> "VACÍO (0 B)"
                else -> "OK (${prodDoc.length()} B)"
            }
        )
        sb.appendLine(
            "keys/title.keys: " + when {
                titleDoc == null || !titleDoc.exists() -> "FALTA"
                titleDoc.length() <= 0L -> "VACÍO (0 B)"
                else -> "OK (${titleDoc.length()} B)"
            }
        )

        val registeredDir = root.findFile("nand")?.findFile("system")?.findFile("Contents")?.findFile("registered")
        val ncaCount = runCatching {
            registeredDir?.listFiles()?.count { it.isFile && it.name.orEmpty().endsWith(".nca", ignoreCase = true) } ?: 0
        }.getOrDefault(0)
        sb.appendLine("Firmware (nand/system/Contents/registered): $ncaCount archivos .nca" + if (ncaCount >= MIN_FIRMWARE_NCA_COUNT) " (OK)" else " (INCOMPLETO)")

        val configIni = root.findFile("config")?.findFile("config.ini")
        if (configIni != null && configIni.exists()) {
            sb.appendLine("config/config.ini: OK (${configIni.length()} B)")
            val iniSnippet = runCatching {
                context.contentResolver.openInputStream(configIni.uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readLines()
                        .filter { line ->
                            val t = line.trim()
                            t.startsWith("language_index") ||
                                t.startsWith("region_index") ||
                                t.startsWith("backend") ||
                                t.startsWith("driver_path")
                        }
                        .take(8)
                }.orEmpty()
            }.getOrDefault(emptyList())
            if (iniSnippet.isNotEmpty()) {
                sb.appendLine("  Ajustes clave: ${iniSnippet.joinToString(" | ")}")
            }
        } else {
            sb.appendLine("config/config.ini: NO EXISTE")
        }

        val logDir = root.findFile("log")
        val logFile = logDir?.findFile("eden_log.txt")
            ?: logDir?.findFile("yuzu_log.txt")
            ?: logDir?.listFiles()?.firstOrNull { it.isFile && it.name.orEmpty().endsWith(".txt", ignoreCase = true) }

        if (logFile == null || !logFile.exists()) {
            sb.appendLine()
            sb.appendLine("Log de $displayName: aún no existe log/eden_log.txt (abre un juego una vez para generarlo).")
        } else {
            val allLines = readTailLinesFromDocument(context, logFile.uri, maxBytes = 96 * 1024)
            sb.appendLine()
            sb.appendLine("--- ${logFile.name} (${logFile.length()} B) ---")
            val highlights = allLines.filter { line ->
                line.contains("<Error>", ignoreCase = true) ||
                    line.contains("<Critical>", ignoreCase = true) ||
                    line.contains("FileUtil", ignoreCase = true) ||
                    line.contains("Failed", ignoreCase = true) ||
                    line.contains("Vulkan", ignoreCase = true) ||
                    line.contains("GPU", ignoreCase = true) ||
                    line.contains("Loader", ignoreCase = true) ||
                    line.contains("prod.keys", ignoreCase = true) ||
                    line.contains("firmware", ignoreCase = true)
            }.takeLast(18)
            if (highlights.isNotEmpty()) {
                sb.appendLine("[Líneas relevantes / errores]")
                highlights.forEach { sb.appendLine(it.take(220)) }
                sb.appendLine()
            }
            sb.appendLine("[Últimas líneas del log]")
            allLines.takeLast(25).forEach { sb.appendLine(it.take(220)) }
        }

        sb.toString().trimEnd()
    }

    private fun readTailLinesFromDocument(context: Context, uri: Uri, maxBytes: Int): List<String> {
        return runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val all = input.readBytes()
                if (all.size <= maxBytes) all else all.copyOfRange(all.size - maxBytes, all.size)
            } ?: return@runCatching emptyList()
            rawBytes.toString(Charsets.UTF_8)
                .replace("\r\n", "\n")
                .split("\n")
                .filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    suspend fun configureEmulatorFromR2(
        context: Context,
        treeUri: Uri,
        biosRepository: BiosRepository,
        tempCacheDir: File,
        onProgress: (SwitchSetupProgress) -> Unit
    ): SwitchSetupSummary = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("No se pudo abrir la carpeta autorizada del emulador.")
        if (!root.exists() || !root.canWrite()) {
            throw IllegalStateException("No hay permisos de escritura sobre la carpeta de Eden. Vuelve a autorizarla.")
        }

        onProgress(SwitchSetupProgress("Consultando archivos de Switch en R2…", progressFraction = 0.02f))
        val manifest = runCatching { biosRepository.fetchManifest(forceRefresh = true) }.getOrNull()

        val prodItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "prod.keys") }
        val titleItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "title.keys") }
        val fwItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "firmware.zip") }

        val prodUrl = prodItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_PROD_KEYS_URL
        val titleUrl = titleItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE_KEYS_URL
        val fwUrl = fwItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_FIRMWARE_URL

        // 1. Instalar keys/prod.keys y keys/title.keys
        onProgress(SwitchSetupProgress("Instalando claves de descifrado (prod.keys)…", progressFraction = 0.06f))
        val keysDir = ensureDirectory(root, "keys")
        val prodBytes = downloadSmallBytes(prodUrl, prodItem?.sha256.orEmpty())
        writeDocumentBytes(context, keysDir, "prod.keys", "application/octet-stream", prodBytes)
        var keysInstalled = 1

        runCatching {
            val titleBytes = downloadSmallBytes(titleUrl, titleItem?.sha256.orEmpty())
            if (titleBytes.isNotEmpty()) {
                writeDocumentBytes(context, keysDir, "title.keys", "application/octet-stream", titleBytes)
                keysInstalled++
            }
        }

        // 2. Descargar Firmware 22.5.0.zip a archivo temporal con progreso en vivo
        tempCacheDir.mkdirs()
        val tempFwZip = File(tempCacheDir, "switch_firmware_setup.zip")
        try {
            downloadFileWithProgress(
                url = fwUrl,
                expectedSha256 = fwItem?.sha256.orEmpty(),
                targetFile = tempFwZip
            ) { downloaded, total ->
                val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                val overall = if (pct != null) 0.08f + (pct * 0.42f) else null
                val mbDone = downloaded / (1024.0 * 1024.0)
                val mbTotal = if (total > 0L) total / (1024.0 * 1024.0) else 0.0
                val detail = if (mbTotal > 0.0) {
                    String.format("%.1f MB / %.1f MB", mbDone, mbTotal)
                } else {
                    String.format("%.1f MB descargados", mbDone)
                }
                onProgress(
                    SwitchSetupProgress(
                        stepTitle = "Descargando Firmware Switch 22.5.0…",
                        detail = detail,
                        progressFraction = overall
                    )
                )
            }

            // 3. Extraer todos los .nca directo en nand/system/Contents/registered/
            onProgress(
                SwitchSetupProgress(
                    stepTitle = "Preparando NAND de Eden…",
                    detail = "nand/system/Contents/registered/",
                    progressFraction = 0.52f
                )
            )
            val nandDir = ensureDirectory(root, "nand")
            val systemDir = ensureDirectory(nandDir, "system")
            val contentsDir = ensureDirectory(systemDir, "Contents")
            val registeredDir = ensureDirectory(contentsDir, "registered")

            val existingFiles = registeredDir.listFiles()
                .mapNotNull { doc -> doc.name?.let { it to doc } }
                .toMap()
                .toMutableMap()

            var installedCount = 0
            var skippedCount = 0

            ZipFile(tempFwZip).use { zip ->
                val ncaEntries = zip.entries().toList().filter { entry ->
                    !entry.isDirectory &&
                        entry.name.substringAfterLast('/').substringAfterLast('\\')
                            .endsWith(".nca", ignoreCase = true)
                }
                if (ncaEntries.isEmpty()) {
                    throw IllegalStateException("El archivo firmware.zip no contiene archivos .nca válidos.")
                }

                val totalEntries = ncaEntries.size
                val buffer = ByteArray(BUFFER_SIZE)

                ncaEntries.forEachIndexed { idx, entry ->
                    coroutineContext.ensureActive()
                    val filename = entry.name.substringAfterLast('/').substringAfterLast('\\').trim()
                    if (filename.isEmpty() || filename.contains("..")) return@forEachIndexed

                    val fraction = 0.52f + ((idx + 1).toFloat() / totalEntries.toFloat()) * 0.43f
                    onProgress(
                        SwitchSetupProgress(
                            stepTitle = "Instalando Firmware 22.5.0 en Eden…",
                            detail = "${idx + 1} / $totalEntries archivos del sistema",
                            progressFraction = fraction
                        )
                    )

                    val existing = existingFiles[filename]
                    if (existing != null && existing.isFile && entry.size > 0L && existing.length() == entry.size) {
                        skippedCount++
                        return@forEachIndexed
                    }
                    existing?.delete()

                    val targetDoc = registeredDir.createFile("application/octet-stream", filename)
                        ?: throw IOException("No se pudo crear $filename dentro de Eden.")
                    val outStream = context.contentResolver.openOutputStream(targetDoc.uri, "w")
                        ?: throw IOException("No se pudo escribir $filename dentro de Eden.")

                    outStream.buffered(BUFFER_SIZE).use { out ->
                        BufferedInputStream(zip.getInputStream(entry), BUFFER_SIZE).use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    existingFiles[filename] = targetDoc
                    installedCount++
                }
            }

            // 4. Configurar idioma Español en config/config.ini sin borrar otras preferencias
            onProgress(
                SwitchSetupProgress(
                    stepTitle = "Configurando idioma Español en Eden…",
                    detail = "config/config.ini",
                    progressFraction = 0.97f
                )
            )
            val spanishConfigured = runCatching {
                val configDir = ensureDirectory(root, "config")
                val existingIniDoc = configDir.findFile("config.ini")
                val existingText = existingIniDoc?.let { doc ->
                    context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                val patched = patchConfigIniForSpanish(existingText)
                writeDocumentBytes(
                    context = context,
                    parentDir = configDir,
                    filename = "config.ini",
                    mimeType = "text/plain",
                    bytes = patched.toByteArray(Charsets.UTF_8)
                )
                true
            }.getOrDefault(false)

            onProgress(
                SwitchSetupProgress(
                    stepTitle = "¡Eden configurado y listo para jugar!",
                    detail = "Claves, Firmware 22.5.0 e idioma Español instalados.",
                    progressFraction = 1f
                )
            )

            SwitchSetupSummary(
                keysInstalled = keysInstalled,
                firmwareFilesInstalled = installedCount,
                firmwareFilesSkipped = skippedCount,
                spanishConfigured = spanishConfigured
            )
        } finally {
            runCatching { tempFwZip.delete() }
        }
    }

    private fun ensureDirectory(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) return existing
        if (existing != null && existing.isFile) existing.delete()
        return parent.createDirectory(name)
            ?: throw IOException("No se pudo crear la carpeta '$name' dentro de Eden.")
    }

    private fun writeDocumentBytes(
        context: Context,
        parentDir: DocumentFile,
        filename: String,
        mimeType: String,
        bytes: ByteArray
    ) {
        val existing = parentDir.findFile(filename)
        if (existing != null) {
            existing.delete()
        }
        val target = parentDir.createFile(mimeType, filename)
            ?: parentDir.findFile(filename)
            ?: throw IOException("No se pudo crear $filename dentro de Eden.")

        val out = context.contentResolver.openOutputStream(target.uri, "w")
            ?: context.contentResolver.openOutputStream(target.uri, "wt")
            ?: throw IOException("No se pudo escribir $filename dentro de Eden.")
        out.use {
            it.write(bytes)
            it.flush()
        }
        if (bytes.isNotEmpty() && target.length() <= 0L) {
            throw IOException("El archivo $filename quedó vacío (0 B) al escribir en Eden.")
        }
    }

    private fun downloadSmallBytes(url: String, expectedSha256: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", "VickymianBox-Android").build()
        val bytes = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Error descargando clave desde R2 (HTTP ${resp.code}).")
            resp.body?.bytes() ?: throw IOException("Respuesta vacía desde R2.")
        }
        val expected = expectedSha256.trim().lowercase()
        if (expected.isNotEmpty()) {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (actual != expected) {
                throw IOException("Verificación SHA-256 falló para el archivo descargado.")
            }
        }
        return bytes
    }

    private suspend fun downloadFileWithProgress(
        url: String,
        expectedSha256: String,
        targetFile: File,
        onBytes: (Long, Long) -> Unit
    ) {
        val req = Request.Builder().url(url).header("User-Agent", "VickymianBox-Android").build()
        val sha256 = MessageDigest.getInstance("SHA-256")
        val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
        var lastEmitMs = 0L

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("No se pudo descargar el Firmware desde R2 (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IOException("Firmware vacío desde R2.")
                val totalBytes = body.contentLength()
                var downloaded = 0L

                tmp.outputStream().buffered(BUFFER_SIZE).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            sha256.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 180L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                onBytes(downloaded, totalBytes)
                            }
                        }
                    }
                }
            }

            val expected = expectedSha256.trim().lowercase()
            if (expected.isNotEmpty()) {
                val actual = sha256.digest().joinToString("") { "%02x".format(it) }
                if (actual != expected) {
                    throw IOException("La verificación SHA-256 del Firmware falló.")
                }
            }

            if (!tmp.renameTo(targetFile)) {
                tmp.copyTo(targetFile, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    /**
     * Inserta o actualiza `language_index=5` (Español) y `region_index=1` (USA) dentro de `[System]`
     * en `config/config.ini` preservando todas las demás secciones y ajustes del usuario.
     */
    internal fun patchConfigIniForSpanish(existingContent: String?): String {
        val desiredKeys = linkedMapOf(
            "language_index" to "5",
            "language_index\\default" to "false",
            "region_index" to "1",
            "region_index\\default" to "false"
        )
        if (existingContent.isNullOrBlank()) {
            return buildString {
                appendLine("[System]")
                desiredKeys.forEach { (k, v) -> appendLine("$k=$v") }
            }
        }

        val lines = existingContent.replace("\r\n", "\n").split("\n").toMutableList()
        val systemHeaderIdx = lines.indexOfFirst { it.trim().equals("[System]", ignoreCase = true) }

        if (systemHeaderIdx < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add("[System]")
            desiredKeys.forEach { (k, v) -> lines.add("$k=$v") }
            return lines.joinToString("\n").trimEnd() + "\n"
        }

        val nextSectionIdx = ((systemHeaderIdx + 1) until lines.size)
            .firstOrNull { lines[it].trim().startsWith("[") && lines[it].trim().endsWith("]") }
            ?: lines.size

        val seenKeys = mutableSetOf<String>()
        for (i in (systemHeaderIdx + 1) until nextSectionIdx) {
            val raw = lines[i]
            val eqIdx = raw.indexOf('=')
            if (eqIdx <= 0) continue
            val key = raw.substring(0, eqIdx).trim()
            val replacement = desiredKeys[key]
            if (replacement != null) {
                lines[i] = "$key=$replacement"
                seenKeys.add(key)
            }
        }

        var insertAt = nextSectionIdx
        for ((k, v) in desiredKeys) {
            if (k !in seenKeys) {
                lines.add(insertAt, "$k=$v")
                insertAt++
            }
        }
        return lines.joinToString("\n").trimEnd() + "\n"
    }
}
