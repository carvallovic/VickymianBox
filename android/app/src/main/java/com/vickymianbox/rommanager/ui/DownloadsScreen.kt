package com.vickymianbox.rommanager.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.DownloadStatus
import com.vickymianbox.rommanager.data.DownloadType
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary

@Composable
fun DownloadsScreen(
    downloads: List<DownloadRecord>,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onPlayCompleted: (DownloadRecord) -> Unit,
    onOpenFolder: (DownloadRecord) -> Unit,
    onClearFinished: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val hasFinished = downloads.any {
        it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELLED || it.status == DownloadStatus.FAILED
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(
                horizontal = if (isLandscape) 10.dp else 16.dp,
                vertical = if (isLandscape) 6.dp else 12.dp
            )
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Descargas", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = NeonCyan.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "${downloads.size}",
                            color = NeonCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                if (hasFinished) {
                    OutlinedButton(
                        onClick = onClearFinished,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Limpiar finalizadas", color = TextPrimary, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("ACTIVIDAD", color = NeonMagenta, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Text("Descargas", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Controla tus descargas y reanúdalas incluso tras cerrar la app.", color = TextSecondary, fontSize = 12.sp)
                }
                if (hasFinished) {
                    OutlinedButton(
                        onClick = onClearFinished,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Limpiar finalizadas", color = TextPrimary, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }

        if (downloads.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No hay descargas", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Las descargas que inicies aparecerán aquí.", color = TextSecondary, fontSize = 13.sp)
                }
            }
        } else if (isLandscape) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                gridItems(downloads, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onPause = { onPause(item.id) },
                        onResume = { onResume(item.id) },
                        onCancel = { onCancel(item.id) },
                        onPlay = { onPlayCompleted(item) },
                        onOpenFolder = { onOpenFolder(item) }
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(downloads, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        onPause = { onPause(item.id) },
                        onResume = { onResume(item.id) },
                        onCancel = { onCancel(item.id) },
                        onPlay = { onPlayCompleted(item) },
                        onOpenFolder = { onOpenFolder(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadRecord,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onPlay: () -> Unit,
    onOpenFolder: () -> Unit
) {
    val isCompleted = item.status == DownloadStatus.COMPLETED
    val isCancelled = item.status == DownloadStatus.CANCELLED
    val isDownloading = item.status == DownloadStatus.DOWNLOADING

    val cardColor = when {
        isCompleted -> Color(0xFF0E2528)
        else -> BgCard
    }
    val borderColor = when {
        isCompleted -> NeonEmerald.copy(alpha = 0.55f)
        else -> BorderSubtle
    }
    val statusColor = when (item.status) {
        DownloadStatus.COMPLETED -> NeonEmerald
        DownloadStatus.FAILED -> ErrorCoral
        DownloadStatus.CANCELLED -> TextSecondary
        DownloadStatus.DOWNLOADING -> NeonCyan
        else -> TextPrimary
    }
    val statusLabel = when (item.status) {
        DownloadStatus.QUEUED -> "Iniciando"
        DownloadStatus.DOWNLOADING -> "Descargando"
        DownloadStatus.PAUSING -> "Pausando"
        DownloadStatus.PAUSED -> "Pausada"
        DownloadStatus.FINALIZING -> "Finalizando"
        DownloadStatus.CANCELLING -> "Cancelando"
        DownloadStatus.COMPLETED -> "Completada"
        DownloadStatus.CANCELLED -> "Cancelada"
        DownloadStatus.FAILED -> "Error"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isCancelled) 0.58f else 1f),
        shape = RoundedCornerShape(14.dp),
        color = cardColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = statusLabel,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(2.dp))
            Text(
                text = if (item.downloadType == DownloadType.TORRENT) "${item.filename} · Torrent" else item.filename,
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (isDownloading || item.status == DownloadStatus.PAUSED || isCompleted || item.status == DownloadStatus.FINALIZING) {
                Spacer(Modifier.height(10.dp))
                val barColor = if (isCompleted) NeonEmerald else NeonCyan
                if (item.isActive && item.totalBytes <= 0L) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = barColor,
                        trackColor = BgCardElevated
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { item.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = barColor,
                        trackColor = BgCardElevated
                    )
                }

                Spacer(Modifier.height(6.dp))
                val liveMetrics = if (isDownloading) {
                    buildList {
                        if (item.downloadSpeed > 0L) add("${formatBytesEs(item.downloadSpeed)}/s")
                        if (item.downloadType == DownloadType.TORRENT) {
                            add("${item.peers} ${if (item.peers == 1) "peer" else "peers"}")
                        }
                        when {
                            item.stalled && item.downloadType == DownloadType.TORRENT && item.peers == 0 ->
                                add("Buscando peers (DHT / trackers)…")
                            item.stalled -> add("Esperando datos del servidor…")
                            item.totalBytes > 0L -> {
                                val eta = item.etaSeconds
                                when {
                                    eta != null && eta > 0L -> add("~${formatDurationEs(eta)} restantes")
                                    eta == 0L -> add("Finalizando…")
                                    else -> add("Calculando tiempo…")
                                }
                            }
                        }
                    }.joinToString(" · ")
                } else ""

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = buildString {
                            append(formatBytesEs(item.downloadedBytes))
                            if (item.totalBytes > 0L) append(" / ${formatBytesEs(item.totalBytes)}")
                            if (liveMetrics.isNotEmpty()) append(" · $liveMetrics")
                        },
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (item.totalBytes > 0L || isCompleted) "${item.progressPercent}%" else "…",
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (isCompleted && item.destinationDisplay.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Guardado en: ${item.destinationDisplay}",
                    color = NeonEmerald,
                    fontSize = 11.sp
                )
            }

            if (item.error.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(item.error, color = ErrorCoral, fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.QUEUED) {
                    Button(
                        onClick = onPause,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Pausar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        border = BorderStroke(1.dp, NeonMagenta.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Cancelar", color = TextPrimary, fontSize = 12.sp)
                    }
                } else if (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.FAILED) {
                    Button(
                        onClick = onResume,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Reanudar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Cancelar", color = TextPrimary, fontSize = 12.sp)
                    }
                } else if (isCancelled) {
                    Button(
                        onClick = onResume,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Descargar nuevamente", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (isCompleted) {
                    Button(
                        onClick = onPlay,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonEmerald,
                            contentColor = Color(0xFF052418)
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Jugar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onOpenFolder,
                        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = NeonEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Abrir carpeta", color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
