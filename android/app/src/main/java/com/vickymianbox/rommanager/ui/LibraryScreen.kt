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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.vickymianbox.rommanager.data.ArtworkCandidate
import com.vickymianbox.rommanager.data.ArtworkProvider
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.GameGroup
import com.vickymianbox.rommanager.emulator.LocalRomEntry
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonAmber
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import java.io.File

@Composable
fun LibraryScreen(
    state: MainUiState,
    localCountInConsole: Int,
    findLocalRom: (GameGroup) -> LocalRomEntry?,
    findLocalRomsForGroup: (GameGroup) -> Map<String, LocalRomEntry>,
    onBackToConsoles: () -> Unit,
    onSubViewChange: (LibrarySubView) -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (SortOption) -> Unit,
    onFiltersChange: (LibraryFilters) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMore: () -> Unit,
    onToggleFavorite: (GameGroup) -> Unit,
    onRequestAutoCover: (GameGroup) -> Unit,
    onOpenDetails: (GameGroup) -> Unit,
    onDismissDetails: () -> Unit,
    onPlayGroup: (GameGroup) -> Unit,
    onPlayLocalRom: (LocalRomEntry) -> Unit,
    onDownloadGroup: (GameGroup) -> Unit,
    onDownloadVariant: (GameEntry) -> Unit,
    onDismissVersionPicker: () -> Unit,
    onOpenArtworkSearch: (GameGroup) -> Unit,
    onDismissArtworkSearch: () -> Unit,
    onUpdateArtworkQuery: (String) -> Unit,
    onRunArtworkSearch: (ArtworkProvider, Boolean) -> Unit,
    onSelectArtwork: (ArtworkCandidate) -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activeConsole = state.activeConsole
    var showFiltersPanel by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(
                horizontal = if (isLandscape) 10.dp else 16.dp,
                vertical = if (isLandscape) 6.dp else 10.dp
            )
    ) {
        if (isLandscape) {
            // Barra superior compacta en una sola fila (~38dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = onBackToConsoles,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Todas las consolas",
                        tint = NeonCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = activeConsole?.name ?: "Catálogo",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 170.dp)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = NeonCyan.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "${state.filteredGroups.size}",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                CompactInlineSearchField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Buscar juego…",
                    accentColor = NeonCyan,
                    onClear = onClearFilters,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                )
                Box {
                    IconButton(
                        onClick = { showSortMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "Ordenar",
                            tint = NeonCyan,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        SortOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        color = if (state.sortOption == option) NeonCyan else TextPrimary
                                    )
                                },
                                onClick = {
                                    showSortMenu = false
                                    onSortChange(option)
                                }
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { showFiltersPanel = !showFiltersPanel },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.FilterList,
                        contentDescription = "Filtros",
                        tint = if (state.filters.activeCount > 0 || showFiltersPanel) NeonMagenta else NeonCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(Modifier.height(5.dp))

            // Sub-vistas compactas (~26dp)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(LibrarySubView.entries) { view ->
                    val count = when (view) {
                        LibrarySubView.ALL -> state.allGroups.size
                        LibrarySubView.MY_GAMES -> localCountInConsole
                        LibrarySubView.FAVORITES -> state.allGroups.count { g -> g.variants.any { it.id in state.favorites } }
                        LibrarySubView.RECENT -> null
                    }
                    val isMyGames = view == LibrarySubView.MY_GAMES
                    CompactConsoleFilterPill(
                        label = if (count != null) "${view.label} ($count)" else view.label,
                        selected = state.subView == view,
                        onClick = { onSubViewChange(view) },
                        accentColor = if (isMyGames) NeonEmerald else NeonCyan
                    )
                }
            }

            if (showFiltersPanel) {
                Spacer(Modifier.height(6.dp))
                FiltersBar(
                    filters = state.filters,
                    options = state.filterOptions,
                    onChange = onFiltersChange,
                    onClear = onClearFilters
                )
            }

            Spacer(Modifier.height(6.dp))
        } else {
            // Barra superior de consola activa (vertical)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackToConsoles) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Todas las consolas", tint = NeonCyan)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeConsole?.name ?: "Catálogo",
                        color = TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${state.filteredGroups.size} juegos en esta vista · ${state.allGroups.size} totales",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Ordenar", tint = NeonCyan)
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        SortOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        color = if (state.sortOption == option) NeonCyan else TextPrimary
                                    )
                                },
                                onClick = {
                                    showSortMenu = false
                                    onSortChange(option)
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = { showFiltersPanel = !showFiltersPanel }) {
                    Icon(
                        Icons.Default.FilterList,
                        contentDescription = "Filtros",
                        tint = if (state.filters.activeCount > 0 || showFiltersPanel) NeonMagenta else NeonCyan
                    )
                }
            }

            // Sub-vistas (Todos / Mis juegos / Favoritos / Recientes)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibrarySubView.entries) { view ->
                    val count = when (view) {
                        LibrarySubView.ALL -> state.allGroups.size
                        LibrarySubView.MY_GAMES -> localCountInConsole
                        LibrarySubView.FAVORITES -> state.allGroups.count { g -> g.variants.any { it.id in state.favorites } }
                        LibrarySubView.RECENT -> null
                    }
                    val isMyGames = view == LibrarySubView.MY_GAMES
                    FilterChip(
                        selected = state.subView == view,
                        onClick = { onSubViewChange(view) },
                        label = { Text(if (count != null) "${view.label} ($count)" else view.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (isMyGames) NeonEmerald.copy(alpha = 0.2f) else NeonCyan.copy(alpha = 0.2f),
                            selectedLabelColor = if (isMyGames) NeonEmerald else NeonCyan,
                            containerColor = BgCard,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Búsqueda
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar por nombre de juego…", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty() || state.filters.activeCount > 0) {
                        IconButton(onClick = onClearFilters) {
                            Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda y filtros", tint = TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = BgCard,
                    unfocusedContainerColor = BgCard,
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )

            if (showFiltersPanel) {
                Spacer(Modifier.height(8.dp))
                FiltersBar(
                    filters = state.filters,
                    options = state.filterOptions,
                    onChange = onFiltersChange,
                    onClear = onClearFilters
                )
            }

            Spacer(Modifier.height(10.dp))
        }

        when {
            state.consoleLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = NeonCyan)
                        Spacer(Modifier.height(10.dp))
                        Text("Cargando ${activeConsole?.name ?: "catálogo"}…", color = TextSecondary)
                    }
                }
            }

            state.consoleError.isNotEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.consoleError, color = ErrorCoral)
                }
            }

            state.filteredGroups.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No encontramos juegos", color = TextPrimary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("Prueba otra búsqueda o limpia los filtros.", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }

            else -> {
                val visible = state.filteredGroups.take(state.visibleLimit)
                val gridColumns = if (isLandscape) {
                    GridCells.Fixed(maxOf(4, (configuration.screenWidthDp - 96) / 155))
                } else {
                    GridCells.Adaptive(minSize = 270.dp)
                }
                LazyVerticalGrid(
                    columns = gridColumns,
                    contentPadding = PaddingValues(bottom = if (isLandscape) 12.dp else 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visible, key = { it.id }) { group ->
                        LaunchedEffect(group.id, group.coverPath) {
                            if (group.coverPath == null) onRequestAutoCover(group)
                        }
                        val isFav = group.variants.any { it.id in state.favorites }
                        val localRom = findLocalRom(group)
                        if (isLandscape) {
                            LandscapeGameGroupCard(
                                group = group,
                                isFavorite = isFav,
                                localRom = localRom,
                                onToggleFavorite = { onToggleFavorite(group) },
                                onOpenDetails = { onOpenDetails(group) },
                                onPlay = { onPlayGroup(group) },
                                onDownload = { onDownloadGroup(group) }
                            )
                        } else {
                            GameGroupCard(
                                group = group,
                                isFavorite = isFav,
                                localRom = localRom,
                                onToggleFavorite = { onToggleFavorite(group) },
                                onOpenDetails = { onOpenDetails(group) },
                                onPlay = { onPlayGroup(group) },
                                onDownload = { onDownloadGroup(group) },
                                onChangeArtwork = { onOpenArtworkSearch(group) }
                            )
                        }
                    }

                    if (visible.size < state.filteredGroups.size) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    border = BorderStroke(1.dp, NeonCyan)
                                ) {
                                    Text(
                                        "Mostrar más juegos (${visible.size} de ${state.filteredGroups.size})",
                                        color = NeonCyan
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal: Ficha del juego
    state.detailGroup?.let { group ->
        GameDetailDialog(
            group = group,
            localRom = findLocalRom(group),
            onDismiss = onDismissDetails,
            onPlay = { onPlayGroup(group) },
            onDownload = { onDownloadGroup(group) },
            onSearchArtwork = { onOpenArtworkSearch(group) }
        )
    }

    // Modal: Elegir versión/región
    state.versionPickerGroup?.let { group ->
        VersionPickerDialog(
            group = group,
            localRomsByVariantId = findLocalRomsForGroup(group),
            onDismiss = onDismissVersionPicker,
            onPlayVariant = onPlayLocalRom,
            onSelectVariant = onDownloadVariant
        )
    }

    // Modal: Búsqueda manual de portadas (Libretro / ScreenScraper / TheGamesDB)
    if (state.manualArtwork.game != null) {
        ManualArtworkDialog(
            ui = state.manualArtwork,
            onDismiss = onDismissArtworkSearch,
            onQueryChange = onUpdateArtworkQuery,
            onSearch = onRunArtworkSearch,
            onSelectCandidate = onSelectArtwork
        )
    }
}

@Composable
private fun FiltersBar(
    filters: LibraryFilters,
    options: FilterOptions,
    onChange: (LibraryFilters) -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = BgCard,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filtros activos (${filters.activeCount})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                TextButton(onClick = onClear) {
                    Text("Limpiar", color = NeonMagenta, fontSize = 12.sp)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterSelectorChip("Categoría", filters.category, options.categories) {
                        onChange(filters.copy(category = it))
                    }
                }
                item {
                    FilterSelectorChip("Género", filters.genre, options.genres) {
                        onChange(filters.copy(genre = it))
                    }
                }
                item {
                    FilterSelectorChip("Idioma", filters.language, options.languages) {
                        onChange(filters.copy(language = it))
                    }
                }
                item {
                    FilterSelectorChip("Año", filters.year, options.years) {
                        onChange(filters.copy(year = it))
                    }
                }
                item {
                    FilterSelectorChip("Jugadores", filters.players, options.players) {
                        onChange(filters.copy(players = it))
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterSelectorChip(
    label: String,
    selected: String,
    values: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected.isNotEmpty(),
            onClick = { if (values.isNotEmpty()) expanded = true },
            enabled = values.isNotEmpty(),
            label = { Text(if (selected.isEmpty()) label else "$label: $selected", fontSize = 12.sp) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = NeonMagenta.copy(alpha = 0.2f),
                selectedLabelColor = NeonMagenta,
                containerColor = BgCardElevated,
                labelColor = TextSecondary
            )
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Todos", color = NeonCyan) },
                onClick = {
                    expanded = false
                    onSelect("")
                }
            )
            values.take(60).forEach { value ->
                DropdownMenuItem(
                    text = { Text(value, color = TextPrimary) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun LandscapeGameGroupCard(
    group: GameGroup,
    isFavorite: Boolean,
    localRom: LocalRomEntry?,
    onToggleFavorite: () -> Unit,
    onOpenDetails: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val game = group.primary
    val isInstalled = localRom != null
    val subtitle = buildList {
        if (game.year.isNotBlank()) add(game.year)
        if (game.genre.isNotBlank()) add(game.genre)
        if (group.versionCount > 1) add("${group.versionCount} ver.")
    }.joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails),
        shape = RoundedCornerShape(12.dp),
        color = BgCard,
        border = BorderStroke(1.dp, if (isInstalled) NeonEmerald.copy(alpha = 0.55f) else BorderSubtle)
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
                    )
            ) {
                if (group.coverPath != null) {
                    AsyncImage(
                        model = File(group.coverPath),
                        contentDescription = "Portada de ${game.name}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(
                        text = game.icon.ifEmpty { "▦" },
                        color = NeonCyan.copy(alpha = 0.4f),
                        fontSize = 32.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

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

                // Etiqueta instalada o año arriba a la izquierda
                if (isInstalled || game.year.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isInstalled) Color(0xFF0A2A22).copy(alpha = 0.9f) else BgDeep.copy(alpha = 0.78f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 5.dp, top = 5.dp, end = 32.dp)
                    ) {
                        Text(
                            text = if (isInstalled) "Instalado" else game.year,
                            color = if (isInstalled) NeonEmerald else TextPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                // Favorito arriba a la derecha
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(BgDeep.copy(alpha = 0.76f))
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isFavorite) NeonMagenta else TextPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }

                // Botón rápido Jugar o Descargar abajo a la derecha
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (isInstalled) NeonEmerald else NeonCyan)
                        .clickable(onClick = if (isInstalled) onPlay else onDownload),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isInstalled) Icons.Default.PlayArrow else Icons.Default.Download,
                        contentDescription = if (isInstalled) "Jugar" else "Descargar",
                        tint = Color(0xFF041320),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = game.name,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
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
private fun GameGroupCard(
    group: GameGroup,
    isFavorite: Boolean,
    localRom: LocalRomEntry?,
    onToggleFavorite: () -> Unit,
    onOpenDetails: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onChangeArtwork: () -> Unit
) {
    val game = group.primary
    val isInstalled = localRom != null
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgCard,
        border = BorderStroke(1.dp, if (isInstalled) NeonEmerald.copy(alpha = 0.55f) else BorderSubtle)
    ) {
        Column {
            // Cabecera de portada
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1A2250), Color(0xFF331849), Color(0xFF14274A))
                        )
                    )
            ) {
                if (group.coverPath != null) {
                    AsyncImage(
                        model = File(group.coverPath),
                        contentDescription = "Portada de ${game.name}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text(
                        text = game.icon.ifEmpty { "▦" },
                        color = NeonCyan.copy(alpha = 0.4f),
                        fontSize = 44.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Etiqueta consola + año
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BgDeep.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = buildString {
                            append(game.consoleShortName.ifBlank { game.consoleId })
                            if (game.year.isNotBlank()) append(" · ${game.year}")
                        },
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                // Botón favorito
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isFavorite) NeonMagenta else TextPrimary
                    )
                }

                // Botón buscar/cambiar portada
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BgDeep.copy(alpha = 0.82f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onChangeArtwork)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.ImageSearch,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (group.coverPath != null) "Cambiar portada" else "Buscar portada",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                }

                if (isInstalled) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF0A2A22).copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "En biblioteca",
                            color = NeonEmerald,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = game.name,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (game.genre.isNotBlank()) {
                    Text(
                        text = game.genre,
                        color = NeonMagenta,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (game.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = game.description.replace("\n", " "),
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildList {
                            formatPlayersEs(game.players).takeIf { it.isNotEmpty() }?.let { add(it) }
                            group.mergedLanguages.take(2).joinToString(", ").takeIf { it.isNotEmpty() }?.let { add(it) }
                        }.joinToString(" · "),
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (group.versionCount > 1) {
                        Text(
                            text = "${group.versionCount} versiones",
                            color = NeonAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenDetails,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Text("Ver ficha", color = TextPrimary, fontSize = 12.sp)
                    }
                    if (isInstalled) {
                        Button(
                            onClick = onPlay,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonEmerald,
                                contentColor = Color(0xFF052418)
                            ),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Jugar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = onDownload,
                            enabled = group.hasDownload,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonCyan,
                                contentColor = Color(0xFF041320)
                            ),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Descargar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameDetailDialog(
    group: GameGroup,
    localRom: LocalRomEntry?,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onSearchArtwork: () -> Unit
) {
    val game = group.primary
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = {
            Column {
                Text("${game.consoleName} · ${game.genre}", color = NeonMagenta, fontSize = 12.sp)
                Text(game.name, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (group.coverPath != null) {
                    AsyncImage(
                        model = File(group.coverPath),
                        contentDescription = game.name,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (game.description.isNotBlank()) {
                    Text(game.description, color = TextPrimary, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                }
                DetailRow("Desarrollador", game.developer)
                DetailRow("Publicado por", game.publisher)
                DetailRow("Año", game.year)
                DetailRow("Jugadores", formatPlayersEs(game.players))
                DetailRow("Idiomas", group.mergedLanguages.joinToString(", "))
                DetailRow("Versiones disponibles", group.versionCount.toString())
                if (localRom != null) {
                    DetailRow("Archivo local", localRom.displayPath.ifBlank { localRom.filename })
                }
                if (group.versionCount == 1) {
                    DetailRow("Región", game.region)
                    DetailRow("Archivo", game.downloadFilename.ifBlank { game.file })
                    if (game.isTorrent) DetailRow("Tipo", "BitTorrent selectivo")
                }
            }
        },
        confirmButton = {
            if (localRom != null) {
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Jugar", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onDownload,
                    enabled = group.hasDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                ) {
                    Text(if (group.versionCount > 1) "Elegir versión (${group.versionCount})" else "Descargar", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            Row {
                if (localRom != null && group.versionCount > 1 && group.hasDownload) {
                    TextButton(onClick = onDownload) {
                        Text("Versiones", color = NeonCyan)
                    }
                }
                TextButton(onClick = onSearchArtwork) {
                    Text(if (group.coverPath != null) "Portada" else "Buscar portada", color = NeonMagenta)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text("$label: ", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = TextPrimary, fontSize = 12.sp)
    }
}

@Composable
private fun VersionPickerDialog(
    group: GameGroup,
    localRomsByVariantId: Map<String, LocalRomEntry>,
    onDismiss: () -> Unit,
    onPlayVariant: (LocalRomEntry) -> Unit,
    onSelectVariant: (GameEntry) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 640.dp)
                .heightIn(max = 580.dp),
            shape = RoundedCornerShape(18.dp),
            color = BgCard,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ELEGIR VERSIÓN", color = NeonMagenta, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(group.name, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${group.variants.size} versiones disponibles · selecciona cuál descargar",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = TextSecondary)
                    }
                }

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(group.variants, key = { it.id }) { variant ->
                        val localEntry = localRomsByVariantId[variant.id]
                        val enabled = localEntry != null || variant.url.isNotBlank() || variant.torrentUrl.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BgCardElevated,
                            border = BorderStroke(1.dp, if (localEntry != null) NeonEmerald.copy(alpha = 0.55f) else BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = enabled) {
                                    if (localEntry != null) onPlayVariant(localEntry)
                                    else onSelectVariant(variant)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = variant.name,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = variant.downloadFilename.ifBlank { variant.file },
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val regionBadge = buildString {
                                            append(variant.region.ifBlank { if (variant.isTorrent) "Torrent" else "Región no indicada" })
                                            if (variant.isTorrent && variant.region.isNotBlank()) append(" · Torrent")
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = NeonCyan.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = regionBadge,
                                                color = NeonCyan,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (variant.sizeBytes > 0L) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = BgCard
                                            ) {
                                                Text(
                                                    text = formatBytesEs(variant.sizeBytes),
                                                    color = TextSecondary,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                if (localEntry != null) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = NeonEmerald
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Jugar",
                                                tint = Color(0xFF052418),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Text("Jugar", color = Color(0xFF052418), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Descargar",
                                        tint = if (enabled) NeonCyan else TextSecondary.copy(alpha = 0.4f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancelar", color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualArtworkDialog(
    ui: ManualArtworkUiState,
    onDismiss: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: (ArtworkProvider, Boolean) -> Unit,
    onSelectCandidate: (ArtworkCandidate) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = {
            Column {
                Text("LIBRETRO · SCREENSCRAPER · THEGAMESDB", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Buscar portada", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${ui.game?.name.orEmpty()} · ${ui.game?.consoleName.orEmpty()}", color = TextSecondary, fontSize = 12.sp)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nombre para buscar") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onSearch(ArtworkProvider.LIBRETRO, false) },
                        enabled = !ui.loading && !ui.saving,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                    ) {
                        Text("Buscar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onSearch(ArtworkProvider.SCREENSCRAPER, true) },
                        enabled = !ui.loading && !ui.saving,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text("ScreenScraper", fontSize = 10.sp, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = { onSearch(ArtworkProvider.THEGAMESDB, true) },
                        enabled = !ui.loading && !ui.saving,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text("TheGamesDB", fontSize = 10.sp, color = TextPrimary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = ui.statusMessage,
                    color = if (ui.isError) ErrorCoral else TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                if (ui.loading || ui.saving) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = NeonCyan)
                    }
                } else if (ui.results.isNotEmpty()) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(260.dp)
                    ) {
                        items(ui.results, key = { it.id }) { candidate ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = BgCardElevated,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectCandidate(candidate) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = candidate.imageUrl,
                                        contentDescription = candidate.title,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(candidate.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                        Text(
                                            listOf(candidate.platform, candidate.year).filter { it.isNotBlank() }.joinToString(" · "),
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar", color = TextSecondary) }
        }
    )
}
