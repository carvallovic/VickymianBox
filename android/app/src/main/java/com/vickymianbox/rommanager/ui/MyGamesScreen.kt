package com.vickymianbox.rommanager.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.vickymianbox.rommanager.emulator.LocalRomEntry
import com.vickymianbox.rommanager.emulator.LocalRomSource
import com.vickymianbox.rommanager.emulator.ResolvedSystemRuntime
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.NeonAmber
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import java.io.File

@Composable
fun MyGamesScreen(
    state: MainUiState,
    resolveRuntime: (String) -> ResolvedSystemRuntime?,
    onSearchChange: (String) -> Unit,
    onConsoleFilterChange: (String) -> Unit,
    onScanNow: () -> Unit,
    onPickLocalFolder: () -> Unit,
    onGoToConsoles: () -> Unit,
    onPlayRom: (LocalRomEntry) -> Unit,
    onRemoveEntry: (LocalRomEntry) -> Unit
) {
    val allLocal = state.localRoms
    val consoleCounts = allLocal.groupingBy { it.consoleId }.eachCount()
        .entries
        .sortedByDescending { it.value }

    val term = state.myGamesSearch.trim().lowercase()
    val filtered = allLocal.filter { entry ->
        (state.myGamesConsoleFilter.isEmpty() || entry.consoleId == state.myGamesConsoleFilter) &&
            (term.isEmpty() ||
                entry.title.lowercase().contains(term) ||
                entry.filename.lowercase().contains(term) ||
                entry.consoleId.lowercase().contains(term))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Cabecera
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = BgCard,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF0E262A),
                                Color(0xFF171E3E),
                                Color(0xFF121936)
                            )
                        )
                    )
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NeonEmerald.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.SportsEsports,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "BIBLIOTECA LOCAL",
                        color = NeonEmerald,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "Mis juegos",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${allLocal.size} ${if (allLocal.size == 1) "juego listo" else "juegos listos"} para ejecutar",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onPickLocalFolder) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Carpeta local", tint = NeonCyan)
                }
                IconButton(onClick = onScanNow, enabled = !state.localScanBusy) {
                    if (state.localScanBusy) {
                        CircularProgressIndicator(
                            color = NeonEmerald,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Escanear carpetas", tint = NeonEmerald)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (allLocal.isNotEmpty()) {
            OutlinedTextField(
                value = state.myGamesSearch,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar en Mis juegos…", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan) },
                trailingIcon = {
                    if (state.myGamesSearch.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Limpiar", tint = TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = BgCard,
                    unfocusedContainerColor = BgCard,
                    focusedBorderColor = NeonEmerald,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )

            if (consoleCounts.size > 1) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = state.myGamesConsoleFilter.isEmpty(),
                            onClick = { onConsoleFilterChange("") },
                            label = { Text("Todas (${allLocal.size})", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = NeonEmerald,
                                containerColor = BgCard,
                                labelColor = TextSecondary
                            )
                        )
                    }
                    items(consoleCounts, key = { it.key }) { (consoleId, count) ->
                        val label = resolveRuntime(consoleId)?.name ?: consoleId.uppercase()
                        FilterChip(
                            selected = state.myGamesConsoleFilter == consoleId,
                            onClick = { onConsoleFilterChange(consoleId) },
                            label = { Text("$label ($count)", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = NeonEmerald,
                                containerColor = BgCard,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }

        when {
            allLocal.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    ) {
                        Icon(
                            Icons.Default.SportsEsports,
                            contentDescription = null,
                            tint = NeonCyan.copy(alpha = 0.6f),
                            modifier = Modifier.size(54.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Todavía no hay juegos locales",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Descarga cualquier título desde el catálogo o escanea tu carpeta local con subcarpetas por consola (roms/snes/, roms/gba/, etc.).",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onGoToConsoles,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonCyan,
                                    contentColor = Color(0xFF041320)
                                )
                            ) {
                                Text("Explorar catálogo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onPickLocalFolder,
                                border = BorderStroke(1.dp, NeonEmerald)
                            ) {
                                Text("Elegir carpeta ROMs", color = NeonEmerald, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onScanNow,
                            enabled = !state.localScanBusy,
                            border = BorderStroke(1.dp, BorderSubtle)
                        ) {
                            Text(
                                if (state.localScanBusy) "Escaneando…" else "Escanear carpetas actuales",
                                color = TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            filtered.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Sin resultados", color = TextPrimary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("No hay juegos locales que coincidan con tu búsqueda.", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 270.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        val runtime = resolveRuntime(entry.consoleId)
                        LocalRomCard(
                            entry = entry,
                            runtime = runtime,
                            onPlay = { onPlayRom(entry) },
                            onRemove = { onRemoveEntry(entry) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalRomCard(
    entry: LocalRomEntry,
    runtime: ResolvedSystemRuntime?,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val needsExtract = runtime?.shouldExtractArchive(entry.filename) == true
    val consoleLabel = runtime?.name ?: entry.consoleId.uppercase()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgCard,
        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgCardElevated),
                    contentAlignment = Alignment.Center
                ) {
                    val cover = entry.coverPath?.takeIf { File(it).exists() }
                    if (cover != null) {
                        AsyncImage(
                            model = File(cover),
                            contentDescription = entry.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        SubcomposeAsyncImage(
                            model = consoleIconAssetUri(entry.consoleId),
                            contentDescription = consoleLabel,
                            modifier = Modifier.size(40.dp),
                            contentScale = ContentScale.Fit,
                            error = {
                                Icon(
                                    Icons.Default.SportsEsports,
                                    contentDescription = null,
                                    tint = NeonEmerald,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = consoleLabel,
                        color = NeonCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.filename,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Quitar de la lista",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (runtime != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = NeonCyan.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = runtime.runtimeBadgeLabel,
                            color = NeonCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (needsExtract) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = NeonAmber.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "Auto-extraer",
                            color = NeonAmber,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (entry.sizeBytes > 0L) {
                    Text(
                        text = formatBytesEs(entry.sizeBytes),
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append(if (entry.sourceKind == LocalRomSource.DOWNLOADED) "Descargado" else "Carpeta local")
                    if (entry.displayPath.isNotBlank()) append(" · ${entry.displayPath}")
                },
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonEmerald,
                    contentColor = Color(0xFF052418)
                ),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Jugar", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
