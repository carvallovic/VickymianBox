package com.vickymianbox.rommanager.emulator

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import com.vickymianbox.rommanager.R
import com.vickymianbox.rommanager.VickymianBoxApplication
import java.io.File
import java.io.FileNotFoundException

class Ps2BiosDocumentsProvider : DocumentsProvider() {
    override fun onCreate(): Boolean = true

    private val app: VickymianBoxApplication
        get() = requireNotNull(context).applicationContext as VickymianBoxApplication

    private val biosDir: File
        get() = app.storageLayout.biosDir("ps2")

    private val allowedNames: Set<String>
        get() = requireNotNull(app.systemRuntimeRegistry.resolve("ps2")).spec.bios.map { it.filename }.toSet()

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        cursor.newRow()
            .add(Root.COLUMN_ROOT_ID, ROOT_ID)
            .add(Root.COLUMN_DOCUMENT_ID, ROOT_ID)
            .add(Root.COLUMN_TITLE, "BIOS PS2 - VickymianBox")
            .add(Root.COLUMN_SUMMARY, "BIOS disponibles en VickymianBox (solo lectura)")
            .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_IS_CHILD)
            .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            .add(Root.COLUMN_MIME_TYPES, "application/octet-stream")
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        if (documentId == ROOT_ID) {
            addRootDocument(cursor)
        } else {
            addFileDocument(cursor, resolveBiosFile(biosDir, allowedNames, documentId))
        }
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        if (parentDocumentId != ROOT_ID) throw FileNotFoundException("Carpeta desconocida: $parentDocumentId")
        val cursor = MatrixCursor(projection ?: DOCUMENT_COLUMNS)
        allowedNames.sorted().forEach { name ->
            val file = biosFileOrNull(biosDir, allowedNames, "$FILE_PREFIX$name")
            if (file != null) addFileDocument(cursor, file)
        }
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        parentDocumentId == ROOT_ID && biosFileOrNull(biosDir, allowedNames, documentId) != null

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Las BIOS se comparten solo para lectura")
        return ParcelFileDescriptor.open(resolveBiosFile(biosDir, allowedNames, documentId), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun addRootDocument(cursor: MatrixCursor) {
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, ROOT_ID)
            .add(Document.COLUMN_DISPLAY_NAME, "BIOS PS2 - VickymianBox")
            .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            .add(Document.COLUMN_FLAGS, 0)
    }

    private fun addFileDocument(cursor: MatrixCursor, file: File) {
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, "$FILE_PREFIX${file.name}")
            .add(Document.COLUMN_DISPLAY_NAME, file.name)
            .add(Document.COLUMN_MIME_TYPE, "application/octet-stream")
            .add(Document.COLUMN_SIZE, file.length())
            .add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            .add(Document.COLUMN_FLAGS, 0)
    }

    companion object {
        private const val ROOT_ID = "ps2_bios"
        private const val FILE_PREFIX = "bios:"
        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )

        internal fun biosFileOrNull(dir: File, allowedNames: Set<String>, documentId: String): File? {
            if (!documentId.startsWith(FILE_PREFIX)) return null
            val name = documentId.removePrefix(FILE_PREFIX)
            if (name !in allowedNames || name != File(name).name || name.contains('/') || name.contains('\\')) return null
            val base = dir.canonicalFile
            val file = File(base, name).canonicalFile
            return file.takeIf { it.parentFile == base && it.name == name && it.isFile }
        }

        private fun resolveBiosFile(dir: File, allowedNames: Set<String>, documentId: String): File =
            biosFileOrNull(dir, allowedNames, documentId)
                ?: throw FileNotFoundException("BIOS no disponible: $documentId")
    }
}
