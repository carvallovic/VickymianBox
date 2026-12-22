package com.vickymianbox.rommanager.emulator

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ConsoleBiosSummary(
    val consoleId: String,
    val consoleName: String,
    val storageFolder: String,
    val items: List<BiosFileStatus>
) {
    val requiredCount: Int get() = items.count { it.requirement.required }
    val requiredReadyCount: Int get() = items.count { it.requirement.required && it.isReady }
    val allRequiredReady: Boolean get() = requiredCount == requiredReadyCount
}

data class BiosImportResult(
    val file: File,
    val md5Actual: String,
    val md5Expected: String,
    val md5Matches: Boolean
)

object BiosManager {
    fun listAllBiosStatuses(
        registry: SystemRuntimeRegistry,
        storageLayout: VickymianStorageLayout,
        includeExternal: Boolean = false
    ): List<ConsoleBiosSummary> {
        return registry.allSystems()
            .filter {
                (if (includeExternal) it.isSupportedOnAndroid else it.isIntegratedOnAndroid) &&
                    it.spec.bios.isNotEmpty()
            }
            .map { runtime ->
                ConsoleBiosSummary(
                    consoleId = runtime.canonicalId,
                    consoleName = runtime.name,
                    storageFolder = runtime.storageFolder,
                    items = storageLayout.checkBiosStatus(runtime)
                )
            }
    }

    suspend fun importBiosFromUri(
        context: Context,
        sourceUri: Uri,
        consoleFolder: String,
        targetFilename: String,
        expectedMd5: String,
        storageLayout: VickymianStorageLayout
    ): BiosImportResult = withContext(Dispatchers.IO) {
        val dir = storageLayout.biosDir(consoleFolder).apply { mkdirs() }
        val safeName = targetFilename.substringAfterLast('/').substringAfterLast('\\').trim()
        require(safeName.isNotEmpty() && !safeName.contains("..")) { "Nombre de BIOS inválido." }

        val targetFile = File(dir, safeName)
        val tmpFile = File(dir, "$safeName.tmp")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            tmpFile.outputStream().buffered().use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        } ?: throw IllegalStateException("No se pudo abrir el archivo BIOS seleccionado.")

        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }

        val actualMd5 = VickymianStorageLayout.computeMd5(targetFile)
        val matches = expectedMd5.isBlank() || actualMd5.equals(expectedMd5, ignoreCase = true)
        BiosImportResult(
            file = targetFile,
            md5Actual = actualMd5,
            md5Expected = expectedMd5,
            md5Matches = matches
        )
    }

    fun deleteBios(file: File): Boolean {
        return runCatching { file.exists() && file.delete() }.getOrDefault(false)
    }
}
