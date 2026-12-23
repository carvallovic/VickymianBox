package com.vickymianbox.rommanager.emulator

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Serializable
internal data class RomStreamGrant(
    val token: String,
    val sourceUri: String,
    val filename: String,
    val sizeBytes: Long = 0L
)

/**
 * `ContentProvider` de solo lectura (no exportado, `grantUriPermissions="true"`) que entrega
 * descriptores de archivo reales (`ParcelFileDescriptor`) de forma *zero-copy* a emuladores externos
 * como Eden / Citron / Sudachi / Yuzu / Kenji-NX.
 *
 * ¿Por qué es necesario?
 * En Android 11+, los URIs SAF de `com.android.externalstorage.documents/tree/...` que posee
 * VickymianBox NO pueden re-compartirse directamente a otra app mediante `FLAG_GRANT_READ_URI_PERMISSION`,
 * provocando que Eden reciba `SecurityException` y muestre «¡No hay ningún juego ejecutable presente!».
 * Al servir el descriptor desde nuestro propio `ContentProvider` (`${applicationId}.romstream`),
 * Android sí permite otorgar permiso de lectura al paquete destino y transfiere el FD kernel real
 * de archivos de 4–16 GB (`.xci`/`.nsp`) en 0 ms y con 0 bytes copiados.
 */
class RomStreamProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "application/octet-stream"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val grant = resolveGrant(ctx, uri) ?: return null

        val cols = projection?.takeIf { it.isNotEmpty() } ?: DEFAULT_PROJECTION
        val cursor = MatrixCursor(cols, 1)
        val resolvedSize = resolveActualSize(ctx, grant)
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> grant.filename
                OpenableColumns.SIZE -> resolvedSize
                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> grant.token
                DocumentsContract.Document.COLUMN_MIME_TYPE -> "application/octet-stream"
                DocumentsContract.Document.COLUMN_FLAGS -> 0
                DocumentsContract.Document.COLUMN_LAST_MODIFIED -> 0L
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!isSupportedReadMode(mode)) {
            throw SecurityException("RomStreamProvider solo permite lectura ($mode no permitido).")
        }
        val ctx = context ?: throw FileNotFoundException("Contexto de RomStreamProvider no disponible.")
        val grant = resolveGrant(ctx, uri)
            ?: throw FileNotFoundException("No se encontró el ROM autorizado para $uri")

        val raw = grant.sourceUri
        if (raw.startsWith("content://")) {
            return ctx.contentResolver.openFileDescriptor(Uri.parse(raw), "r")
                ?: throw FileNotFoundException("No se pudo abrir el descriptor SAF para ${grant.filename}")
        }

        val file = if (raw.startsWith("file:")) File(java.net.URI(raw)) else File(raw)
        if (!file.exists() || !file.isFile) {
            throw FileNotFoundException("El archivo ROM no existe: ${file.name}")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun resolveActualSize(ctx: Context, grant: RomStreamGrant): Long {
        if (grant.sizeBytes > 0L) return grant.sizeBytes
        val raw = grant.sourceUri
        return if (raw.startsWith("content://")) {
            runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(raw))?.length() ?: 0L }.getOrDefault(0L)
        } else {
            val file = runCatching { if (raw.startsWith("file:")) File(java.net.URI(raw)) else File(raw) }.getOrNull()
            file?.length()?.coerceAtLeast(0L) ?: 0L
        }
    }

    companion object {
        private const val GRANTS_FILENAME = "rom-stream-grants.json"
        private const val MAX_PERSISTED_GRANTS = 64
        private val DEFAULT_PROJECTION = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val memoryGrants = ConcurrentHashMap<String, RomStreamGrant>()
        private val diskLock = Any()

        fun authority(packageName: String): String = "$packageName.romstream"

        /**
         * Acepta cualquier modo de apertura que incluya lectura (`r`, `rb`, `ro`, `rw`, `r+`),
         * ya que algunos loaders nativos de Yuzu/Eden solicitan `"rb"` o `"rw"` al arrancar la
         * emulación, aunque el descriptor entregado siempre es estrictamente solo lectura (`"r"`).
         */
        internal fun isSupportedReadMode(mode: String): Boolean {
            val normalized = mode.trim().lowercase()
            return normalized.startsWith("r")
        }

        fun registerTarget(
            context: Context,
            sourceUri: String,
            filename: String,
            sizeBytes: Long = 0L
        ): Uri {
            val safeName = sanitizeFilename(filename)
            val token = computeToken(sourceUri, safeName)
            val grant = RomStreamGrant(
                token = token,
                sourceUri = sourceUri,
                filename = safeName,
                sizeBytes = sizeBytes.coerceAtLeast(0L)
            )
            memoryGrants[token] = grant
            persistGrant(context.applicationContext, grant)
            return buildShareUri(context.packageName, token, safeName)
        }

        internal fun buildShareUri(packageName: String, token: String, filename: String): Uri {
            return Uri.Builder()
                .scheme("content")
                .authority(authority(packageName))
                .appendPath(token)
                .appendPath(sanitizeFilename(filename))
                .build()
        }

        internal fun extractTokenFromUri(uri: Uri): String? {
            val segments = uri.pathSegments ?: return null
            return segments.firstOrNull()?.takeIf { it.isNotBlank() }
        }

        internal fun computeToken(sourceUri: String, filename: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$sourceUri|$filename".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(24)
        }

        internal fun sanitizeFilename(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
            val cleaned = base.replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "_").trim('.')
            return cleaned.ifEmpty { "game.xci" }
        }

        private fun resolveGrant(context: Context, uri: Uri): RomStreamGrant? {
            val token = extractTokenFromUri(uri) ?: return null
            memoryGrants[token]?.let { return it }
            synchronized(diskLock) {
                val loaded = readGrantsFromDisk(context)
                loaded.forEach { memoryGrants[it.token] = it }
                return memoryGrants[token]
            }
        }

        private fun persistGrant(context: Context, grant: RomStreamGrant) {
            synchronized(diskLock) {
                runCatching {
                    val file = File(context.filesDir, GRANTS_FILENAME)
                    val existing = readGrantsFromDisk(context)
                        .filterNot { it.token == grant.token }
                    val updated = (listOf(grant) + existing).take(MAX_PERSISTED_GRANTS)
                    val tmp = File(context.filesDir, "$GRANTS_FILENAME.tmp")
                    tmp.writeText(json.encodeToString(updated), Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }

        private fun readGrantsFromDisk(context: Context): List<RomStreamGrant> {
            val file = File(context.filesDir, GRANTS_FILENAME)
            if (!file.exists()) return emptyList()
            return runCatching {
                json.decodeFromString<List<RomStreamGrant>>(file.readText(Charsets.UTF_8))
            }.getOrDefault(emptyList())
        }
    }
}
