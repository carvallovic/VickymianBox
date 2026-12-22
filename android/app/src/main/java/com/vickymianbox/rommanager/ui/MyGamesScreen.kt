package com.vickymianbox.rommanager.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.ImageSearch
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
    onRequestAutoCover: (LocalRomEntry) -> Unit,
    onChangeCover: (LocalRomEntry) -> Unit,
    onPlayRom: (LocalRomEntry) -> Unit,
    onRemoveEntry: (LocalRomEntry) -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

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
            .padding(
                horizontal = if (isLandscape) 10.dp else 16.dp,
                vertical = if (isLandscape) 6.dp else 12.dp
            )
    ) {
        if (isLandscape) {
            // Cabecera compacta en una sola fila (~38dp) para dejar casi toda la pantalla a los juegos
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(NeonEmerald.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.SportsEsports,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Text(
                    text = "Mis juegos",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = NeonEmerald.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = "${allLocal.size}",
                        color = NeonEmerald,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }

                if (allLocal.isNotEmpty()) {
                    CompactInlineSearchField(
                        value = state.myGamesSearch,
                        onValueChange = onSearchChange,
                        placeholder = "Buscar en Mis juegos…",
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }

                IconButton(
                    onClick = onPickLocalFolder,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = "Carpeta local",
                        tint = NeonCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onScanNow,
                    enabled = !state.localScanBusy,
                    modifier = Modifier.size(32.dp)
                ) {
                    if (state.localScanBusy) {
                        CircularProgressIndicator(
                            color = NeonEmerald,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Escanear carpetas",
                            tint = NeonEmerald,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            if (allLocal.isNotEmpty() && consoleCounts.size > 1) {
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        CompactConsoleFilterPill(
                            label = "Todas (${allLocal.size})",
                            selected = state.myGamesConsoleFilter.isEmpty(),
                            onClick = { onConsoleFilterChange("") }
                        )
                    }
                    items(consoleCounts, key = { it.key }) { (consoleId, count) ->
                        val label = resolveRuntime(consoleId)?.name ?: consoleId.uppercase()
                        CompactConsoleFilterPill(
                            label = "$label ($count)",
                            selected = state.myGamesConsoleFilter == consoleId,
                            onClick = { onConsoleFilterChange(consoleId) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
        } else {
            // Cabecera en modo vertical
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
                            modifier = Modifier.size(if (isLandscape) 38.dp else 54.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Todavía no hay juegos locales",
                            color = TextPrimary,
                            fontSize = if (isLandscape) 15.sp else 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Descarga cualquier título desde el catálogo o escanea tu carpeta local con subcarpetas por consola (roms/snes/, roms/gba/, etc.).",
                            color = TextSecondary,
                            fontSize = if (isLandscape) 12.sp else 13.sp
                        )
                        Spacer(Modifier.height(12.dp))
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
                        if (!isLandscape) {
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

            isLandscape -> {
                // En horizontal: mínimo 4 juegos por fila (5+ en pantallas anchas/tablets) con tarjetas visuales de portada
                val landscapeColumns = maxOf(4, (configuration.screenWidthDp - 96) / 155)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(landscapeColumns),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        LaunchedEffect(entry.id, entry.coverPath) {
                            if (entry.coverPath.isNullOrBlank() || !File(entry.coverPath).exists()) {
                                onRequestAutoCover(entry)
                            }
                        }
                        val runtime = resolveRuntime(entry.consoleId)
                        LandscapeLocalRomCard(
                            entry = entry,
                            runtime = runtime,
                            isLoadingCover = entry.id in state.loadingLocalCoverIds,
                            onChangeCover = { onChangeCover(entry) },
                            onPlay = { onPlayRom(entry) },
                            onRemove = { onRemoveEntry(entry) }
                        )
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
                        LaunchedEffect(entry.id, entry.coverPath) {
                            if (entry.coverPath.isNullOrBlank() || !File(entry.coverPath).exists()) {
                                onRequestAutoCover(entry)
                            }
                        }
                        val runtime = resolveRuntime(entry.consoleId)
                        LocalRomCard(
                            entry = entry,
                            runtime = runtime,
                            isLoadingCover = entry.id in state.loadingLocalCoverIds,
                            onChangeCover = { onChangeCover(entry) },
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
internal fun CompactInlineSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    accentColor: Color = NeonEmerald,
    onClear: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = BgCard,
        border = BorderStroke(1.dp, if (value.isNotEmpty()) accentColor else BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = NeonCyan,
                modifier = Modifier.size(16.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 12.sp
                    ),
                    cursorBrush = SolidColor(accentColor),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Limpiar",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { (onClear ?: { onValueChange("") })() }
                )
            }
        }
    }
}

@Composable
internal fun CompactConsoleFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: Color = NeonEmerald
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) accentColor.copy(alpha = 0.22f) else BgCard,
        border = BorderStroke(1.dp, if (selected) accentColor else BorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) accentColor else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LandscapeLocalRomCard(
    entry: LocalRomEntry,
    runtime: ResolvedSystemRuntime?,
    isLoadingCover: Boolean,
    onChangeCover: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val consoleLabel = runtime?.name ?: entry.consoleId.uppercase()
    val metaText = buildString {
        if (runtime != null) append(runtime.runtimeBadgeLabel)
        if (entry.sizeBytes > 0L) {
            if (isNotEmpty()) append(" · ")
            append(formatBytesEs(entry.sizeBytes))
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
        shape = RoundedCornerShape(12.dp),
        color = BgCard,
        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.36f))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1A2250), Color(0xFF331849), Color(0xFF14274A))
                        )
                    ),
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
                } else if (isLoadingCover) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = NeonCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Cargando carátula…",
                            color = TextSecondary,
                            fontSize = 8.sp,
                            maxLines = 1
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Default.SportsEsports,
                            contentDescription = null,
                            tint = NeonCyan.copy(alpha = 0.45f),
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "Sin carátula",
                            color = TextSecondary.copy(alpha = 0.75f),
                            fontSize = 8.sp,
                            maxLines = 1
                        )
                    }
                }

                // Degradado inferior sutil para contraste del botón de inicio y badges
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                )

                // Etiqueta de consola arriba a la izquierda (dejando margen para el botón quitar)
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = BgDeep.copy(alpha = 0.80f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 5.dp, top = 5.dp, end = 32.dp)
                ) {
                    Text(
                        text = consoleLabel,
                        color = NeonCyan,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }

                // Botón discreto quitar arriba a la derecha
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(BgDeep.copy(alpha = 0.76f))
                        .clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Quitar de la lista",
                        tint = TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }

                // Botón discreto para buscar o cambiar carátula abajo a la izquierda
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(BgDeep.copy(alpha = 0.76f))
                        .clickable(onClick = onChangeCover),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.ImageSearch,
                        contentDescription = "Buscar carátula",
                        tint = if (cover == null) NeonCyan else TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }

                // Indicador de ejecución rápida abajo a la derecha
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(NeonEmerald),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Jugar",
                        tint = Color(0xFF052418),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = entry.title,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (metaText.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = metaText,
                        color = TextSecondary,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalRomCard(
    entry: LocalRomEntry,
    runtime: ResolvedSystemRuntime?,
    isLoadingCover: Boolean,
    onChangeCover: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val needsExtract = runtime?.shouldExtractArchive(entry.filename) == true
    val isAlreadyExtracted = entry.hasReadyExtractedRom()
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
                        .width(64.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF1A2250), Color(0xFF331849), Color(0xFF14274A))
                            )
                        )
                        .clickable(onClick = onChangeCover),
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
                    } else if (isLoadingCover) {
                        CircularProgressIndicator(
                            color = NeonCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            Icons.Default.SportsEsports,
                            contentDescription = "Buscar carátula",
                            tint = NeonCyan.copy(alpha = 0.5f),
                            modifier = Modifier.size(26.dp)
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = onChangeCover, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.ImageSearch,
                            contentDescription = "Buscar carátula",
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Quitar de la lista",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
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
                        color = if (isAlreadyExtracted) NeonEmerald.copy(alpha = 0.16f) else NeonAmber.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = if (isAlreadyExtracted) "Listo (descomprimido)" else "Descompresión 1 vez",
                            color = if (isAlreadyExtracted) NeonEmerald else NeonAmber,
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
