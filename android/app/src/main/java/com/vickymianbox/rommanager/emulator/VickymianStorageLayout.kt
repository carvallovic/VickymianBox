package com.vickymianbox.rommanager.emulator

import android.content.Context
import java.io.File
import java.security.MessageDigest

data class BiosFileStatus(
    val requirement: BiosRequirement,
    val file: File,
    val exists: Boolean,
    val md5Actual: String?,
    val md5Matches: Boolean
) {
    val isReady: Boolean
        get() = exists && (requirement.md5.isBlank() || md5Matches)
}

/**
 * Almacenamiento modular compatible entre PC y Android:
 * - roms/<consola>/
 * - bios/<consola>/
 * - saves/<consola>/
 * - states/<consola>/
 * - logs/
 * Además de la caché temporal para descompresión .zip/.7z y acceso SAF.
 */
class VickymianStorageLayout(
    val baseDataDir: File,
    val cacheRootDir: File,
    val config: StorageDirConfig = StorageDirConfig()
) {
    constructor(context: Context, config: StorageDirConfig = StorageDirConfig()) : this(
        baseDataDir = context.getExternalFilesDir(null) ?: context.filesDir,
        cacheRootDir = context.cacheDir,
        config = config
    )

    val romsRootDir: File
        get() = File(baseDataDir, config.romsDir)

    val biosRootDir: File
        get() = File(baseDataDir, config.biosDir)

    val savesRootDir: File
        get() = File(baseDataDir, config.savesDir)

    val statesRootDir: File
        get() = File(baseDataDir, config.statesDir)

    val logsDir: File
        get() = File(baseDataDir, config.logsDir)

    val romExtractCacheDir: File
        get() = File(cacheRootDir, "rom-extract-cache")

    /**
     * Directorio persistente (fuera de cacheDir) para ROMs descomprimidos (.zip/.7z/.rar).
     * Así cada juego se descomprime una sola vez y queda listo para arrancar al instante
     * sin que Android ni la caché LRU borren los archivos extraídos.
     */
    val extractedRomsRootDir: File
        get() = File(baseDataDir, "extracted-roms")

    fun romsDir(consoleFolder: String): File = File(romsRootDir, sanitizeSegment(consoleFolder))

    fun extractedConsoleDir(consoleFolder: String): File = File(extractedRomsRootDir, sanitizeSegment(consoleFolder))

    fun biosDir(consoleFolder: String): File = File(biosRootDir, sanitizeSegment(consoleFolder))

    fun savesDir(consoleFolder: String): File = File(savesRootDir, sanitizeSegment(consoleFolder))

    fun statesDir(consoleFolder: String): File = File(statesRootDir, sanitizeSegment(consoleFolder))

    fun ensureBaseDirectories() {
        romsRootDir.mkdirs()
        biosRootDir.mkdirs()
        savesRootDir.mkdirs()
        statesRootDir.mkdirs()
        logsDir.mkdirs()
        romExtractCacheDir.mkdirs()
        extractedRomsRootDir.mkdirs()
    }

    fun ensureConsoleDirectories(consoleFolder: String) {
        ensureBaseDirectories()
        romsDir(consoleFolder).mkdirs()
        biosDir(consoleFolder).mkdirs()
        savesDir(consoleFolder).mkdirs()
        statesDir(consoleFolder).mkdirs()
    }

    fun checkBiosStatus(runtime: ResolvedSystemRuntime): List<BiosFileStatus> {
        val dir = biosDir(runtime.storageFolder)
        return runtime.spec.bios.map { req ->
            val target = File(dir, req.filename)
            if (!target.exists() || !target.isFile) {
                BiosFileStatus(
                    requirement = req,
                    file = target,
                    exists = false,
                    md5Actual = null,
                    md5Matches = false
                )
            } else {
                val actualMd5 = if (req.md5.isNotBlank()) computeMd5(target) else null
                val matches = req.md5.isBlank() || actualMd5.equals(req.md5, ignoreCase = true)
                BiosFileStatus(
                    requirement = req,
                    file = target,
                    exists = true,
                    md5Actual = actualMd5,
                    md5Matches = matches
                )
            }
        }
    }

    companion object {
        fun sanitizeSegment(segment: String): String {
            val cleaned = segment.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
            return cleaned.ifEmpty { "otros" }
        }

        fun computeMd5(file: File): String {
            val digest = MessageDigest.getInstance("MD5")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
