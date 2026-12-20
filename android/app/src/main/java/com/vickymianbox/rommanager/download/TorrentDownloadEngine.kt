package com.vickymianbox.rommanager.download

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class TorrentDownloadEngine(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()
) {
    private val torrentCacheDir = File(context.filesDir, "torrents").apply { mkdirs() }
    private val stagingRootDir = File(context.filesDir, "torrent-staging").apply { mkdirs() }

    private val sessionMutex = Mutex()
    @Volatile
    private var sharedSession: SessionManager? = null

    fun stagingDirFor(downloadId: String): File = File(stagingRootDir, downloadId)

    fun cleanupStaging(downloadId: String) {
        stagingDirFor(downloadId).deleteRecursively()
    }

    private suspend fun getOrStartSession(): SessionManager = sessionMutex.withLock {
        sharedSession?.let { existing ->
            if (existing.isRunning) return@withLock existing
        }
        val settings = SettingsPack().apply {
            listenInterfaces("0.0.0.0:0,[::]:0")
            setEnableDht(true)
            setDhtBootstrapNodes(DHT_BOOTSTRAP_NODES)
            setEnableLsd(true)
            setBoolean(settings_pack.bool_types.use_dht_as_fallback.swigValue(), false)
            setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
            setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
            connectionsLimit(200)
            activeDownloads(4)
            activeLimit(8)
            activeDhtLimit(8)
            activeTrackerLimit(16)
        }
        val manager = SessionManager()
        manager.start(SessionParams(settings))
        sharedSession = manager
        manager
    }

    suspend fun downloadSelectedFile(
        downloadId: String,
        torrentUrl: String,
        torrentFilePath: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long, peers: Int, liveRateBytesPerSec: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val torrentFile = fetchOrGetCachedTorrent(torrentUrl)
        val torrentInfo = TorrentInfo(torrentFile)
        if (!torrentInfo.isValid) {
            throw IOException("El archivo .torrent no contiene metadatos válidos.")
        }
        val files = torrentInfo.files()
        val filePaths = (0 until files.numFiles()).map { idx -> files.filePath(idx) }

        val targetIndex = findTargetFileIndex(filePaths, torrentFilePath)
            ?: throw IOException("No se encontró el archivo seleccionado dentro del torrent ($torrentFilePath).")
        val targetSize = files.fileSize(targetIndex)
        val targetRelativePath = files.filePath(targetIndex)

        val stagingDir = stagingDirFor(downloadId).apply { mkdirs() }
        val session = getOrStartSession()

        // Si ya había un handle activo del mismo infoHash (por ejemplo otro juego del mismo mega-torrent), lo removemos antes de agregar este
        session.find(torrentInfo.infoHash())?.let { previous ->
            if (previous.isValid) {
                runCatching { session.remove(previous) }
                delay(250L)
            }
        }

        val priorities = Array(files.numFiles()) { idx ->
            if (idx == targetIndex) Priority.DEFAULT else Priority.IGNORE
        }

        // Usamos flags estándar vacíos (sin DEFAULT_DONT_DOWNLOAD) porque `priorities` ya ignora los demás archivos
        session.download(
            torrentInfo,
            stagingDir,
            null,
            priorities,
            emptyList<TcpEndpoint>(),
            torrent_flags_t()
        )

        var handle: TorrentHandle? = null
        repeat(60) {
            coroutineContext.ensureActive()
            handle = session.find(torrentInfo.infoHash())
            if (handle != null && handle!!.isValid) return@repeat
            delay(150L)
        }
        val activeHandle = handle ?: throw IOException("No se pudo iniciar la sesión BitTorrent.")

        try {
            activeHandle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            activeHandle.unsetFlags(TorrentFlags.PAUSED)
            activeHandle.prioritizeFiles(priorities)

            if (!torrentInfo.isPrivate) {
                val existingUrls = activeHandle.trackers().map { it.url().lowercase() }.toSet()
                for (trackerUrl in FALLBACK_PUBLIC_TRACKERS) {
                    if (trackerUrl.lowercase() !in existingUrls) {
                        runCatching { activeHandle.addTracker(AnnounceEntry(trackerUrl)) }
                    }
                }
            }

            activeHandle.resume()
            runCatching { activeHandle.forceReannounce(0, -1, TorrentHandle.IGNORE_MIN_INTERVAL) }
            runCatching { activeHandle.forceDHTAnnounce() }
            runCatching { activeHandle.forceLSDAnnounce() }

            var lastReannounceMs = System.currentTimeMillis()
            var lastVerifiedBytes = -1L
            var payloadAtLastVerified = 0L
            var highestDisplayedBytes = 0L

            while (true) {
                coroutineContext.ensureActive()
                if (!activeHandle.isValid) {
                    throw IOException("La sesión BitTorrent se detuvo inesperadamente.")
                }

                val status = activeHandle.status(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS)
                val err = status.errorCode()
                if (err != null && err.isError) {
                    throw IOException("Error de BitTorrent: ${err.message}")
                }

                val state = status.state()
                val checking = state == TorrentStatus.State.CHECKING_FILES ||
                    state == TorrentStatus.State.CHECKING_RESUME_DATA
                val wantedTotal = status.totalWanted().takeIf { it > 0L } ?: targetSize
                val verifiedDone = status.totalWantedDone().coerceIn(0L, wantedTotal)
                val totalPayload = status.totalPayloadDownload().coerceAtLeast(0L)
                val liveRate = status.downloadPayloadRate().toLong().coerceAtLeast(0L)
                val peers = status.numPeers().coerceAtLeast(0)

                val displayedBytes = if (checking) {
                    verifiedDone
                } else {
                    if (lastVerifiedBytes < 0L || verifiedDone > lastVerifiedBytes) {
                        lastVerifiedBytes = verifiedDone
                        payloadAtLastVerified = totalPayload
                    }
                    val inFlightBytes = (totalPayload - payloadAtLastVerified).coerceAtLeast(0L)
                    val maxBeforeComplete = (targetSize - 1L).coerceAtLeast(0L)
                    val candidate = if (verifiedDone >= targetSize && targetSize > 0L) {
                        targetSize
                    } else {
                        (verifiedDone + inFlightBytes).coerceAtMost(maxBeforeComplete)
                    }
                    if (candidate > highestDisplayedBytes) {
                        highestDisplayedBytes = candidate
                    }
                    highestDisplayedBytes.coerceAtLeast(verifiedDone)
                }

                onProgress(displayedBytes, targetSize, peers, liveRate)

                val finishedState = state == TorrentStatus.State.FINISHED || state == TorrentStatus.State.SEEDING
                if ((finishedState || (wantedTotal > 0L && verifiedDone >= wantedTotal)) && !checking) {
                    // Confirmar progreso exacto del archivo objetivo una sola vez antes de finalizar
                    val exactProgress = runCatching {
                        activeHandle.fileProgress(TorrentHandle.PIECE_GRANULARITY)
                    }.getOrNull()
                    val targetDone = exactProgress?.getOrNull(targetIndex) ?: verifiedDone
                    if (targetDone >= targetSize && targetSize > 0L) {
                        onProgress(targetSize, targetSize, peers, 0L)
                        activeHandle.pause()
                        break
                    }
                }

                val now = System.currentTimeMillis()
                if (peers == 0 && now - lastReannounceMs >= 20_000L) {
                    lastReannounceMs = now
                    runCatching { activeHandle.forceDHTAnnounce() }
                    runCatching { activeHandle.forceReannounce(0, -1, TorrentHandle.IGNORE_MIN_INTERVAL) }
                }

                delay(500L)
            }

            val resultFile = File(stagingDir, targetRelativePath)
            if (!resultFile.exists() || resultFile.length() < targetSize) {
                throw IOException("El archivo descargado del torrent no coincide con el tamaño esperado.")
            }
            resultFile
        } catch (e: CancellationException) {
            runCatching { activeHandle.pause() }
            throw e
        } finally {
            runCatching {
                if (activeHandle.isValid) {
                    session.remove(activeHandle)
                }
            }
        }
    }

    private fun fetchOrGetCachedTorrent(torrentUrl: String): File {
        val hash = sha256Hex(torrentUrl)
        val cached = File(torrentCacheDir, "$hash.torrent")
        if (cached.exists() && cached.length() > 32L && looksLikeTorrent(cached.readBytes().take(16).toByteArray())) {
            return cached
        }

        val initialBytes = downloadBytes(torrentUrl)
        val finalBytes = if (looksLikeTorrent(initialBytes)) {
            initialBytes
        } else {
            val html = initialBytes.toString(Charsets.UTF_8)
            val directUrl = extractMediaFireDownloadUrl(html)
                ?: throw IOException("No se pudo extraer el enlace directo del archivo .torrent.")
            val resolved = downloadBytes(directUrl)
            if (!looksLikeTorrent(resolved)) {
                throw IOException("El enlace del catálogo no devolvió un archivo .torrent válido.")
            }
            resolved
        }

        val tmp = File(torrentCacheDir, "$hash.torrent.tmp")
        tmp.writeBytes(finalBytes)
        if (!tmp.renameTo(cached)) {
            tmp.copyTo(cached, overwrite = true)
            tmp.delete()
        }
        return cached
    }

    private fun downloadBytes(url: String): ByteArray {
        val parsed = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("URL de torrent no válida.")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw IllegalArgumentException("Solo se permiten URLs HTTP/HTTPS para descargar torrents.")
        }
        val req = Request.Builder()
            .url(parsed)
            .header("User-Agent", ArchiveAuthClient.BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("No se pudo obtener el archivo .torrent (HTTP ${resp.code}).")
            }
            return resp.body?.bytes() ?: throw IOException("Respuesta vacía al descargar .torrent.")
        }
    }

    companion object {
        private const val DHT_BOOTSTRAP_NODES =
            "router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881,dht.aelitis.com:6881"

        private val FALLBACK_PUBLIC_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "http://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "https://tracker.tamersunion.org:443/announce"
        )

        private val MEDIAFIRE_LINK_PATTERNS = listOf(
            Regex("""href=["'](https://download\d*\.mediafire\.com/[^"'<>]+)["']""", RegexOption.IGNORE_CASE),
            Regex("""id=["']downloadButton["'][^>]*href=["'](https?://[^"'<>]+)["']""", RegexOption.IGNORE_CASE),
            Regex("""href=["'](https?://[^"'<>]+)["'][^>]*id=["']downloadButton["']""", RegexOption.IGNORE_CASE),
            Regex("""data-scrambled-url=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )

        fun extractMediaFireDownloadUrl(html: String): String? {
            for (pattern in MEDIAFIRE_LINK_PATTERNS) {
                val match = pattern.find(html) ?: continue
                var candidate = match.groupValues[1].replace("&amp;", "&").trim()
                if (!candidate.startsWith("http://", true) && !candidate.startsWith("https://", true)) {
                    candidate = runCatching {
                        java.util.Base64.getDecoder().decode(candidate).toString(Charsets.UTF_8).trim()
                    }.getOrDefault("")
                }
                if (candidate.startsWith("https://") || candidate.startsWith("http://")) {
                    return candidate
                }
            }
            return null
        }

        fun normalizeTorrentPath(value: String): String {
            return value.replace('\\', '/')
                .trim()
                .trimStart('/')
                .replace(Regex("/+"), "/")
                .lowercase()
        }

        fun findTargetFileIndex(filePaths: List<String>, targetPath: String): Int? {
            if (filePaths.isEmpty()) return null
            if (targetPath.isBlank()) return if (filePaths.size == 1) 0 else null

            val normalizedTarget = normalizeTorrentPath(targetPath)
            val normalizedPaths = filePaths.map { normalizeTorrentPath(it) }

            // 1. Coincidencia exacta
            normalizedPaths.indexOfFirst { it == normalizedTarget }.takeIf { it >= 0 }?.let { return it }

            // 2. Coincidencia quitando la carpeta raíz que agrega el torrent
            normalizedPaths.indexOfFirst { path ->
                val slash = path.indexOf('/')
                slash > 0 && path.substring(slash + 1) == normalizedTarget
            }.takeIf { it >= 0 }?.let { return it }

            // 3. Coincidencia por sufijo de ruta completa
            normalizedPaths.indexOfFirst { it.endsWith("/$normalizedTarget") }.takeIf { it >= 0 }?.let { return it }

            // 4. Coincidencia única por nombre de archivo base
            val targetBase = normalizedTarget.substringAfterLast('/')
            val baseMatches = normalizedPaths.withIndex().filter { it.value.substringAfterLast('/') == targetBase }
            if (baseMatches.size == 1) return baseMatches.first().index

            return null
        }

        private fun looksLikeTorrent(bytes: ByteArray): Boolean {
            return bytes.size > 10 && bytes[0] == 'd'.code.toByte()
        }

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
