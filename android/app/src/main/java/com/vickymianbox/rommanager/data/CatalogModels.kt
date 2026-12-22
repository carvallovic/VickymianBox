package com.vickymianbox.rommanager.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        return if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            (element as? JsonPrimitive)?.contentOrNull ?: ""
        } else {
            decoder.decodeString()
        }
    }

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}

@Serializable
data class ConsoleSummary(
    val id: String,
    val name: String,
    val count: Int,
    val rawCount: Int = count
)

@Serializable
data class GameEntry(
    val id: String,
    val name: String = "",
    val file: String = "",
    val downloadFilename: String = "",
    val category: String = "",
    val url: String = "",
    val isTorrent: Boolean = false,
    val torrentUrl: String = "",
    val torrentFilePath: String = "",
    val sizeBytes: Long = 0L,
    val img: String = "",
    val description: String = "",
    @Serializable(with = FlexibleStringSerializer::class)
    val players: String = "",
    val genre: String = "",
    val developer: String = "",
    val publisher: String = "",
    val region: String = "",
    val language: String = "",
    val languages: List<String> = emptyList(),
    @Serializable(with = FlexibleStringSerializer::class)
    val year: String = "",
    val consoleId: String = "",
    val consoleName: String = "",
    val consoleShortName: String = "",
    val icon: String = "▦",
    val theme: String = "default"
) {
    val yearInt: Int?
        get() = year.toIntOrNull()
}

data class GameGroup(
    val id: String,
    val consoleId: String,
    val primary: GameEntry,
    val variants: List<GameEntry>,
    val mergedLanguages: List<String>,
    val coverPath: String? = null
) {
    val name: String get() = primary.name
    val hasDownload: Boolean get() = variants.any { it.url.isNotBlank() || it.torrentUrl.isNotBlank() }
    val versionCount: Int get() = variants.size
}

data class ConsoleCatalogData(
    val console: ConsoleSummary,
    val games: List<GameEntry>,
    val gameGroups: List<List<String>>
)

@Serializable
enum class DownloadType {
    HTTP,
    TORRENT
}

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSING,
    PAUSED,
    FINALIZING,
    CANCELLING,
    COMPLETED,
    CANCELLED,
    FAILED
}

@Serializable
data class DownloadRecord(
    val id: String,
    val gameId: String = "",
    val consoleId: String = "",
    val name: String,
    val filename: String,
    val url: String,
    val downloadType: DownloadType = DownloadType.HTTP,
    val torrentFilePath: String = "",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadSpeed: Long = 0L,
    val etaSeconds: Long? = null,
    val stalled: Boolean = false,
    val peers: Int = 0,
    val error: String = "",
    val destinationDisplay: String = "",
    val destinationUri: String = "",
    val targetTreeUri: String = "",
    val stagingPath: String = "",
    val coverPath: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED ||
            status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.PAUSING ||
            status == DownloadStatus.FINALIZING ||
            status == DownloadStatus.CANCELLING

    val progressPercent: Int
        get() = when {
            status == DownloadStatus.COMPLETED -> 100
            totalBytes > 0L -> ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            else -> 0
        }
}

@Serializable
data class ArchiveCredentials(
    val email: String,
    val password: String
)

@Serializable
data class ScreenScraperCredentials(
    val devId: String,
    val devPassword: String,
    val username: String = "",
    val password: String = "",
    val maxThreads: Int = 1
)

enum class ArtworkProvider(val label: String) {
    LIBRETRO("Libretro"),
    SCREENSCRAPER("ScreenScraper"),
    THEGAMESDB("TheGamesDB")
}

@Serializable
data class ArtworkCandidate(
    val id: String,
    val title: String,
    val platform: String = "",
    val year: String = "",
    val imageUrl: String,
    val provider: String
)

data class ArtworkSearchResponse(
    val provider: ArtworkProvider,
    val results: List<ArtworkCandidate>,
    val cached: Boolean = false,
    val remainingAllowance: Int? = null,
    val note: String = ""
)
