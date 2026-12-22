package com.vickymianbox.rommanager.emulator

import kotlinx.coroutines.ensureActive
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

/**
 * Interfaz enchufable para extracción de archivos RAR (RAR4 y RAR5).
 * En Android utiliza `libarchive` nativo (C/JNI); en tests unitarios JVM puede sustituirse por un doble.
 */
fun interface RarArchiveExtractor {
    suspend fun extract(
        source: RomSourceInput,
        destDir: File,
        runtime: ResolvedSystemRuntime?,
        maxEntries: Int,
        maxExtractedBytes: Long,
        onStage: (RomPreparationStage) -> Unit,
        onTempArchive: (File) -> Unit,
        copySourceToFile: suspend (RomSourceInput, File) -> Unit
    ): List<File>
}

/**
 * Extractor nativo RAR4 y RAR5 basado en `me.zhanghai.android.libarchive`.
 * Soporta lectura directa zero-copy desde archivo local (`readOpenFileName`) y desde SAF (`readOpenFd`),
 * extracción en una sola pasada compatible con archivos RAR5 sólidos, protección Zip-Slip y límites seguros.
 */
object LibarchiveRarExtractor : RarArchiveExtractor {
    private const val BLOCK_SIZE = 64L * 1024L
    private const val BUFFER_SIZE = 128 * 1024

    override suspend fun extract(
        source: RomSourceInput,
        destDir: File,
        runtime: ResolvedSystemRuntime?,
        maxEntries: Int,
        maxExtractedBytes: Long,
        onStage: (RomPreparationStage) -> Unit,
        onTempArchive: (File) -> Unit,
        copySourceToFile: suspend (RomSourceInput, File) -> Unit
    ): List<File> {
        try {
            // Ruta 1: Archivo local directo
            if (source is RomSourceInput.LocalFile) {
                return extractWithArchive(destDir, runtime, maxEntries, maxExtractedBytes) { archive ->
                    Archive.readOpenFileName(archive, source.file.absolutePath.toByteArray(Charsets.UTF_8), BLOCK_SIZE)
                }
            }

            // Ruta 2 (SAF): Descriptor nativo directo (0 bytes de copia intermedia)
            if (source is RomSourceInput.SafUri) {
                val pfd = source.openReadOnlyFd()
                if (pfd != null) {
                    try {
                        return pfd.use { descriptor ->
                            extractWithArchive(destDir, runtime, maxEntries, maxExtractedBytes) { archive ->
                                Archive.readOpenFd(archive, descriptor.fd, BLOCK_SIZE)
                            }
                        }
                    } catch (e: SecurityException) {
                        throw e
                    } catch (_: Exception) {
                        // Limpiar restos parciales y reintentar con copia temporal
                        destDir.listFiles()?.forEach { child ->
                            if (!child.name.startsWith("_staging_archive")) {
                                runCatching { child.deleteRecursively() }
                            }
                        }
                    }
                }
            }

            // Ruta 3 (respaldo): copia temporal + lectura nativa por archivo
            onStage(RomPreparationStage.COPYING_FROM_SAF)
            val staged = File(destDir, "_staging_archive.rar")
            onTempArchive(staged)
            copySourceToFile(source, staged)
            onStage(RomPreparationStage.EXTRACTING_ARCHIVE)
            return extractWithArchive(destDir, runtime, maxEntries, maxExtractedBytes) { archive ->
                Archive.readOpenFileName(archive, staged.absolutePath.toByteArray(Charsets.UTF_8), BLOCK_SIZE)
            }
        } catch (e: UnsatisfiedLinkError) {
            throw IllegalStateException(
                "El motor nativo para descomprimir RAR no está disponible en este entorno.",
                e
            )
        }
    }

    private suspend fun extractWithArchive(
        destDir: File,
        runtime: ResolvedSystemRuntime?,
        maxEntries: Int,
        maxExtractedBytes: Long,
        opener: (Long) -> Unit
    ): List<File> {
        val archive = Archive.readNew()
        if (archive == 0L) {
            throw IllegalStateException("No se pudo inicializar el motor nativo de descompresión RAR.")
        }
        val extracted = mutableListOf<File>()
        try {
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatRar(archive)
            Archive.readSupportFormatRar5(archive)
            opener(archive)

            val readBuffer = ByteBuffer.allocate(BUFFER_SIZE)
            var entryCount = 0
            var totalWritten = 0L

            while (true) {
                coroutineContext.ensureActive()
                val entry = Archive.readNextHeader(archive)
                if (entry == 0L) break

                if (ArchiveEntry.isEncrypted(entry)) {
                    throw IllegalStateException(
                        "Este archivo RAR está protegido con contraseña. Descomprímelo primero o descarga una versión sin contraseña."
                    )
                }

                val fileType = ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT
                val rawName = ArchiveEntry.pathnameUtf8(entry)
                    ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
                    ?: ""

                if (fileType == ArchiveEntry.AE_IFDIR || rawName.endsWith("/") || rawName.endsWith("\\")) {
                    Archive.readDataSkip(archive)
                    continue
                }

                val cleanPath = RomExtractor.normalizeArchiveEntryPath(rawName)
                if (cleanPath == null || RomExtractor.isJunkEntryPublic(cleanPath)) {
                    Archive.readDataSkip(archive)
                    continue
                }

                entryCount++
                if (entryCount > maxEntries) {
                    throw IllegalStateException("El archivo RAR contiene demasiados elementos (>$maxEntries).")
                }

                if (runtime != null && RomExtractor.isNonRomMetadataPublic(cleanPath)) {
                    Archive.readDataSkip(archive)
                    continue
                }

                val targetFile = RomExtractor.resolveSafeChild(destDir, cleanPath)
                targetFile.parentFile?.mkdirs()

                BufferedOutputStream(FileOutputStream(targetFile), BUFFER_SIZE).use { out ->
                    while (true) {
                        coroutineContext.ensureActive()
                        readBuffer.clear()
                        Archive.readData(archive, readBuffer)
                        val bytesRead = readBuffer.position()
                        if (bytesRead <= 0) break
                        totalWritten += bytesRead
                        if (totalWritten > maxExtractedBytes) {
                            throw IllegalStateException(
                                "La extracción RAR excede el límite seguro (${maxExtractedBytes / (1024 * 1024)} MB)."
                            )
                        }
                        out.write(readBuffer.array(), 0, bytesRead)
                    }
                }
                extracted.add(targetFile)
            }
            return extracted
        } finally {
            runCatching { Archive.readClose(archive) }
            runCatching { Archive.readFree(archive) }
        }
    }
}
