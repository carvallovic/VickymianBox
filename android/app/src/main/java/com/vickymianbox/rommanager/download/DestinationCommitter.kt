package com.vickymianbox.rommanager.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class CommitResult(
    val displayPath: String,
    val destinationUri: String
)

object DestinationCommitter {
    fun sanitizeFilename(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "_").trim('.')
        return cleaned.ifEmpty { "juego_descargado.bin" }
    }

    fun sanitizeFolderSegment(folder: String?): String {
        if (folder.isNullOrBlank()) return ""
        return folder.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
    }

    private fun findOrCreateSubdir(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.listFiles().firstOrNull {
            it.isDirectory && it.name.equals(name, ignoreCase = true)
        }
        return existing ?: parent.createDirectory(name)
            ?: throw IllegalStateException("No se pudo crear la subcarpeta '$name' en la carpeta seleccionada.")
    }

    fun commitFile(
        context: Context,
        sourceFile: File,
        desiredFilename: String,
        safTreeUriString: String?,
        consoleFolder: String? = null
    ): CommitResult {
        val safeName = sanitizeFilename(desiredFilename)
        val safeConsole = sanitizeFolderSegment(consoleFolder)

        if (!safTreeUriString.isNullOrBlank()) {
            val treeUri = Uri.parse(safTreeUriString)
            val treeDir = DocumentFile.fromTreeUri(context, treeUri)
            if (treeDir != null && treeDir.canWrite()) {
                val (targetDir, relativePrefix) = if (safeConsole.isNotEmpty()) {
                    val rootName = treeDir.name.orEmpty()
                    when {
                        rootName.equals(safeConsole, ignoreCase = true) -> {
                            treeDir to "${rootName.ifBlank { safeConsole }}/"
                        }
                        rootName.equals("roms", ignoreCase = true) -> {
                            findOrCreateSubdir(treeDir, safeConsole) to "$rootName/$safeConsole/"
                        }
                        else -> {
                            val romsDir = findOrCreateSubdir(treeDir, "roms")
                            findOrCreateSubdir(romsDir, safeConsole) to
                                "${rootName.ifBlank { "Carpeta elegida" }}/roms/$safeConsole/"
                        }
                    }
                } else {
                    treeDir to "${treeDir.name ?: "Carpeta elegida"}/"
                }

                targetDir.findFile(safeName)?.delete()
                val doc = targetDir.createFile("application/octet-stream", safeName)
                    ?: throw IllegalStateException("No se pudo crear el archivo en la carpeta seleccionada.")
                context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
                } ?: throw IllegalStateException("No se pudo abrir el destino para escribir el archivo.")
                sourceFile.delete()
                return CommitResult(
                    displayPath = "$relativePrefix$safeName",
                    destinationUri = doc.uri.toString()
                )
            }
        }

        val relativeDir = if (safeConsole.isNotEmpty()) {
            "VickymianBox/roms/$safeConsole"
        } else {
            "VickymianBox"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$relativeDir")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se pudo guardar el archivo en Descargas/$relativeDir.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
                } ?: throw IllegalStateException("No se pudo escribir en Descargas/$relativeDir.")
                val finalizeValues = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, finalizeValues, null, null)
                sourceFile.delete()
                return CommitResult(
                    displayPath = "Descargas/$relativeDir/$safeName",
                    destinationUri = uri.toString()
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                relativeDir
            ).apply { mkdirs() }
            val dest = File(downloadsDir, safeName)
            if (dest.exists()) dest.delete()
            if (!sourceFile.renameTo(dest)) {
                sourceFile.copyTo(dest, overwrite = true)
                sourceFile.delete()
            }
            return CommitResult(
                displayPath = dest.absolutePath,
                destinationUri = Uri.fromFile(dest).toString()
            )
        }
    }
}
