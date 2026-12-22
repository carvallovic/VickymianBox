package com.vickymianbox.rommanager.emulator

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile as CommonsZipFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

sealed class RomSourceInput {
    abstract val filename: String
    abstract val cacheIdentity: String
    abstract val sizeBytes: Long

    data class LocalFile(
        val file: File,
        override val filename: String = file.name
    ) : RomSourceInput() {
        override val cacheIdentity: String
            get() = "file:${file.absolutePath}:${file.lastModified()}"
        override val sizeBytes: Long
            get() = if (file.exists()) file.length() else -1L
    }

    data class SafUri(
        val context: Context,
        val uri: Uri,
        override val filename: String,
        override val sizeBytes: Long = -1L,
        val lastModifiedMs: Long = 0L
    ) : RomSourceInput() {
        override val cacheIdentity: String
            get() = "uri:$uri"

        fun openStream(): InputStream {
            return context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado ($filename). Verifica permisos de la carpeta.")
        }

        fun openReadOnlyFd() = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()
    }

    data class CustomStream(
        override val cacheIdentity: String,
        override val filename: String,
        override val sizeBytes: Long = -1L,
        val opener: () -> InputStream
    ) : RomSourceInput()
}

enum class RomPreparationStage(val label: String) {
    CHECKING_CACHE("Verificando caché local…"),
    COPYING_FROM_SAF("Copiando ROM desde almacenamiento/microSD…"),
    EXTRACTING_ARCHIVE("Descomprimiendo archivo…"),
    READY("ROM listo para ejecutar")
}

data class PreparedRomResult(
    val romFile: File,
    val consoleId: String,
    val runtime: ResolvedSystemRuntime?,
    val extractedFromArchive: Boolean,
    val copiedFromSafCache: Boolean,
    val cacheHit: Boolean,
    val allExtractedFiles: List<File>,
    val sizeBytes: Long
)

internal enum class DetectedArchiveFormat {
    ZIP,
    SEVEN_Z,
    CHD,
    ISO,
    GZIP,
    RAR,
    HTML_OR_TEXT,
    UNKNOWN
}

/**
 * Extractor automático .zip (con soporte ZIP64 >4 GB vía Apache Commons Compress), .7z y .rar
 * (RAR4/RAR5 vía libarchive nativo) + caché temporal para ROMs alojados en microSD (SAF).
 * Cuando se configura `persistentExtractRootDir`, los archivos descomprimidos se guardan de forma
 * permanente (fuera de `cacheDir` y sin evicción LRU) para que cada juego se descomprima una sola vez.
 */
class RomExtractor(
    private val cacheRootDir: File,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val maxExtractedBytes: Long = DEFAULT_MAX_EXTRACTED_BYTES,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val persistentExtractRootDir: File? = null,
    private val rarExtractor: RarArchiveExtractor = LibarchiveRarExtractor
) {
    @Serializable
    private data class CacheReadyMarker(
        val primaryRelativePath: String,
        val extractedFromArchive: Boolean,
        val copiedFromSafCache: Boolean,
        val sourceSizeBytes: Long,
        val allRelativePaths: List<String> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun prepareRom(
        source: RomSourceInput,
        consoleId: String,
        runtime: ResolvedSystemRuntime?,
        onStage: (RomPreparationStage) -> Unit = {}
    ): PreparedRomResult = withContext(Dispatchers.IO) {
        onStage(RomPreparationStage.CHECKING_CACHE)
        cacheRootDir.mkdirs()
        persistentExtractRootDir?.mkdirs()

        val ext = ResolvedSystemRuntime.extractExtension(source.filename)
        val isSupportedArchive = ext == ".zip" || ext == ".7z" || ext == ".rar"
        val shouldExtract = if (runtime != null) {
            isSupportedArchive && runtime.shouldExtractArchive(source.filename)
        } else {
            isSupportedArchive
        }

        // Caso 1: archivo local directo que NO requiere descompresión
        if (!shouldExtract && source is RomSourceInput.LocalFile) {
            if (!source.file.exists() || !source.file.isFile) {
                throw IllegalStateException("El archivo ROM ya no existe en disco: ${source.file.name}")
            }
            onStage(RomPreparationStage.READY)
            return@withContext PreparedRomResult(
                romFile = source.file,
                consoleId = consoleId,
                runtime = runtime,
                extractedFromArchive = false,
                copiedFromSafCache = false,
                cacheHit = false,
                allExtractedFiles = listOf(source.file),
                sizeBytes = source.file.length()
            )
        }

        val cacheKey = buildCacheKey(consoleId, source, shouldExtract)
        val usePersistentDir = shouldExtract && persistentExtractRootDir != null
        val targetBaseDir = if (usePersistentDir) {
            val safeConsole = VickymianStorageLayout.sanitizeSegment(runtime?.storageFolder ?: consoleId)
            File(persistentExtractRootDir!!, safeConsole).apply { mkdirs() }
        } else {
            cacheRootDir
        }
        val entryDir = File(targetBaseDir, cacheKey)
        val markerFile = File(entryDir, READY_MARKER_NAME)

        // Comprobar extracción persistente o caché existente
        tryReadValidCache(entryDir, markerFile, source.sizeBytes, consoleId, runtime)?.let { cached ->
            entryDir.setLastModified(System.currentTimeMillis())
            onStage(RomPreparationStage.READY)
            return@withContext cached
        }

        // Si migramos desde la caché temporal antigua hacia almacenamiento persistente, reutilizarla si existe
        if (usePersistentDir) {
            val legacyDir = File(cacheRootDir, cacheKey)
            val legacyMarker = File(legacyDir, READY_MARKER_NAME)
            tryReadValidCache(legacyDir, legacyMarker, source.sizeBytes, consoleId, runtime)?.let {
                if (legacyDir.renameTo(entryDir)) {
                    tryReadValidCache(entryDir, markerFile, source.sizeBytes, consoleId, runtime)?.let { moved ->
                        entryDir.setLastModified(System.currentTimeMillis())
                        onStage(RomPreparationStage.READY)
                        return@withContext moved
                    }
                }
            }
        }

        // Limpiar restos parciales; solo aplicar evicción LRU sobre cacheRootDir temporal (NUNCA sobre ROMs extraídos)
        if (entryDir.exists()) entryDir.deleteRecursively()
        if (!usePersistentDir) {
            evictCacheIfNeeded(protectedDir = null)
        }
        entryDir.mkdirs()

        var tempArchiveFile: File? = null
        try {
            // Caso 2: archivo en SAF/stream que NO se descomprime (ej. FBNeo .zip, Vita3K .zip, o .sfc directo en SD)
            if (!shouldExtract) {
                onStage(RomPreparationStage.COPYING_FROM_SAF)
                val safeName = sanitizeFilename(source.filename)
                val destFile = resolveSafeChild(entryDir, safeName)
                copySourceToFile(source, destFile)
                val marker = CacheReadyMarker(
                    primaryRelativePath = safeName,
                    extractedFromArchive = false,
                    copiedFromSafCache = true,
                    sourceSizeBytes = source.sizeBytes,
                    allRelativePaths = listOf(safeName)
                )
                markerFile.writeText(json.encodeToString(marker), Charsets.UTF_8)
                entryDir.setLastModified(System.currentTimeMillis())
                evictCacheIfNeeded(protectedDir = entryDir)
                onStage(RomPreparationStage.READY)
                return@withContext PreparedRomResult(
                    romFile = destFile,
                    consoleId = consoleId,
                    runtime = runtime,
                    extractedFromArchive = false,
                    copiedFromSafCache = true,
                    cacheHit = false,
                    allExtractedFiles = listOf(destFile),
                    sizeBytes = destFile.length()
                )
            }

            // Caso 3: archivo .zip, .7z o .rar que SÍ debe extraerse una sola vez
            val copiedFromSaf = source !is RomSourceInput.LocalFile
            if (source is RomSourceInput.LocalFile && (!source.file.exists() || !source.file.isFile)) {
                throw IllegalStateException("El archivo comprimido ya no existe: ${source.file.name}")
            }

            // Inspeccionar magic bytes reales (detecta .chd/.iso/.7z/.rar mal nombrados como .zip o HTML)
            val detectedFormat = sniffFormatFromSource(source)
            when (detectedFormat) {
                DetectedArchiveFormat.HTML_OR_TEXT -> {
                    throw IllegalStateException(
                        "El archivo ${source.filename} no es un comprimido válido (el servidor devolvió HTML o un error). Elimínalo y descarga otra versión."
                    )
                }
                DetectedArchiveFormat.CHD,
                DetectedArchiveFormat.ISO,
                DetectedArchiveFormat.GZIP -> {
                    // El archivo YA es una imagen de disco (.chd / .iso / .gz) renombrada por error como .zip/.rar
                    val realExt = when (detectedFormat) {
                        DetectedArchiveFormat.CHD -> ".chd"
                        DetectedArchiveFormat.ISO -> ".iso"
                        else -> ".gz"
                    }
                    val targetName = replaceExtension(sanitizeFilename(source.filename), realExt)
                    val destFile = resolveSafeChild(entryDir, targetName)
                    onStage(RomPreparationStage.COPYING_FROM_SAF)
                    copySourceToFile(source, destFile)
                    val marker = CacheReadyMarker(
                        primaryRelativePath = targetName,
                        extractedFromArchive = true,
                        copiedFromSafCache = copiedFromSaf,
                        sourceSizeBytes = source.sizeBytes,
                        allRelativePaths = listOf(targetName)
                    )
                    markerFile.writeText(json.encodeToString(marker), Charsets.UTF_8)
                    entryDir.setLastModified(System.currentTimeMillis())
                    if (!usePersistentDir) evictCacheIfNeeded(protectedDir = entryDir)
                    onStage(RomPreparationStage.READY)
                    return@withContext PreparedRomResult(
                        romFile = destFile,
                        consoleId = consoleId,
                        runtime = runtime,
                        extractedFromArchive = false,
                        copiedFromSafCache = copiedFromSaf,
                        cacheHit = false,
                        allExtractedFiles = listOf(destFile),
                        sizeBytes = destFile.length()
                    )
                }
                else -> Unit
            }

            val effectiveExt = when (detectedFormat) {
                DetectedArchiveFormat.SEVEN_Z -> ".7z"
                DetectedArchiveFormat.ZIP -> ".zip"
                DetectedArchiveFormat.RAR -> ".rar"
                else -> ext
            }

            onStage(RomPreparationStage.EXTRACTING_ARCHIVE)
            val extractedFiles: List<File> = when (effectiveExt) {
                ".zip" -> extractZipFromSource(
                    source = source,
                    destDir = entryDir,
                    runtime = runtime,
                    onStage = onStage,
                    onTempArchive = { tempArchiveFile = it }
                )
                ".7z" -> extractSevenZFromSource(
                    source = source,
                    destDir = entryDir,
                    runtime = runtime,
                    onStage = onStage,
                    onTempArchive = { tempArchiveFile = it }
                )
                ".rar" -> rarExtractor.extract(
                    source = source,
                    destDir = entryDir,
                    runtime = runtime,
                    maxEntries = maxEntries,
                    maxExtractedBytes = maxExtractedBytes,
                    onStage = onStage,
                    onTempArchive = { tempArchiveFile = it },
                    copySourceToFile = { src, dest -> copySourceToFile(src, dest) }
                )
                else -> throw IllegalArgumentException("Formato comprimido no soportado: $effectiveExt")
            }

            if (extractedFiles.isEmpty()) {
                throw IllegalStateException("No se encontró ningún ROM válido dentro de ${source.filename}.")
            }

            val primaryFile = selectPrimaryRomFile(extractedFiles, runtime)
            val canonicalRoot = entryDir.canonicalFile
            val primaryRel = primaryFile.canonicalFile.relativeTo(canonicalRoot).path.replace('\\', '/')
            val allRel = extractedFiles.map { it.canonicalFile.relativeTo(canonicalRoot).path.replace('\\', '/') }

            val marker = CacheReadyMarker(
                primaryRelativePath = primaryRel,
                extractedFromArchive = true,
                copiedFromSafCache = copiedFromSaf,
                sourceSizeBytes = source.sizeBytes,
                allRelativePaths = allRel
            )
            markerFile.writeText(json.encodeToString(marker), Charsets.UTF_8)
            entryDir.setLastModified(System.currentTimeMillis())
            if (!usePersistentDir) {
                evictCacheIfNeeded(protectedDir = entryDir)
            }

            onStage(RomPreparationStage.READY)
            PreparedRomResult(
                romFile = primaryFile,
                consoleId = consoleId,
                runtime = runtime,
                extractedFromArchive = true,
                copiedFromSafCache = copiedFromSaf,
                cacheHit = false,
                allExtractedFiles = extractedFiles,
                sizeBytes = primaryFile.length()
            )
        } catch (e: Exception) {
            entryDir.deleteRecursively()
            throw e
        } finally {
            tempArchiveFile?.let { runCatching { it.delete() } }
        }
    }

    fun getCacheSizeBytes(): Long {
        var total = 0L
        if (cacheRootDir.exists()) total += computeDirectorySize(cacheRootDir)
        val persistent = persistentExtractRootDir
        if (persistent != null && persistent.exists() && persistent.canonicalPath != cacheRootDir.canonicalPath) {
            total += computeDirectorySize(persistent)
        }
        return total
    }

    fun clearCache(): Long {
        val before = getCacheSizeBytes()
        if (cacheRootDir.exists()) {
            cacheRootDir.listFiles()?.forEach { child ->
                runCatching { child.deleteRecursively() }
            }
        }
        val persistent = persistentExtractRootDir
        if (persistent != null && persistent.exists() && persistent.canonicalPath != cacheRootDir.canonicalPath) {
            persistent.listFiles()?.forEach { child ->
                runCatching { child.deleteRecursively() }
            }
        }
        return before
    }

    private fun tryReadValidCache(
        entryDir: File,
        markerFile: File,
        expectedSourceSize: Long,
        consoleId: String,
        runtime: ResolvedSystemRuntime?
    ): PreparedRomResult? {
        if (!markerFile.exists()) return null
        val marker = runCatching {
            json.decodeFromString<CacheReadyMarker>(markerFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: return null

        if (expectedSourceSize > 0L && marker.sourceSizeBytes > 0L && marker.sourceSizeBytes != expectedSourceSize) {
            return null
        }

        val primary = runCatching { resolveSafeChild(entryDir, marker.primaryRelativePath) }.getOrNull()
            ?: return null
        if (!primary.exists() || !primary.isFile || primary.length() <= 0L) return null

        val allFiles = marker.allRelativePaths
            .mapNotNull { rel -> runCatching { resolveSafeChild(entryDir, rel) }.getOrNull() }
            .filter { it.exists() && it.isFile }
            .ifEmpty { listOf(primary) }

        return PreparedRomResult(
            romFile = primary,
            consoleId = consoleId,
            runtime = runtime,
            extractedFromArchive = marker.extractedFromArchive,
            copiedFromSafCache = marker.copiedFromSafCache,
            cacheHit = true,
            allExtractedFiles = allFiles,
            sizeBytes = primary.length()
        )
    }

    private suspend fun copySourceToFile(source: RomSourceInput, destination: File) {
        val stream = openSourceStream(source)
        destination.parentFile?.mkdirs()
        stream.use { input ->
            BufferedOutputStream(FileOutputStream(destination), BUFFER_SIZE).use { out ->
                val buffer = ByteArray(BUFFER_SIZE)
                var copied = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    copied += read
                    if (copied > maxExtractedBytes) {
                        throw IllegalStateException("El archivo excede el límite seguro de copia (${maxExtractedBytes / (1024 * 1024)} MB).")
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
    }

    private fun openSourceStream(source: RomSourceInput): InputStream {
        return when (source) {
            is RomSourceInput.LocalFile -> source.file.inputStream()
            is RomSourceInput.SafUri -> source.openStream()
            is RomSourceInput.CustomStream -> source.opener()
        }
    }

    private fun sniffFormatFromSource(source: RomSourceInput): DetectedArchiveFormat {
        val header = ByteArray(SNIFF_HEADER_BYTES)
        val readBytes = runCatching {
            openSourceStream(source).use { input ->
                var total = 0
                while (total < header.size) {
                    val n = input.read(header, total, header.size - total)
                    if (n <= 0) break
                    total += n
                }
                total
            }
        }.getOrDefault(0)
        return detectFormatFromHeader(header, readBytes)
    }

    /**
     * Extrae ZIP soportando ZIP64 (>4 GB como ISOs de PS2), Deflate64 y lectura directa desde SAF
     * sin necesidad de duplicar archivos de varios gigabytes en almacenamiento temporal.
     */
    private suspend fun extractZipFromSource(
        source: RomSourceInput,
        destDir: File,
        runtime: ResolvedSystemRuntime?,
        onStage: (RomPreparationStage) -> Unit,
        onTempArchive: (File) -> Unit
    ): List<File> {
        var lastError: Throwable? = null

        // Ruta 1: Archivo local directo con Apache Commons ZipFile (ZIP64 completo)
        if (source is RomSourceInput.LocalFile) {
            try {
                return CommonsZipFile.builder().setFile(source.file).get().use { zip ->
                    extractCommonsZip(zip, destDir, runtime)
                }
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                clearExtractedPartialFiles(destDir)
            }
            // Fallback secuencial (si EOCD/directorio central está dañado)
            try {
                return source.file.inputStream().buffered(BUFFER_SIZE).use { stream ->
                    extractZipFromStream(stream, destDir, runtime)
                }
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                clearExtractedPartialFiles(destDir)
            }
            throw wrapArchiveOpenError(source.filename, lastError)
        }

        // Ruta 2 (SAF): SeekableByteChannel directo desde ParcelFileDescriptor (0 bytes de copia intermedia)
        if (source is RomSourceInput.SafUri) {
            val pfd = source.openReadOnlyFd()
            if (pfd != null) {
                try {
                    pfd.use { descriptor ->
                        FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                            CommonsZipFile.builder().setSeekableByteChannel(channel).get().use { zip ->
                                return extractCommonsZip(zip, destDir, runtime)
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    clearExtractedPartialFiles(destDir)
                }
            }
        }

        // Ruta 3: Extracción en streaming (sin copia temporal intermedia)
        try {
            openSourceStream(source).buffered(BUFFER_SIZE).use { stream ->
                val extracted = extractZipFromStream(stream, destDir, runtime)
                if (extracted.isNotEmpty()) return extracted
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            clearExtractedPartialFiles(destDir)
        }

        // Ruta 4 (último recurso): copia temporal + Apache Commons ZipFile
        try {
            onStage(RomPreparationStage.COPYING_FROM_SAF)
            val staged = File(destDir, "_staging_archive.zip")
            onTempArchive(staged)
            copySourceToFile(source, staged)
            onStage(RomPreparationStage.EXTRACTING_ARCHIVE)
            return CommonsZipFile.builder().setFile(staged).get().use { zip ->
                extractCommonsZip(zip, destDir, runtime)
            }
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            throw wrapArchiveOpenError(source.filename, lastError)
        }
    }

    private suspend fun extractSevenZFromSource(
        source: RomSourceInput,
        destDir: File,
        runtime: ResolvedSystemRuntime?,
        onStage: (RomPreparationStage) -> Unit,
        onTempArchive: (File) -> Unit
    ): List<File> {
        if (source is RomSourceInput.LocalFile) {
            return extractSevenZFile(source.file, destDir, runtime)
        }

        if (source is RomSourceInput.SafUri) {
            val pfd = source.openReadOnlyFd()
            if (pfd != null) {
                try {
                    pfd.use { descriptor ->
                        FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                            SevenZFile.builder().setSeekableByteChannel(channel).get().use { sevenZ ->
                                return extractSevenZInstance(sevenZ, destDir, runtime)
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    throw e
                } catch (_: Exception) {
                    clearExtractedPartialFiles(destDir)
                }
            }
        }

        onStage(RomPreparationStage.COPYING_FROM_SAF)
        val staged = File(destDir, "_staging_archive.7z")
        onTempArchive(staged)
        copySourceToFile(source, staged)
        onStage(RomPreparationStage.EXTRACTING_ARCHIVE)
        return extractSevenZFile(staged, destDir, runtime)
    }

    private suspend fun extractCommonsZip(
        zip: CommonsZipFile,
        destDir: File,
        runtime: ResolvedSystemRuntime?
    ): List<File> {
        val candidates = mutableListOf<ArchiveEntryMeta>()
        val entries = zip.entries
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            val cleanPath = normalizeArchiveEntryPath(entry.name) ?: continue
            if (isJunkEntry(cleanPath)) continue
            candidates.add(ArchiveEntryMeta(rawName = entry.name, relativePath = cleanPath, size = entry.size))
            if (candidates.size > maxEntries) {
                throw IllegalStateException("El archivo ZIP contiene demasiados elementos (>$maxEntries).")
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val selected = selectEntriesToExtract(candidates, runtime)
        val extracted = mutableListOf<File>()
        var totalWritten = 0L

        for (meta in selected) {
            coroutineContext.ensureActive()
            val zipEntry = zip.getEntry(meta.rawName) ?: continue
            val targetFile = resolveSafeChild(destDir, meta.relativePath)
            targetFile.parentFile?.mkdirs()
            zip.getInputStream(zipEntry).use { input ->
                totalWritten = writeStreamWithLimit(input, targetFile, totalWritten)
            }
            extracted.add(targetFile)
        }
        return extracted
    }

    private suspend fun extractZipFromStream(
        inputStream: BufferedInputStream,
        destDir: File,
        runtime: ResolvedSystemRuntime?
    ): List<File> {
        val extracted = mutableListOf<File>()
        var totalWritten = 0L
        var entryCount = 0

        ZipArchiveInputStream(inputStream, "UTF-8", true, true).use { zis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) continue
                val cleanPath = normalizeArchiveEntryPath(entry.name) ?: continue
                if (isJunkEntry(cleanPath)) continue
                entryCount++
                if (entryCount > maxEntries) {
                    throw IllegalStateException("El archivo ZIP contiene demasiados elementos (>$maxEntries).")
                }
                if (isNonRomMetadata(cleanPath) && runtime != null) continue
                val targetFile = resolveSafeChild(destDir, cleanPath)
                targetFile.parentFile?.mkdirs()
                totalWritten = writeStreamWithLimit(zis, targetFile, totalWritten)
                extracted.add(targetFile)
            }
        }
        return extracted
    }

    private suspend fun extractSevenZFile(
        archiveFile: File,
        destDir: File,
        runtime: ResolvedSystemRuntime?
    ): List<File> {
        val candidates = mutableListOf<ArchiveEntryMeta>()
        SevenZFile.builder().setFile(archiveFile).get().use { sevenZ ->
            for (entry in sevenZ.entries) {
                if (entry.isDirectory || !entry.hasStream()) continue
                val cleanPath = normalizeArchiveEntryPath(entry.name) ?: continue
                if (isJunkEntry(cleanPath)) continue
                candidates.add(ArchiveEntryMeta(rawName = entry.name, relativePath = cleanPath, size = entry.size))
                if (candidates.size > maxEntries) {
                    throw IllegalStateException("El archivo 7z contiene demasiados elementos (>$maxEntries).")
                }
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val selectedNames = selectEntriesToExtract(candidates, runtime).map { it.rawName }.toSet()
        val pathMap = candidates.associate { it.rawName to it.relativePath }
        val extracted = mutableListOf<File>()
        var totalWritten = 0L

        SevenZFile.builder().setFile(archiveFile).get().use { sevenZ ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = sevenZ.nextEntry ?: break
                if (entry.isDirectory || !entry.hasStream()) continue
                if (entry.name !in selectedNames) continue
                val relPath = pathMap[entry.name] ?: continue
                val targetFile = resolveSafeChild(destDir, relPath)
                targetFile.parentFile?.mkdirs()
                sevenZ.getInputStream(entry).use { input ->
                    totalWritten = writeStreamWithLimit(input, targetFile, totalWritten)
                }
                extracted.add(targetFile)
            }
        }
        return extracted
    }

    private suspend fun extractSevenZInstance(
        sevenZ: SevenZFile,
        destDir: File,
        runtime: ResolvedSystemRuntime?
    ): List<File> {
        val candidates = mutableListOf<ArchiveEntryMeta>()
        for (entry in sevenZ.entries) {
            if (entry.isDirectory || !entry.hasStream()) continue
            val cleanPath = normalizeArchiveEntryPath(entry.name) ?: continue
            if (isJunkEntry(cleanPath)) continue
            candidates.add(ArchiveEntryMeta(rawName = entry.name, relativePath = cleanPath, size = entry.size))
            if (candidates.size > maxEntries) {
                throw IllegalStateException("El archivo 7z contiene demasiados elementos (>$maxEntries).")
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val selectedNames = selectEntriesToExtract(candidates, runtime).map { it.rawName }.toSet()
        val pathMap = candidates.associate { it.rawName to it.relativePath }
        val extracted = mutableListOf<File>()
        var totalWritten = 0L

        while (true) {
            coroutineContext.ensureActive()
            val entry = sevenZ.nextEntry ?: break
            if (entry.isDirectory || !entry.hasStream()) continue
            if (entry.name !in selectedNames) continue
            val relPath = pathMap[entry.name] ?: continue
            val targetFile = resolveSafeChild(destDir, relPath)
            targetFile.parentFile?.mkdirs()
            sevenZ.getInputStream(entry).use { input ->
                totalWritten = writeStreamWithLimit(input, targetFile, totalWritten)
            }
            extracted.add(targetFile)
        }
        return extracted
    }

    private fun clearExtractedPartialFiles(destDir: File) {
        destDir.listFiles()?.forEach { child ->
            if (!child.name.startsWith("_staging_archive")) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    private fun wrapArchiveOpenError(filename: String, cause: Throwable?): IllegalStateException {
        val detail = cause?.message?.takeIf { it.isNotBlank() } ?: "formato no reconocido o archivo incompleto"
        return IllegalStateException(
            "No se pudo descomprimir $filename ($detail). Si el archivo quedó dañado o es muy grande, bórralo y descarga otra versión (para PS2 se recomienda .chd).",
            cause
        )
    }

    private suspend fun writeStreamWithLimit(
        input: InputStream,
        targetFile: File,
        initialTotalWritten: Long
    ): Long {
        var totalWritten = initialTotalWritten
        BufferedOutputStream(FileOutputStream(targetFile), BUFFER_SIZE).use { out ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                totalWritten += read
                if (totalWritten > maxExtractedBytes) {
                    throw IllegalStateException("La extracción excede el límite seguro (${maxExtractedBytes / (1024 * 1024)} MB).")
                }
                out.write(buffer, 0, read)
            }
        }
        return totalWritten
    }

    private fun selectEntriesToExtract(
        candidates: List<ArchiveEntryMeta>,
        runtime: ResolvedSystemRuntime?
    ): List<ArchiveEntryMeta> {
        val hasMultiFileDisc = candidates.any { meta ->
            ResolvedSystemRuntime.extractExtension(meta.relativePath) in MULTI_FILE_DISC_DESCRIPTORS
        }
        if (hasMultiFileDisc) {
            return candidates
        }

        val preferred = selectPrimaryCandidate(candidates, runtime)
        return listOf(preferred)
    }

    private fun selectPrimaryCandidate(
        candidates: List<ArchiveEntryMeta>,
        runtime: ResolvedSystemRuntime?
    ): ArchiveEntryMeta {
        val sorted = candidates.sortedWith(
            compareBy<ArchiveEntryMeta>(
                { descriptorPriority(it.relativePath) },
                { runtime?.extensionPriority(it.relativePath) ?: Int.MAX_VALUE },
                { if (isNonRomMetadata(it.relativePath)) 1 else 0 },
                { -(it.size.coerceAtLeast(0L)) }
            )
        )
        return sorted.first()
    }

    private fun selectPrimaryRomFile(
        files: List<File>,
        runtime: ResolvedSystemRuntime?
    ): File {
        return files.minWith(
            compareBy<File>(
                { descriptorPriority(it.name) },
                { runtime?.extensionPriority(it.name) ?: Int.MAX_VALUE },
                { if (isNonRomMetadata(it.name)) 1 else 0 },
                { -it.length() }
            )
        )
    }

    private fun evictCacheIfNeeded(protectedDir: File?) {
        if (!cacheRootDir.exists()) return
        val entries = cacheRootDir.listFiles()?.filter { it.isDirectory } ?: return
        val sized = entries.map { dir -> Triple(dir, dir.lastModified(), computeDirectorySize(dir)) }
        var totalSize = sized.sumOf { it.third }
        if (totalSize <= maxCacheBytes) return

        val protectedCanonical = protectedDir?.canonicalPath
        for ((dir, _, size) in sized.sortedBy { it.second }) {
            if (totalSize <= maxCacheBytes) break
            if (protectedCanonical != null && dir.canonicalPath == protectedCanonical) continue
            if (dir.deleteRecursively()) {
                totalSize -= size
            }
        }
    }

    private fun computeDirectorySize(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) total += file.length()
        }
        return total
    }

    private fun buildCacheKey(
        consoleId: String,
        source: RomSourceInput,
        shouldExtract: Boolean
    ): String {
        val raw = "${consoleId.lowercase()}|${source.cacheIdentity}|${source.filename}|${source.sizeBytes}|$shouldExtract"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private data class ArchiveEntryMeta(
        val rawName: String,
        val relativePath: String,
        val size: Long
    )

    companion object {
        private const val READY_MARKER_NAME = ".vmb-ready.json"
        private const val BUFFER_SIZE = 128 * 1024
        private const val SNIFF_HEADER_BYTES = 0x8010 // 32 KiB + 16 bytes (alcanza firma ISO9660 CD001 en 0x8001)
        const val DEFAULT_MAX_CACHE_BYTES: Long = 8L * 1024L * 1024L * 1024L // 8 GiB para copias SAF temporales
        const val DEFAULT_MAX_EXTRACTED_BYTES: Long = 16L * 1024L * 1024L * 1024L // 16 GiB (DVD doble capa PS2/Wii/Switch)
        const val DEFAULT_MAX_ENTRIES: Int = 512

        private val MULTI_FILE_DISC_DESCRIPTORS = setOf(".m3u", ".cue", ".gdi", ".ccd")
        private val NON_ROM_EXTENSIONS = setOf(".txt", ".nfo", ".md", ".pdf", ".jpg", ".jpeg", ".png", ".webp", ".xml", ".url", ".html", ".htm")

        internal fun detectFormatFromHeader(header: ByteArray, length: Int): DetectedArchiveFormat {
            if (length < 4) return DetectedArchiveFormat.UNKNOWN
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            val b3 = header[3].toInt() and 0xFF

            // ZIP: PK\x03\x04, PK\x05\x06, PK\x07\x08
            if (b0 == 0x50 && b1 == 0x4B && ((b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06) || (b2 == 0x07 && b3 == 0x08))) {
                return DetectedArchiveFormat.ZIP
            }
            // 7-Zip: 37 7A BC AF 27 1C
            if (length >= 6 && b0 == 0x37 && b1 == 0x7A && b2 == 0xBC && b3 == 0xAF &&
                (header[4].toInt() and 0xFF) == 0x27 && (header[5].toInt() and 0xFF) == 0x1C
            ) {
                return DetectedArchiveFormat.SEVEN_Z
            }
            // MAME CHD: "MComprHD"
            if (length >= 8 && String(header, 0, 8, Charsets.US_ASCII) == "MComprHD") {
                return DetectedArchiveFormat.CHD
            }
            // RAR: "Rar!\x1A\x07"
            if (length >= 6 && b0 == 0x52 && b1 == 0x61 && b2 == 0x72 && b3 == 0x21 &&
                (header[4].toInt() and 0xFF) == 0x1A && (header[5].toInt() and 0xFF) == 0x07
            ) {
                return DetectedArchiveFormat.RAR
            }
            // GZIP: 1F 8B
            if (b0 == 0x1F && b1 == 0x8B) {
                return DetectedArchiveFormat.GZIP
            }
            // ISO-9660: "CD001" en offset 0x8001
            if (length >= 0x8006 && String(header, 0x8001, 5, Charsets.US_ASCII) == "CD001") {
                return DetectedArchiveFormat.ISO
            }
            // HTML / página de error devuelta en lugar de archivo binario
            val preview = String(header, 0, minOf(length, 64), Charsets.UTF_8).trimStart().lowercase()
            if (preview.startsWith("<!doctype html") || preview.startsWith("<html") || preview.startsWith("<head")) {
                return DetectedArchiveFormat.HTML_OR_TEXT
            }
            return DetectedArchiveFormat.UNKNOWN
        }

        private fun replaceExtension(filename: String, newExt: String): String {
            val dot = filename.lastIndexOf('.')
            val base = if (dot > 0) filename.substring(0, dot) else filename
            return "$base$newExt"
        }

        private fun descriptorPriority(path: String): Int {
            return when (ResolvedSystemRuntime.extractExtension(path)) {
                ".m3u" -> 0
                ".cue" -> 1
                ".gdi" -> 2
                ".ccd" -> 3
                else -> 10
            }
        }

        private fun isNonRomMetadata(path: String): Boolean {
            return ResolvedSystemRuntime.extractExtension(path) in NON_ROM_EXTENSIONS
        }

        internal fun isNonRomMetadataPublic(path: String): Boolean = isNonRomMetadata(path)

        private fun isJunkEntry(relativePath: String): Boolean {
            val segments = relativePath.split('/')
            val name = segments.lastOrNull().orEmpty()
            return segments.any { it.equals("__MACOSX", ignoreCase = true) } ||
                name.startsWith("._") ||
                name.equals(".DS_Store", ignoreCase = true) ||
                name.equals("Thumbs.db", ignoreCase = true)
        }

        internal fun isJunkEntryPublic(relativePath: String): Boolean = isJunkEntry(relativePath)

        internal fun normalizeArchiveEntryPath(rawName: String): String? {
            val normalized = rawName.replace('\\', '/').trim()
            if (normalized.isEmpty()) return null
            if (normalized.startsWith("/") || Regex("^[a-zA-Z]:").containsMatchIn(normalized)) {
                throw SecurityException("Ruta absoluta no permitida en archivo comprimido: $rawName")
            }
            val segments = normalized.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return null
            if (segments.any { it == ".." || it == "." }) {
                throw SecurityException("Intento de path traversal (Zip Slip) bloqueado: $rawName")
            }
            return segments.joinToString("/")
        }

        internal fun resolveSafeChild(parentDir: File, relativePath: String): File {
            val clean = normalizeArchiveEntryPath(relativePath)
                ?: throw SecurityException("Ruta relativa inválida: $relativePath")
            val parentCanonical = parentDir.canonicalFile
            val targetCanonical = File(parentCanonical, clean).canonicalFile
            val prefix = parentCanonical.path + File.separator
            if (!targetCanonical.path.startsWith(prefix)) {
                throw SecurityException("Ruta fuera del directorio destino bloqueada (Zip Slip): $relativePath")
            }
            return targetCanonical
        }

        private fun sanitizeFilename(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            val cleaned = base.replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "_").trim('.')
            return cleaned.ifEmpty { "rom.bin" }
        }
    }
}
