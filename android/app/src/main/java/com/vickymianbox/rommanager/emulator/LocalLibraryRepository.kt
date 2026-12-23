package com.vickymianbox.rommanager.emulator

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.DownloadStatus
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.GameGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.Normalizer

@Serializable
enum class LocalRomSource {
    DOWNLOADED,
    SCANNED_FOLDER
}

@Serializable
data class LocalRomEntry(
    val id: String,
    val gameId: String = "",
    val consoleId: String,
    val title: String,
    val filename: String,
    val sourceUri: String,
    val displayPath: String = "",
    val sizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long? = null,
    val coverPath: String? = null,
    val sourceKind: LocalRomSource = LocalRomSource.DOWNLOADED,
    val extractedRomPath: String? = null,
    val extractedDirPath: String? = null
) {
    fun hasReadyExtractedRom(): Boolean {
        val path = extractedRomPath ?: return false
        val file = File(path)
        return file.exists() && file.isFile && file.length() > 0L
    }
}

data class LocalScanSummary(
    val totalCount: Int,
    val addedCount: Int,
    val removedCount: Int,
    val scannedSources: Int
)

data class RomLaunchPlan(
    val entry: LocalRomEntry,
    val prepared: PreparedRomResult,
    val runtime: ResolvedSystemRuntime?,
    val biosStatus: List<BiosFileStatus>,
    val savesDir: File,
    val statesDir: File,
    val biosDir: File
) {
    val missingRequiredBios: List<BiosFileStatus>
        get() = biosStatus.filter { it.requirement.required && !it.isReady }
}

/**
 * Índice rápido en memoria para consultar en O(1) si un juego/grupo del catálogo ya está disponible localmente.
 */
class LocalLibraryIndex(
    val entries: List<LocalRomEntry>,
    private val runtimeRegistry: SystemRuntimeRegistry
) {
    private val byGameId: Map<String, LocalRomEntry>
    private val byConsoleAndFilename: Map<Pair<String, String>, LocalRomEntry>
    private val byConsoleAndStem: Map<Pair<String, String>, LocalRomEntry>
    private val byFilenameOnly: Map<String, LocalRomEntry>

    init {
        val gameMap = HashMap<String, LocalRomEntry>(entries.size)
        val fileMap = HashMap<String, LocalRomEntry>(entries.size)
        val consoleFileMap = HashMap<Pair<String, String>, LocalRomEntry>(entries.size)
        val consoleStemMap = HashMap<Pair<String, String>, LocalRomEntry>(entries.size)

        for (entry in entries) {
            if (entry.gameId.isNotBlank()) {
                gameMap.putIfAbsent(entry.gameId, entry)
            }
            val canonicalConsole = runtimeRegistry.canonicalConsoleId(entry.consoleId)
            val normFile = normalizeFilename(entry.filename)
            val normStem = normalizeStem(entry.filename)
            if (normFile.isNotEmpty()) {
                consoleFileMap.putIfAbsent(canonicalConsole to normFile, entry)
                fileMap.putIfAbsent(normFile, entry)
            }
            if (normStem.isNotEmpty()) {
                consoleStemMap.putIfAbsent(canonicalConsole to normStem, entry)
            }
        }

        byGameId = gameMap
        byConsoleAndFilename = consoleFileMap
        byConsoleAndStem = consoleStemMap
        byFilenameOnly = fileMap
    }

    fun findForGame(game: GameEntry): LocalRomEntry? {
        if (game.id.isNotBlank()) {
            byGameId[game.id]?.let { return it }
        }
        val canonicalConsole = runtimeRegistry.canonicalConsoleId(game.consoleId)
        val candidates = listOf(
            game.downloadFilename,
            game.file.substringAfterLast('/').substringAfterLast('\\')
        ).filter { it.isNotBlank() }

        for (candidate in candidates) {
            val normFile = normalizeFilename(candidate)
            if (normFile.isNotEmpty()) {
                byConsoleAndFilename[canonicalConsole to normFile]?.let { return it }
            }
            val normStem = normalizeStem(candidate)
            if (normStem.isNotEmpty()) {
                byConsoleAndStem[canonicalConsole to normStem]?.let { return it }
            }
            if (normFile.isNotEmpty()) {
                val fallback = byFilenameOnly[normFile]
                if (fallback != null && (fallback.consoleId == "otros" || fallback.consoleId.isBlank())) {
                    return fallback
                }
            }
        }
        return null
    }

    fun findForGroup(group: GameGroup): LocalRomEntry? {
        for (variant in group.variants) {
            findForGame(variant)?.let { return it }
        }
        return null
    }

    fun findAllForGroup(group: GameGroup): Map<String, LocalRomEntry> {
        val result = linkedMapOf<String, LocalRomEntry>()
        for (variant in group.variants) {
            findForGame(variant)?.let { result[variant.id] = it }
        }
        return result
    }

    companion object {
        fun normalizeFilename(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            return Normalizer.normalize(base, Normalizer.Form.NFKC).lowercase()
        }

        fun normalizeStem(name: String): String {
            val file = normalizeFilename(name)
            val dot = file.lastIndexOf('.')
            return if (dot > 0) file.substring(0, dot).trim() else file
        }
    }
}

class LocalLibraryRepository(
    private val context: Context?,
    private val indexFile: File,
    val runtimeRegistry: SystemRuntimeRegistry,
    val storageLayout: VickymianStorageLayout,
    val romExtractor: RomExtractor
) {
    constructor(
        context: Context,
        runtimeRegistry: SystemRuntimeRegistry,
        storageLayout: VickymianStorageLayout,
        romExtractor: RomExtractor
    ) : this(
        context = context.applicationContext,
        indexFile = File(File(context.filesDir, "local-library").apply { mkdirs() }, "index.json"),
        runtimeRegistry = runtimeRegistry,
        storageLayout = storageLayout,
        romExtractor = romExtractor
    )

    @Serializable
    private data class StoredLibrary(
        val version: Int = 1,
        val entries: List<LocalRomEntry> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val _entries = MutableStateFlow<List<LocalRomEntry>>(loadFromDisk())
    val entries: StateFlow<List<LocalRomEntry>> = _entries.asStateFlow()

    private fun loadFromDisk(): List<LocalRomEntry> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<StoredLibrary>(indexFile.readText(Charsets.UTF_8)).entries
        }.getOrDefault(emptyList())
    }

    private fun persistLocked(entries: List<LocalRomEntry>) {
        indexFile.parentFile?.mkdirs()
        val tmp = File(indexFile.parentFile, "${indexFile.name}.tmp")
        tmp.writeText(json.encodeToString(StoredLibrary(entries = entries)), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }

    fun buildIndex(entries: List<LocalRomEntry> = _entries.value): LocalLibraryIndex {
        return LocalLibraryIndex(entries, runtimeRegistry)
    }

    @Synchronized
    fun registerDownloadedRom(record: DownloadRecord, coverPath: String? = null): LocalRomEntry? {
        if (record.status != DownloadStatus.COMPLETED || record.destinationUri.isBlank()) return null
        val canonicalConsole = resolveConsoleId(record.consoleId, record.destinationDisplay)
        val entryId = buildEntryId(canonicalConsole, record.filename, record.destinationUri)
        val existing = _entries.value.firstOrNull {
            (record.gameId.isNotBlank() && it.gameId == record.gameId) ||
                it.sourceUri == record.destinationUri ||
                it.id == entryId
        }
        val sameSource = existing != null &&
            existing.sourceUri == record.destinationUri &&
            (existing.sizeBytes <= 0L || record.totalBytes <= 0L || existing.sizeBytes == record.totalBytes)
        val nextEntry = LocalRomEntry(
            id = existing?.id ?: entryId,
            gameId = record.gameId.ifBlank { existing?.gameId.orEmpty() },
            consoleId = canonicalConsole,
            title = record.name.ifBlank { titleFromFilename(record.filename) },
            filename = record.filename,
            sourceUri = record.destinationUri,
            displayPath = record.destinationDisplay.ifBlank { existing?.displayPath.orEmpty() },
            sizeBytes = record.totalBytes.takeIf { it > 0L } ?: record.downloadedBytes,
            addedAt = existing?.addedAt ?: record.createdAt,
            lastPlayedAt = existing?.lastPlayedAt,
            coverPath = coverPath ?: existing?.coverPath,
            sourceKind = LocalRomSource.DOWNLOADED,
            extractedRomPath = if (sameSource) existing?.extractedRomPath else null,
            extractedDirPath = if (sameSource) existing?.extractedDirPath else null
        )

        val updated = (_entries.value.filterNot {
            it.id == nextEntry.id ||
                it.sourceUri == nextEntry.sourceUri ||
                (nextEntry.gameId.isNotBlank() && it.gameId == nextEntry.gameId)
        } + nextEntry).sortedByDescending { it.lastPlayedAt ?: it.addedAt }

        _entries.value = updated
        persistLocked(updated)
        return nextEntry
    }

    @Synchronized
    fun reconcileCompletedDownloads(downloads: List<DownloadRecord>) {
        val completed = downloads.filter { it.status == DownloadStatus.COMPLETED && it.destinationUri.isNotBlank() }
        if (completed.isEmpty()) return
        for (record in completed) {
            registerDownloadedRom(record)
        }
    }

    @Synchronized
    fun updateEntryCover(entryId: String, coverPath: String) {
        val current = _entries.value
        val updated = current.map { if (it.id == entryId) it.copy(coverPath = coverPath) else it }
        if (updated != current) {
            _entries.value = updated
            persistLocked(updated)
        }
    }

    @Synchronized
    fun markPlayed(entryId: String, timestampMs: Long = System.currentTimeMillis()) {
        val current = _entries.value
        val updated = current
            .map { if (it.id == entryId) it.copy(lastPlayedAt = timestampMs) else it }
            .sortedByDescending { it.lastPlayedAt ?: it.addedAt }
        _entries.value = updated
        persistLocked(updated)
    }

    @Synchronized
    fun updateEntryExtractedRom(entryId: String, romPath: String?, dirPath: String?) {
        val current = _entries.value
        val updated = current.map {
            if (it.id == entryId) it.copy(extractedRomPath = romPath, extractedDirPath = dirPath) else it
        }
        if (updated != current) {
            _entries.value = updated
            persistLocked(updated)
        }
    }

    @Synchronized
    fun clearAllExtractedRomPaths() {
        val current = _entries.value
        val updated = current.map {
            if (it.extractedRomPath != null || it.extractedDirPath != null) {
                it.copy(extractedRomPath = null, extractedDirPath = null)
            } else {
                it
            }
        }
        if (updated != current) {
            _entries.value = updated
            persistLocked(updated)
        }
    }

    @Synchronized
    fun removeEntry(entryId: String) {
        val removed = _entries.value.firstOrNull { it.id == entryId }
        val updated = _entries.value.filterNot { it.id == entryId }
        _entries.value = updated
        persistLocked(updated)
        removed?.extractedDirPath?.let { deleteIfInsideExtractedRoot(File(it)) }
    }

    private fun deleteIfInsideExtractedRoot(dir: File) {
        runCatching {
            val rootCanonical = storageLayout.extractedRomsRootDir.canonicalFile
            val targetCanonical = dir.canonicalFile
            val prefix = rootCanonical.path + File.separator
            if (targetCanonical.path.startsWith(prefix) && targetCanonical.exists()) {
                targetCanonical.deleteRecursively()
            }
        }
    }

    suspend fun scanLocalFolders(
        downloadTreeUri: String?,
        localRomsTreeUri: String?
    ): LocalScanSummary = withContext(Dispatchers.IO) {
        storageLayout.ensureBaseDirectories()
        val discovered = linkedMapOf<String, LocalRomEntry>()
        var scannedSources = 0

        // 1. Escanear directorio modular interno roms/<consola>/
        if (storageLayout.romsRootDir.exists() && storageLayout.romsRootDir.isDirectory) {
            scannedSources++
            scanLocalFileRoot(storageLayout.romsRootDir, discovered)
        }

        // 2. Escanear carpetas SAF configuradas (descargas + carpeta local opcional)
        val appContext = context
        if (appContext != null) {
            val safUris = listOfNotNull(
                downloadTreeUri?.takeIf { it.isNotBlank() },
                localRomsTreeUri?.takeIf { it.isNotBlank() }
            ).distinct()

            for (uriStr in safUris) {
                val rootDoc = runCatching {
                    DocumentFile.fromTreeUri(appContext, Uri.parse(uriStr))
                }.getOrNull() ?: continue
                if (!rootDoc.exists() || !rootDoc.isDirectory) continue
                scannedSources++
                scanSafRoot(rootDoc, discovered)
            }
        }

        // 3. Reconciliar con entradas existentes
        val previous = _entries.value
        val previousByUri = previous.associateBy { it.sourceUri }
        val keptDownloaded = previous.filter { entry ->
            entry.sourceKind == LocalRomSource.DOWNLOADED &&
                (entry.hasReadyExtractedRom() || isSourceAccessible(entry.sourceUri))
        }

        val mergedByUri = linkedMapOf<String, LocalRomEntry>()
        for (item in keptDownloaded) {
            mergedByUri[item.sourceUri] = item
        }

        var added = 0
        for ((uri, scanned) in discovered) {
            val prev = previousByUri[uri]
            if (prev != null) {
                mergedByUri[uri] = prev.copy(
                    consoleId = if (prev.consoleId == "otros") scanned.consoleId else prev.consoleId,
                    sizeBytes = scanned.sizeBytes.takeIf { it > 0L } ?: prev.sizeBytes,
                    displayPath = scanned.displayPath.ifBlank { prev.displayPath }
                )
            } else {
                mergedByUri[uri] = scanned
                added++
            }
        }

        val finalList = mergedByUri.values.sortedByDescending { it.lastPlayedAt ?: it.addedAt }
        val removed = (previous.size - finalList.count { it.sourceUri in previousByUri }).coerceAtLeast(0)

        synchronized(this@LocalLibraryRepository) {
            _entries.value = finalList
            persistLocked(finalList)
        }

        LocalScanSummary(
            totalCount = finalList.size,
            addedCount = added,
            removedCount = removed,
            scannedSources = scannedSources
        )
    }

    internal fun scanLocalFileRoot(
        romsRoot: File,
        outByUri: MutableMap<String, LocalRomEntry>
    ) {
        val children = romsRoot.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                val runtime = runtimeRegistry.inferConsoleFromFolderName(child.name)
                val consoleId = runtime?.canonicalId ?: SystemRuntimeRegistry.normalizeKey(child.name).ifEmpty { "otros" }
                scanLocalConsoleFileDir(child, consoleId, runtime, outByUri)
            }
        }
    }

    private fun scanLocalConsoleFileDir(
        dir: File,
        consoleId: String,
        runtime: ResolvedSystemRuntime?,
        outByUri: MutableMap<String, LocalRomEntry>,
        depth: Int = 0
    ) {
        if (depth > 2) return
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.name.startsWith(".")) continue
            if (file.isDirectory) {
                scanLocalConsoleFileDir(file, consoleId, runtime, outByUri, depth + 1)
                continue
            }
            if (!file.isFile || file.length() <= 0L) continue
            if (!isCandidateRomFile(file.name, runtime)) continue

            val sourceUri = file.toURI().toString()
            outByUri[sourceUri] = LocalRomEntry(
                id = buildEntryId(consoleId, file.name, sourceUri),
                consoleId = consoleId,
                title = titleFromFilename(file.name),
                filename = file.name,
                sourceUri = sourceUri,
                displayPath = "${storageLayout.config.romsDir}/$consoleId/${file.name}",
                sizeBytes = file.length(),
                addedAt = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                sourceKind = LocalRomSource.SCANNED_FOLDER
            )
        }
    }

    private fun scanSafRoot(
        rootDoc: DocumentFile,
        outByUri: MutableMap<String, LocalRomEntry>
    ) {
        val rootName = rootDoc.name.orEmpty()
        val directConsole = runtimeRegistry.inferConsoleFromFolderName(rootName)
        if (directConsole != null) {
            scanSafConsoleDir(rootDoc, directConsole.canonicalId, directConsole, rootName, outByUri)
            return
        }

        val romsSubdir = rootDoc.listFiles().firstOrNull {
            it.isDirectory && it.name.equals(storageLayout.config.romsDir, ignoreCase = true)
        }
        val scanTarget = romsSubdir ?: rootDoc
        val basePrefix = if (romsSubdir != null) "${rootName.ifBlank { "SAF" }}/${romsSubdir.name}" else rootName.ifBlank { "SAF" }

        for (child in scanTarget.listFiles()) {
            val childName = child.name ?: continue
            if (childName.startsWith(".")) continue
            if (child.isDirectory) {
                val runtime = runtimeRegistry.inferConsoleFromFolderName(childName) ?: continue
                scanSafConsoleDir(child, runtime.canonicalId, runtime, "$basePrefix/$childName", outByUri)
            }
        }
    }

    private fun scanSafConsoleDir(
        dir: DocumentFile,
        consoleId: String,
        runtime: ResolvedSystemRuntime,
        pathPrefix: String,
        outByUri: MutableMap<String, LocalRomEntry>,
        depth: Int = 0
    ) {
        if (depth > 1) return
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                scanSafConsoleDir(child, consoleId, runtime, "$pathPrefix/$name", outByUri, depth + 1)
                continue
            }
            if (!child.isFile) continue
            if (!isCandidateRomFile(name, runtime)) continue

            val uriStr = child.uri.toString()
            outByUri[uriStr] = LocalRomEntry(
                id = buildEntryId(consoleId, name, uriStr),
                consoleId = consoleId,
                title = titleFromFilename(name),
                filename = name,
                sourceUri = uriStr,
                displayPath = "$pathPrefix/$name",
                sizeBytes = child.length().coerceAtLeast(0L),
                addedAt = child.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                sourceKind = LocalRomSource.SCANNED_FOLDER
            )
        }
    }

    suspend fun prepareRomForLaunch(
        entry: LocalRomEntry,
        runtimeOverride: ResolvedSystemRuntime? = null,
        onStage: (RomPreparationStage) -> Unit = {}
    ): RomLaunchPlan = withContext(Dispatchers.IO) {
        val canonicalConsole = runtimeRegistry.canonicalConsoleId(entry.consoleId)
        require(runtimeOverride == null || runtimeOverride.canonicalId == canonicalConsole) {
            "El emulador seleccionado no corresponde a la consola del juego."
        }
        val runtime = runtimeOverride ?: runtimeRegistry.resolve(canonicalConsole)
        val folder = runtime?.storageFolder ?: canonicalConsole
        storageLayout.ensureConsoleDirectories(folder)

        // Ruta instantánea: si este juego ya fue descomprimido anteriormente en almacenamiento persistente,
        // se abre directo sin volver a tocar SAF ni descomprimir.
        val existingExtractedPath = entry.extractedRomPath
        if (!existingExtractedPath.isNullOrBlank()) {
            val extractedFile = File(existingExtractedPath)
            if (extractedFile.exists() && extractedFile.isFile && extractedFile.length() > 0L) {
                val parentDir = entry.extractedDirPath?.let { File(it) } ?: extractedFile.parentFile
                val allFiles = parentDir
                    ?.walkTopDown()
                    ?.filter { it.isFile && !it.name.startsWith(".") }
                    ?.toList()
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOf(extractedFile)
                val biosStatus = runtime?.let { storageLayout.checkBiosStatus(it) }.orEmpty()
                markPlayed(entry.id)
                onStage(RomPreparationStage.READY)
                return@withContext RomLaunchPlan(
                    entry = entry,
                    prepared = PreparedRomResult(
                        romFile = extractedFile,
                        consoleId = canonicalConsole,
                        runtime = runtime,
                        extractedFromArchive = true,
                        copiedFromSafCache = entry.sourceUri.startsWith("content://"),
                        cacheHit = true,
                        allExtractedFiles = allFiles,
                        sizeBytes = extractedFile.length()
                    ),
                    runtime = runtime,
                    biosStatus = biosStatus,
                    savesDir = storageLayout.savesDir(folder),
                    statesDir = storageLayout.statesDir(folder),
                    biosDir = storageLayout.biosDir(folder)
                )
            }
        }

        // Ruta directa zero-copy para emuladores externos (Switch / PS Vita) cuando el ROM ya está
        // descomprimido (.xci/.nsp/.nro) en SAF: evitamos copiar archivos de 4-16 GB a caché temporal.
        if (runtime?.engineType == AndroidEngineType.STANDALONE_INTENT &&
            !runtime.shouldExtractArchive(entry.filename) &&
            entry.sourceUri.startsWith("content://")
        ) {
            val biosStatus = storageLayout.checkBiosStatus(runtime)
            markPlayed(entry.id)
            onStage(RomPreparationStage.READY)
            return@withContext RomLaunchPlan(
                entry = entry,
                prepared = PreparedRomResult(
                    romFile = File(entry.filename),
                    consoleId = canonicalConsole,
                    runtime = runtime,
                    extractedFromArchive = false,
                    copiedFromSafCache = false,
                    cacheHit = true,
                    allExtractedFiles = emptyList(),
                    sizeBytes = entry.sizeBytes
                ),
                runtime = runtime,
                biosStatus = biosStatus,
                savesDir = storageLayout.savesDir(folder),
                statesDir = storageLayout.statesDir(folder),
                biosDir = storageLayout.biosDir(folder)
            )
        }

        val sourceInput = resolveRomSourceInput(entry)
        val prepared = romExtractor.prepareRom(
            source = sourceInput,
            consoleId = canonicalConsole,
            runtime = runtime,
            onStage = onStage
        )

        // Guardar ruta descomprimida persistente para que las siguientes ejecuciones sean instantáneas
        val persistentEntryDir = resolvePersistentEntryDir(prepared.romFile)
        val effectiveEntry = if (persistentEntryDir != null) {
            val romPath = prepared.romFile.absolutePath
            val dirPath = persistentEntryDir.absolutePath
            updateEntryExtractedRom(entry.id, romPath, dirPath)
            entry.copy(extractedRomPath = romPath, extractedDirPath = dirPath)
        } else {
            entry
        }

        val biosStatus = runtime?.let { storageLayout.checkBiosStatus(it) }.orEmpty()
        markPlayed(entry.id)

        RomLaunchPlan(
            entry = effectiveEntry,
            prepared = prepared,
            runtime = runtime,
            biosStatus = biosStatus,
            savesDir = storageLayout.savesDir(folder),
            statesDir = storageLayout.statesDir(folder),
            biosDir = storageLayout.biosDir(folder)
        )
    }

    /**
     * Devuelve el directorio `<extracted-roms>/<consola>/<cacheKey>` dueño del ROM extraído
     * (incluso si el archivo estaba dentro de una subcarpeta del ZIP/RAR).
     */
    private fun resolvePersistentEntryDir(file: File): File? {
        return runCatching {
            val root = storageLayout.extractedRomsRootDir.canonicalFile
            val canonical = file.canonicalFile
            val rel = canonical.relativeToOrNull(root) ?: return null
            val parts = rel.path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
            if (parts.size >= 3) {
                File(File(root, parts[0]), parts[1])
            } else {
                canonical.parentFile?.takeIf { it.canonicalFile.path.startsWith(root.path + File.separator) }
            }
        }.getOrNull()
    }

    private fun resolveRomSourceInput(entry: LocalRomEntry): RomSourceInput {
        val raw = entry.sourceUri
        if (raw.startsWith("content://")) {
            val appContext = context
                ?: throw IllegalStateException("Contexto de Android requerido para leer URI SAF.")
            val uri = Uri.parse(raw)
            val doc = runCatching { DocumentFile.fromSingleUri(appContext, uri) }.getOrNull()
            return RomSourceInput.SafUri(
                context = appContext,
                uri = uri,
                filename = entry.filename.ifBlank { doc?.name ?: "rom.bin" },
                sizeBytes = doc?.length()?.takeIf { it > 0L } ?: entry.sizeBytes,
                lastModifiedMs = doc?.lastModified() ?: entry.addedAt
            )
        }

        val file = if (raw.startsWith("file:")) {
            File(java.net.URI(raw))
        } else {
            File(raw)
        }
        return RomSourceInput.LocalFile(file = file, filename = entry.filename.ifBlank { file.name })
    }

    private fun isSourceAccessible(sourceUri: String): Boolean {
        if (sourceUri.isBlank()) return false
        return if (sourceUri.startsWith("content://")) {
            val appContext = context ?: return true
            runCatching {
                appContext.contentResolver.openAssetFileDescriptor(Uri.parse(sourceUri), "r")?.use { true } ?: false
            }.getOrDefault(false)
        } else {
            val file = runCatching {
                if (sourceUri.startsWith("file:")) File(java.net.URI(sourceUri)) else File(sourceUri)
            }.getOrNull()
            file != null && file.exists() && file.isFile
        }
    }

    private fun resolveConsoleId(consoleId: String, displayPath: String): String {
        if (consoleId.isNotBlank()) return runtimeRegistry.canonicalConsoleId(consoleId)
        val segments = displayPath.replace('\\', '/').split('/').filter { it.isNotBlank() }
        for (segment in segments.dropLast(1).asReversed()) {
            runtimeRegistry.inferConsoleFromFolderName(segment)?.let { return it.canonicalId }
        }
        return "otros"
    }

    private fun isCandidateRomFile(filename: String, runtime: ResolvedSystemRuntime?): Boolean {
        val ext = ResolvedSystemRuntime.extractExtension(filename)
        if (ext.isEmpty()) return false
        if (ext in IGNORED_NON_ROM_EXTENSIONS) return false
        if (runtime != null) {
            return runtime.isRecognizedFile(filename)
        }
        return true
    }

    companion object {
        private val IGNORED_NON_ROM_EXTENSIONS = setOf(
            ".txt", ".nfo", ".md", ".jpg", ".jpeg", ".png", ".webp", ".xml", ".json", ".srm", ".sav", ".state", ".partial", ".tmp"
        )

        fun buildEntryId(consoleId: String, filename: String, sourceUri: String): String {
            val norm = LocalLibraryIndex.normalizeFilename(filename)
            return "$consoleId:$norm:${sourceUri.hashCode()}"
        }

        fun titleFromFilename(filename: String): String {
            val base = filename.substringAfterLast('/').substringAfterLast('\\')
            val dot = base.lastIndexOf('.')
            val stem = if (dot > 0) base.substring(0, dot) else base
            return stem.replace('_', ' ').trim().ifEmpty { base }
        }
    }
}
