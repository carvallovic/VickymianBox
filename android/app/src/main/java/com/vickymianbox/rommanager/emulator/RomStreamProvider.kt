package com.vickymianbox.rommanager.emulator

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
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
 * `ContentProvider` de solo lectura (no exportado, `grantUriPermissions="true"`) que cumple dos
 * funciones *zero-copy* para emuladores externos de Nintendo Switch (Eden / Citron / Sudachi / Yuzu):
 *
 * 1. **Lanzamiento directo de un ROM (`content://<app>.romstream/<token>/<filename>`)**: entrega el
 *    descriptor de archivo real (`ParcelFileDescriptor`) sin copiar archivos de 4–16 GB.
 * 2. **Carpeta virtual de juegos Switch (`content://<app>.romstream/tree/switch_roms`)**: expone en
 *    formato estándar `DocumentsContract` los juegos de Switch descargados/escaneados en VickymianBox
 *    para que aparezcan automáticamente en la biblioteca de Eden con permiso otorgado explícitamente
 *    solo al paquete del emulador (`FLAG_GRANT_READ_URI_PERMISSION | FLAG_GRANT_PREFIX_URI_PERMISSION`).
 */
class RomStreamProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String {
        return if (isSwitchTreeRootOrDirectory(uri)) {
            DocumentsContract.Document.MIME_TYPE_DIR
        } else {
            "application/octet-stream"
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val cols = projection?.takeIf { it.isNotEmpty() } ?: DEFAULT_PROJECTION

        // 1. Listado de hijos del árbol Switch (usado por Eden GameHelper.getGames / FileUtil.listFiles)
        if (isSwitchTreeChildrenUri(uri)) {
            val catalog = resolveSwitchCatalog(ctx)
            val cursor = MatrixCursor(cols, catalog.size)
            for (grant in catalog) {
                cursor.addRow(buildFileRow(ctx, cols, grant))
            }
            return cursor
        }

        // 2. Consulta del directorio raíz virtual "switch_roms"
        if (isSwitchTreeRootOrDirectory(uri)) {
            val cursor = MatrixCursor(cols, 1)
            val row = Array<Any?>(cols.size) { idx ->
                when (cols[idx]) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> SWITCH_TREE_ID
                    OpenableColumns.DISPLAY_NAME -> "Nintendo Switch (VickymianBox)"
                    DocumentsContract.Document.COLUMN_MIME_TYPE -> DocumentsContract.Document.MIME_TYPE_DIR
                    OpenableColumns.SIZE -> 0L
                    DocumentsContract.Document.COLUMN_FLAGS -> 0
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED -> 0L
                    else -> null
                }
            }
            cursor.addRow(row)
            return cursor
        }

        // 3. Consulta de un archivo ROM concreto (tanto /tree/switch_roms/document/<token> como /<token>/<filename>)
        val grant = resolveGrant(ctx, uri) ?: return null
        val cursor = MatrixCursor(cols, 1)
        cursor.addRow(buildFileRow(ctx, cols, grant))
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

    private fun buildFileRow(ctx: Context, cols: Array<out String>, grant: RomStreamGrant): Array<Any?> {
        val resolvedSize = resolveActualSize(ctx, grant)
        return Array(cols.size) { idx ->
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
    }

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
        private const val SWITCH_CATALOG_FILENAME = "rom-stream-switch-catalog.json"
        private const val MAX_PERSISTED_GRANTS = 64
        const val SWITCH_TREE_ID = "switch_roms"
        private val SWITCH_PLAYABLE_EXTENSIONS = setOf("xci", "nsp", "nsz", "xcz", "nro")
        private val DEFAULT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            OpenableColumns.DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            OpenableColumns.SIZE
        )
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val memoryGrants = ConcurrentHashMap<String, RomStreamGrant>()
        @Volatile
        private var cachedSwitchCatalog: List<RomStreamGrant>? = null
        private val diskLock = Any()

        fun authority(packageName: String): String = "$packageName.romstream"

        fun switchRomsTreeUri(packageName: String): Uri {
            return DocumentsContract.buildTreeDocumentUri(authority(packageName), SWITCH_TREE_ID)
        }

        /**
         * Otorga permiso de lectura con prefijo sobre `content://<app>.romstream/tree/switch_roms`
         * exclusivamente al paquete del emulador Switch instalado (p. ej. `dev.eden.eden_emulator`).
         */
        fun grantSwitchTreeAccess(context: Context, targetPackage: String) {
            if (targetPackage.isBlank()) return
            runCatching {
                val treeUri = switchRomsTreeUri(context.packageName)
                context.grantUriPermission(
                    targetPackage,
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
            }
        }

        /**
         * Sincroniza la lista de ROMs de Nintendo Switch conocidos por VickymianBox para exponerlos
         * automáticamente como carpeta de juegos por defecto dentro de Eden.
         */
        fun syncSwitchRomCatalog(context: Context, localEntries: List<LocalRomEntry>) {
            val grants = buildSwitchCatalogGrants(localEntries)
            cachedSwitchCatalog = grants
            grants.forEach { memoryGrants[it.token] = it }
            synchronized(diskLock) {
                runCatching {
                    val appCtx = context.applicationContext
                    val file = File(appCtx.filesDir, SWITCH_CATALOG_FILENAME)
                    val tmp = File(appCtx.filesDir, "$SWITCH_CATALOG_FILENAME.tmp")
                    tmp.writeText(json.encodeToString(grants), Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }

        internal fun buildSwitchCatalogGrants(localEntries: List<LocalRomEntry>): List<RomStreamGrant> {
            val seenTokens = LinkedHashSet<String>()
            val result = mutableListOf<RomStreamGrant>()
            for (entry in localEntries) {
                if (!entry.consoleId.equals("switch", ignoreCase = true)) continue
                val extractedPath = entry.extractedRomPath?.takeIf { it.isNotBlank() && File(it).isFile }
                val effectiveSource = extractedPath?.let { File(it).toURI().toString() } ?: entry.sourceUri
                if (effectiveSource.isBlank()) continue
                val effectiveName = sanitizeFilename(
                    extractedPath?.let { File(it).name } ?: entry.filename
                )
                val ext = effectiveName.substringAfterLast('.', "").lowercase()
                if (ext !in SWITCH_PLAYABLE_EXTENSIONS) continue

                val token = computeToken(effectiveSource, effectiveName)
                if (!seenTokens.add(token)) continue
                val size = extractedPath?.let { File(it).length() } ?: entry.sizeBytes
                result.add(
                    RomStreamGrant(
                        token = token,
                        sourceUri = effectiveSource,
                        filename = effectiveName,
                        sizeBytes = size.coerceAtLeast(0L)
                    )
                )
            }
            return result
        }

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

        internal fun isSwitchTreeChildrenSegments(segments: List<String>): Boolean {
            return segments.size == 5 &&
                segments[0] == "tree" &&
                segments[1] == SWITCH_TREE_ID &&
                segments[2] == "document" &&
                segments[3] == SWITCH_TREE_ID &&
                segments[4] == "children"
        }

        internal fun isSwitchTreeRootSegments(segments: List<String>): Boolean {
            if (segments.size == 2 && segments[0] == "tree" && segments[1] == SWITCH_TREE_ID) return true
            if (segments.size == 4 &&
                segments[0] == "tree" &&
                segments[1] == SWITCH_TREE_ID &&
                segments[2] == "document" &&
                segments[3] == SWITCH_TREE_ID
            ) return true
            return false
        }

        internal fun extractTokenFromSegments(segments: List<String>): String? {
            if (segments.isEmpty()) return null
            if (segments.size == 4 &&
                segments[0] == "tree" &&
                segments[1] == SWITCH_TREE_ID &&
                segments[2] == "document"
            ) {
                val docId = segments[3]
                return docId.takeIf { it.isNotBlank() && it != SWITCH_TREE_ID }
            }
            if (segments[0] == "tree") return null
            return segments.firstOrNull()?.takeIf { it.isNotBlank() }
        }

        private fun isSwitchTreeChildrenUri(uri: Uri): Boolean =
            isSwitchTreeChildrenSegments(uri.pathSegments.orEmpty())

        private fun isSwitchTreeRootOrDirectory(uri: Uri): Boolean =
            isSwitchTreeRootSegments(uri.pathSegments.orEmpty())

        internal fun extractTokenFromUri(uri: Uri): String? =
            extractTokenFromSegments(uri.pathSegments.orEmpty())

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

        private fun resolveSwitchCatalog(context: Context): List<RomStreamGrant> {
            cachedSwitchCatalog?.let { return it }
            synchronized(diskLock) {
                cachedSwitchCatalog?.let { return it }
                val file = File(context.filesDir, SWITCH_CATALOG_FILENAME)
                val loaded = if (file.exists()) {
                    runCatching {
                        json.decodeFromString<List<RomStreamGrant>>(file.readText(Charsets.UTF_8))
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                loaded.forEach { memoryGrants[it.token] = it }
                cachedSwitchCatalog = loaded
                return loaded
            }
        }

        private fun resolveGrant(context: Context, uri: Uri): RomStreamGrant? {
            val token = extractTokenFromUri(uri) ?: return null
            memoryGrants[token]?.let { return it }
            synchronized(diskLock) {
                val loaded = readGrantsFromDisk(context)
                loaded.forEach { memoryGrants[it.token] = it }
                memoryGrants[token]?.let { return it }
            }
            resolveSwitchCatalog(context).firstOrNull { it.token == token }?.let { return it }
            return null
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
