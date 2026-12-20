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

    fun commitFile(
        context: Context,
        sourceFile: File,
        desiredFilename: String,
        safTreeUriString: String?
    ): CommitResult {
        val safeName = sanitizeFilename(desiredFilename)

        if (!safTreeUriString.isNullOrBlank()) {
            val treeUri = Uri.parse(safTreeUriString)
            val treeDir = DocumentFile.fromTreeUri(context, treeUri)
            if (treeDir != null && treeDir.canWrite()) {
                treeDir.findFile(safeName)?.delete()
                val doc = treeDir.createFile("application/octet-stream", safeName)
                    ?: throw IllegalStateException("No se pudo crear el archivo en la carpeta seleccionada.")
                context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
                } ?: throw IllegalStateException("No se pudo abrir el destino para escribir el archivo.")
                sourceFile.delete()
                return CommitResult(
                    displayPath = "${treeDir.name ?: "Carpeta elegida"}/$safeName",
                    destinationUri = doc.uri.toString()
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VickymianBox")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se pudo guardar el archivo en Descargas/VickymianBox.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
                } ?: throw IllegalStateException("No se pudo escribir en Descargas/VickymianBox.")
                val finalizeValues = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, finalizeValues, null, null)
                sourceFile.delete()
                return CommitResult(
                    displayPath = "Descargas/VickymianBox/$safeName",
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
                "VickymianBox"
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
