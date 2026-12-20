package com.vickymianbox.rommanager.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.brotli.dec.BrotliInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CatalogVaultReader(
    private val source: VaultSource,
    private val secret: ByteArray
) {
    interface VaultSource {
        fun <T> withChannel(block: (channel: FileChannel, baseOffset: Long, totalSize: Long) -> T): T
    }

    class FileVaultSource(private val file: File) : VaultSource {
        override fun <T> withChannel(block: (channel: FileChannel, baseOffset: Long, totalSize: Long) -> T): T {
            RandomAccessFile(file, "r").use { raf ->
                return block(raf.channel, 0L, raf.length())
            }
        }
    }

    class AssetVaultSource(
        private val context: Context,
        private val assetName: String = "catalogs.vmb"
    ) : VaultSource {
        private var cachedFallbackFile: File? = null

        override fun <T> withChannel(block: (channel: FileChannel, baseOffset: Long, totalSize: Long) -> T): T {
            return try {
                context.assets.openFd(assetName).use { afd ->
                    afd.createInputStream().use { fis ->
                        block(fis.channel, afd.startOffset, afd.declaredLength)
                    }
                }
            } catch (_: Exception) {
                val target = cachedFallbackFile ?: File(context.filesDir, assetName).also { file ->
                    if (!file.exists() || file.length() == 0L) {
                        val tmp = File(context.filesDir, "$assetName.tmp")
                        context.assets.open(assetName).use { input ->
                            tmp.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (!tmp.renameTo(file)) {
                            tmp.copyTo(file, overwrite = true)
                            tmp.delete()
                        }
                    }
                    cachedFallbackFile = file
                }
                RandomAccessFile(target, "r").use { raf ->
                    block(raf.channel, 0L, raf.length())
                }
            }
        }
    }

    @Serializable
    private data class VaultIndexPayload(
        val version: Int = 1,
        val createdAt: String = "",
        val consoles: List<VaultIndexEntry> = emptyList()
    )

    @Serializable
    private data class VaultIndexEntry(
        val id: String,
        val name: String,
        val count: Int,
        val rawCount: Int = count,
        val offset: Long,
        val length: Int,
        val iv: String,
        val tag: String
    )

    @Serializable
    private data class VaultConsolePayload(
        val games: List<GameEntry> = emptyList(),
        val gameGroups: List<List<String>> = emptyList()
    )

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private var derivedKey: ByteArray? = null
    private var indexEntries: List<VaultIndexEntry>? = null
    private var indexById: Map<String, VaultIndexEntry>? = null
    private val consoleCache = LinkedHashMap<String, ConsoleCatalogData>(8, 0.75f, true)

    suspend fun readIndex(force: Boolean = false): List<ConsoleSummary> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!force && indexEntries != null) {
                return@withLock indexEntries!!.map { ConsoleSummary(it.id, it.name, it.count, it.rawCount) }
            }
            if (force) {
                consoleCache.clear()
                derivedKey = null
                indexEntries = null
                indexById = null
            }

            source.withChannel { channel, baseOffset, totalSize ->
                if (totalSize < HEADER_SIZE + FOOTER_SIZE) {
                    throw IllegalStateException("El archivo de catálogos no es válido.")
                }

                val header = readExact(channel, baseOffset, HEADER_SIZE)
                if (!header.copyOfRange(0, 4).contentEquals(VAULT_MAGIC)) {
                    throw IllegalStateException("El formato del almacén de catálogos no es compatible.")
                }
                val headerBuf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                headerBuf.position(4)
                val version = headerBuf.short.toInt() and 0xffff
                if (version != VAULT_VERSION) {
                    throw IllegalStateException("La versión del almacén de catálogos ($version) no es compatible.")
                }
                val salt = header.copyOfRange(8, 24)
                val key = deriveHkdfKey(secret, salt)

                val footer = readExact(channel, baseOffset + totalSize - FOOTER_SIZE, FOOTER_SIZE)
                if (!footer.copyOfRange(40, 44).contentEquals(VAULT_FOOTER_MAGIC)) {
                    throw IllegalStateException("La firma final del almacén de catálogos no es válida.")
                }
                val footerBuf = ByteBuffer.wrap(footer).order(ByteOrder.BIG_ENDIAN)
                val indexOffset = footerBuf.long
                val indexLength = footerBuf.int
                val indexIv = footer.copyOfRange(12, 24)
                val indexTag = footer.copyOfRange(24, 40)

                if (indexOffset < HEADER_SIZE || indexLength <= 0 || indexOffset + indexLength > totalSize - FOOTER_SIZE) {
                    throw IllegalStateException("El índice del almacén de catálogos está fuera de rango.")
                }

                val encryptedIndex = readExact(channel, baseOffset + indexOffset, indexLength)
                val plainBytes = try {
                    decryptChunk(key, "index", encryptedIndex, indexIv, indexTag)
                } catch (e: Exception) {
                    throw IllegalStateException("No se pudo descifrar el índice de catálogos.", e)
                }

                val parsed = json.decodeFromString<VaultIndexPayload>(plainBytes.toString(Charsets.UTF_8))
                derivedKey = key
                indexEntries = parsed.consoles
                indexById = parsed.consoles.associateBy { it.id }

                parsed.consoles.map { ConsoleSummary(it.id, it.name, it.count, it.rawCount) }
            }
        }
    }

    suspend fun loadConsole(consoleId: String, force: Boolean = false): ConsoleCatalogData = withContext(Dispatchers.IO) {
        val normalizedId = consoleId.lowercase().replace(Regex("[^a-z0-9_-]"), "")
        require(normalizedId.isNotEmpty()) { "El identificador de consola no es válido." }

        if (indexById == null || derivedKey == null) {
            readIndex(force = false)
        }

        mutex.withLock {
            if (!force) {
                consoleCache[normalizedId]?.let { return@withLock it }
            }
            val entry = indexById?.get(normalizedId)
                ?: throw IllegalArgumentException("No se encontró el catálogo de la consola \"$normalizedId\".")
            val key = derivedKey ?: throw IllegalStateException("El índice de catálogos no está inicializado.")

            val payload = source.withChannel { channel, baseOffset, _ ->
                val ciphertext = readExact(channel, baseOffset + entry.offset, entry.length)
                val iv = Base64.getDecoder().decode(entry.iv)
                val tag = Base64.getDecoder().decode(entry.tag)
                val plainBytes = try {
                    decryptChunk(key, entry.id, ciphertext, iv, tag)
                } catch (e: Exception) {
                    throw IllegalStateException("No se pudo descifrar el catálogo de ${entry.name}.", e)
                }
                json.decodeFromString<VaultConsolePayload>(plainBytes.toString(Charsets.UTF_8))
            }

            val result = ConsoleCatalogData(
                console = ConsoleSummary(entry.id, entry.name, entry.count, entry.rawCount),
                games = payload.games,
                gameGroups = payload.gameGroups
            )
            // Mantener en caché las últimas 4 consolas visitadas para navegación instantánea sin saturar RAM
            if (consoleCache.size >= 4 && !consoleCache.containsKey(normalizedId)) {
                val oldestKey = consoleCache.entries.firstOrNull()?.key
                if (oldestKey != null) consoleCache.remove(oldestKey)
            }
            consoleCache[normalizedId] = result
            result
        }
    }

    companion object {
        private val VAULT_MAGIC = "VMB1".toByteArray(Charsets.US_ASCII)
        private val VAULT_FOOTER_MAGIC = "1BMV".toByteArray(Charsets.US_ASCII)
        private val HKDF_INFO = "VickymianBox-CatalogVault-v1".toByteArray(Charsets.UTF_8)
        private const val VAULT_VERSION = 1
        private const val HEADER_SIZE = 24
        private const val FOOTER_SIZE = 44
        private const val KEY_BYTES = 32

        internal fun deriveHkdfKey(masterSecret: ByteArray, salt: ByteArray): ByteArray {
            val extractMac = Mac.getInstance("HmacSHA256")
            extractMac.init(SecretKeySpec(salt, "HmacSHA256"))
            val prk = extractMac.doFinal(masterSecret)

            val expandMac = Mac.getInstance("HmacSHA256")
            expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
            expandMac.update(HKDF_INFO)
            expandMac.update(0x01.toByte())
            return expandMac.doFinal().copyOf(KEY_BYTES)
        }

        private fun decryptChunk(
            key: ByteArray,
            aadLabel: String,
            ciphertext: ByteArray,
            iv: ByteArray,
            tag: ByteArray
        ): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("VMB1:$aadLabel".toByteArray(Charsets.UTF_8))

            val combined = ByteArray(ciphertext.size + tag.size)
            System.arraycopy(ciphertext, 0, combined, 0, ciphertext.size)
            System.arraycopy(tag, 0, combined, ciphertext.size, tag.size)
            val compressed = cipher.doFinal(combined)

            BrotliInputStream(ByteArrayInputStream(compressed)).use { brotli ->
                val out = ByteArrayOutputStream(compressed.size * 3)
                val buf = ByteArray(16384)
                while (true) {
                    val read = brotli.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
                return out.toByteArray()
            }
        }

        private fun readExact(channel: FileChannel, position: Long, length: Int): ByteArray {
            val result = ByteArray(length)
            val buffer = ByteBuffer.wrap(result)
            var currentPos = position
            while (buffer.hasRemaining()) {
                val bytesRead = channel.read(buffer, currentPos)
                if (bytesRead <= 0) {
                    throw IllegalStateException("El archivo de catálogos está incompleto o dañado.")
                }
                currentPos += bytesRead
            }
            return result
        }
    }
}
