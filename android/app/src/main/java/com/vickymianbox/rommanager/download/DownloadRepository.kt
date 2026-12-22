package com.vickymianbox.rommanager.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.DownloadStatus
import com.vickymianbox.rommanager.data.DownloadType
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.SecurePrefsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadRepository(
    private val context: Context,
    private val prefsStore: SecurePrefsStore,
    private val archiveAuthClient: ArchiveAuthClient,
    private val resolveConsoleFolder: (String) -> String? = { it.takeIf { s -> s.isNotBlank() } },
    private val onDownloadCompleted: (DownloadRecord) -> Unit = {},
    private val onDownloadFailed: (DownloadRecord) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpEngine = HttpDownloadEngine(archiveAuthClient)
    private val torrentEngine = TorrentDownloadEngine(context)
    private val stagingDir = File(context.filesDir, "downloads-staging").apply { mkdirs() }

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val estimators = ConcurrentHashMap<String, SpeedEtaEstimator>()
    private val cancelReasons = ConcurrentHashMap<String, String>()

    private val _downloads = MutableStateFlow<List<DownloadRecord>>(recoverQueueOnStartup())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    init {
        startHeartbeatLoop()
    }

    private fun recoverQueueOnStartup(): List<DownloadRecord> {
        val saved = prefsStore.getDownloadQueue()
        val recovered = saved.map { record ->
            if (record.isActive) {
                val partialBytes = if (record.downloadType == DownloadType.HTTP && record.stagingPath.isNotBlank()) {
                    val file = File(record.stagingPath)
                    if (file.exists()) file.length() else record.downloadedBytes
                } else {
                    record.downloadedBytes
                }
                record.copy(
                    status = DownloadStatus.PAUSED,
                    downloadedBytes = partialBytes,
                    downloadSpeed = 0L,
                    etaSeconds = null,
                    stalled = false,
                    peers = 0,
                    error = "Interrumpida al cerrar la app. Pulsa Reanudar para continuar."
                )
            } else {
                record.copy(downloadSpeed = 0L, etaSeconds = null, stalled = false, peers = 0)
            }
        }
        if (recovered != saved) prefsStore.saveDownloadQueue(recovered)
        return recovered
    }

    private fun startHeartbeatLoop() {
        scope.launch {
            while (isActive) {
                delay(1000L)
                val now = System.currentTimeMillis()
                var changed = false
                val updated = _downloads.value.map { item ->
                    if (item.status == DownloadStatus.DOWNLOADING) {
                        val est = estimators[item.id]?.peek(item.downloadedBytes, item.totalBytes, now)
                        if (est != null && (
                                item.downloadSpeed != est.downloadSpeed ||
                                    item.etaSeconds != est.etaSeconds ||
                                    item.stalled != est.stalled
                                )
                        ) {
                            changed = true
                            item.copy(
                                downloadSpeed = est.downloadSpeed,
                                etaSeconds = est.etaSeconds,
                                stalled = est.stalled
                            )
                        } else {
                            item
                        }
                    } else {
                        item
                    }
                }
                if (changed) {
                    _downloads.value = updated
                }
            }
        }
    }

    fun startNewDownload(game: GameEntry, targetTreeUri: String? = null, coverPath: String? = null): DownloadRecord {
        val url = if (game.isTorrent) game.torrentUrl.ifBlank { game.url } else game.url
        require(url.isNotBlank()) { "Este juego no tiene una URL de descarga válida." }

        val id = UUID.randomUUID().toString()
        val filename = DestinationCommitter.sanitizeFilename(
            game.downloadFilename.ifBlank { game.file.substringAfterLast('/').substringAfterLast('\\').ifBlank { game.name } }
        )
        val partialPath = File(stagingDir, "$id.partial").absolutePath
        val resolvedTreeUri = targetTreeUri?.takeIf { it.isNotBlank() } ?: prefsStore.getDownloadTreeUri().orEmpty()
        val record = DownloadRecord(
            id = id,
            gameId = game.id,
            consoleId = game.consoleId,
            name = game.name.ifBlank { filename },
            filename = filename,
            url = url,
            downloadType = if (game.isTorrent) DownloadType.TORRENT else DownloadType.HTTP,
            torrentFilePath = if (game.isTorrent) game.torrentFilePath else "",
            status = DownloadStatus.QUEUED,
            totalBytes = game.sizeBytes.coerceAtLeast(0L),
            targetTreeUri = resolvedTreeUri,
            stagingPath = partialPath,
            coverPath = coverPath.orEmpty()
        )

        mutateQueue(persist = true) { list -> listOf(record) + list }
        launchDownloadJob(id)
        return record
    }

    fun resumeDownload(downloadId: String) {
        val current = _downloads.value.firstOrNull { it.id == downloadId } ?: return
        if (current.isActive || current.status == DownloadStatus.COMPLETED) return
        if (current.status == DownloadStatus.CANCELLED) {
            updateRecord(downloadId, persist = true) {
                it.copy(
                    status = DownloadStatus.QUEUED,
                    downloadedBytes = 0L,
                    downloadSpeed = 0L,
                    etaSeconds = null,
                    stalled = false,
                    peers = 0,
                    error = ""
                )
            }
        } else {
            updateRecord(downloadId, persist = true) {
                it.copy(
                    status = DownloadStatus.QUEUED,
                    downloadSpeed = 0L,
                    etaSeconds = null,
                    stalled = false,
                    error = ""
                )
            }
        }
        launchDownloadJob(downloadId)
    }

    fun pauseDownload(downloadId: String) {
        val current = _downloads.value.firstOrNull { it.id == downloadId } ?: return
        if (!current.isActive) return
        cancelReasons[downloadId] = "pause"
        updateRecord(downloadId, persist = false) { it.copy(status = DownloadStatus.PAUSING) }
        activeJobs[downloadId]?.cancel()
    }

    fun cancelDownload(downloadId: String) {
        val current = _downloads.value.firstOrNull { it.id == downloadId } ?: return
        if (current.status == DownloadStatus.COMPLETED) return
        if (activeJobs.containsKey(downloadId)) {
            cancelReasons[downloadId] = "cancel"
            updateRecord(downloadId, persist = false) { it.copy(status = DownloadStatus.CANCELLING) }
            activeJobs[downloadId]?.cancel()
        } else {
            cleanupDownloadStaging(current)
            updateRecord(downloadId, persist = true) {
                it.copy(
                    status = DownloadStatus.CANCELLED,
                    downloadedBytes = 0L,
                    downloadSpeed = 0L,
                    etaSeconds = null,
                    stalled = false,
                    peers = 0,
                    error = ""
                )
            }
        }
    }

    fun clearFinishedDownloads() {
        mutateQueue(persist = true) { list ->
            list.filterNot {
                it.status == DownloadStatus.COMPLETED ||
                    it.status == DownloadStatus.CANCELLED ||
                    it.status == DownloadStatus.FAILED
            }
        }
    }

    fun removeDownload(downloadId: String) {
        val current = _downloads.value.firstOrNull { it.id == downloadId } ?: return
        if (current.isActive) return
        cleanupDownloadStaging(current)
        mutateQueue(persist = true) { list -> list.filterNot { it.id == downloadId } }
    }

    private fun launchDownloadJob(downloadId: String) {
        if (activeJobs.containsKey(downloadId)) return
        ensureForegroundServiceRunning()

        val job = scope.launch {
            val estimator = SpeedEtaEstimator()
            estimators[downloadId] = estimator
            cancelReasons.remove(downloadId)
            var lastUiPushMs = 0L

            updateRecord(downloadId, persist = true) {
                it.copy(status = DownloadStatus.DOWNLOADING, error = "", stalled = false)
            }

            try {
                val record = _downloads.value.firstOrNull { it.id == downloadId } ?: return@launch
                val completedFile: File = if (record.downloadType == DownloadType.TORRENT) {
                    torrentEngine.downloadSelectedFile(
                        downloadId = downloadId,
                        torrentUrl = record.url,
                        torrentFilePath = record.torrentFilePath
                    ) { downloaded, total, peers, liveRate ->
                        val now = System.currentTimeMillis()
                        val est = estimator.sample(downloaded, total, now)
                        val effectiveSpeed = if (est.downloadSpeed > 0L) est.downloadSpeed else liveRate
                        val effectiveStalled = est.stalled && liveRate <= 0L
                        val effectiveEta = when {
                            total <= 0L -> null
                            downloaded >= total -> 0L
                            effectiveStalled || effectiveSpeed <= 0L -> null
                            else -> kotlin.math.ceil((total - downloaded).toDouble() / effectiveSpeed.toDouble()).toLong().coerceAtLeast(1L)
                        }
                        if (now - lastUiPushMs >= 250L || (total > 0L && downloaded >= total)) {
                            lastUiPushMs = now
                            updateRecord(downloadId, persist = false) {
                                it.copy(
                                    downloadedBytes = downloaded,
                                    totalBytes = if (total > 0L) total else it.totalBytes,
                                    downloadSpeed = if (effectiveStalled) 0L else effectiveSpeed,
                                    etaSeconds = effectiveEta,
                                    stalled = effectiveStalled,
                                    peers = peers
                                )
                            }
                        }
                    }
                } else {
                    val partialFile = File(record.stagingPath.ifBlank { File(stagingDir, "$downloadId.partial").absolutePath })
                    httpEngine.downloadToPartial(
                        url = record.url,
                        partialFile = partialFile,
                        archiveCredentials = prefsStore.getArchiveCredentials(),
                        knownTotalBytes = record.totalBytes
                    ) { downloaded, total ->
                        val now = System.currentTimeMillis()
                        val est = estimator.sample(downloaded, total, now)
                        if (now - lastUiPushMs >= 250L || (total > 0L && downloaded >= total)) {
                            lastUiPushMs = now
                            updateRecord(downloadId, persist = false) {
                                it.copy(
                                    downloadedBytes = downloaded,
                                    totalBytes = if (total > 0L) total else it.totalBytes,
                                    downloadSpeed = est.downloadSpeed,
                                    etaSeconds = est.etaSeconds,
                                    stalled = est.stalled
                                )
                            }
                        }
                    }
                    partialFile
                }

                updateRecord(downloadId, persist = false) {
                    it.copy(status = DownloadStatus.FINALIZING, downloadSpeed = 0L, etaSeconds = 0L, stalled = false)
                }

                val latest = _downloads.value.firstOrNull { it.id == downloadId } ?: record
                val finalSize = completedFile.length()
                val consoleFolder = resolveConsoleFolder(latest.consoleId)
                val commitResult = DestinationCommitter.commitFile(
                    context = context,
                    sourceFile = completedFile,
                    desiredFilename = latest.filename,
                    safTreeUriString = latest.targetTreeUri.ifBlank { prefsStore.getDownloadTreeUri() },
                    consoleFolder = consoleFolder
                )
                if (latest.downloadType == DownloadType.TORRENT) {
                    torrentEngine.cleanupStaging(downloadId)
                }

                val completedRecord = latest.copy(
                    status = DownloadStatus.COMPLETED,
                    downloadedBytes = finalSize,
                    totalBytes = finalSize,
                    downloadSpeed = 0L,
                    etaSeconds = null,
                    stalled = false,
                    peers = 0,
                    error = "",
                    destinationDisplay = commitResult.displayPath,
                    destinationUri = commitResult.destinationUri
                )
                updateRecord(downloadId, persist = true) { completedRecord }
                runCatching { onDownloadCompleted(completedRecord) }
            } catch (_: CancellationException) {
                val reason = cancelReasons.remove(downloadId) ?: "pause"
                val latest = _downloads.value.firstOrNull { it.id == downloadId }
                if (reason == "cancel") {
                    if (latest != null) cleanupDownloadStaging(latest)
                    updateRecord(downloadId, persist = true) {
                        it.copy(
                            status = DownloadStatus.CANCELLED,
                            downloadedBytes = 0L,
                            downloadSpeed = 0L,
                            etaSeconds = null,
                            stalled = false,
                            peers = 0,
                            error = ""
                        )
                    }
                } else {
                    updateRecord(downloadId, persist = true) {
                        it.copy(
                            status = DownloadStatus.PAUSED,
                            downloadSpeed = 0L,
                            etaSeconds = null,
                            stalled = false,
                            peers = 0
                        )
                    }
                }
            } catch (e: Exception) {
                val failedRecord = _downloads.value.firstOrNull { it.id == downloadId }
                updateRecord(downloadId, persist = true) {
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        downloadSpeed = 0L,
                        etaSeconds = null,
                        stalled = false,
                        peers = 0,
                        error = e.message ?: "Error inesperado durante la descarga."
                    )
                }
                if (failedRecord != null) {
                    runCatching { onDownloadFailed(failedRecord) }
                }
            } finally {
                activeJobs.remove(downloadId)
                estimators.remove(downloadId)
            }
        }
        activeJobs[downloadId] = job
    }

    private fun cleanupDownloadStaging(record: DownloadRecord) {
        if (record.downloadType == DownloadType.TORRENT) {
            torrentEngine.cleanupStaging(record.id)
        } else if (record.stagingPath.isNotBlank()) {
            runCatching { File(record.stagingPath).delete() }
        }
    }

    private fun ensureForegroundServiceRunning() {
        val intent = Intent(context, DownloadForegroundService::class.java)
        runCatching { ContextCompat.startForegroundService(context, intent) }
    }

    private fun updateRecord(id: String, persist: Boolean, transform: (DownloadRecord) -> DownloadRecord) {
        mutateQueue(persist) { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    @Synchronized
    private fun mutateQueue(persist: Boolean, transform: (List<DownloadRecord>) -> List<DownloadRecord>) {
        val next = transform(_downloads.value)
        _downloads.value = next
        if (persist) {
            prefsStore.saveDownloadQueue(next)
        }
    }
}
