package com.vickymianbox.rommanager.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.vickymianbox.rommanager.R
import com.vickymianbox.rommanager.data.ConsoleSummary
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary

@Composable
fun ConsolesScreen(
    state: MainUiState,
    onSearchChange: (String) -> Unit,
    onConsoleClick: (ConsoleSummary) -> Unit,
    onReload: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val searchTerm = state.consoleSearch.trim().lowercase()
    val filtered = if (searchTerm.isEmpty()) {
        state.consoles
    } else {
        state.consoles.filter { "${it.name} ${it.id}".lowercase().contains(searchTerm) }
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
                    .height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_vickymianbox),
                    contentDescription = "VickymianBox",
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp)),
                    contentScale = ContentScale.Crop
                )
                Text(
                    text = "Consolas",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = NeonCyan.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (searchTerm.isNotEmpty()) "${filtered.size}/${state.consoles.size}" else "${state.consoles.size}",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                CompactInlineSearchField(
                    value = state.consoleSearch,
                    onValueChange = onSearchChange,
                    placeholder = "Buscar consola…",
                    accentColor = NeonCyan,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                )
                IconButton(
                    onClick = onReload,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Recargar catálogos",
                        tint = NeonCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        } else {
            // Cabecera con logo VickymianBox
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
                                    Color(0xFF141B40),
                                    Color(0xFF1D1342),
                                    Color(0xFF121936)
                                )
                            )
                        )
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo_vickymianbox),
                        contentDescription = "VickymianBox",
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TU COLECCIÓN RETRO",
                            color = NeonMagenta,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            text = "Selecciona una consola",
                            color = TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (searchTerm.isNotEmpty()) {
                                "${filtered.size} de ${state.consoles.size} consolas"
                            } else {
                                "${state.consoles.size} consolas disponibles"
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onReload) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recargar catálogos", tint = NeonCyan)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = state.consoleSearch,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar consola por nombre…", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan) },
                trailingIcon = {
                    if (state.consoleSearch.isNotEmpty()) {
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
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )

            Spacer(Modifier.height(12.dp))
        }

        when {
            state.consolesLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = NeonCyan)
                        Spacer(Modifier.height(12.dp))
                        Text("Abriendo índice de catálogos…", color = TextSecondary)
                    }
                }
            }

            state.consolesError.isNotEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No se pudieron cargar los catálogos", color = ErrorCoral, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(state.consolesError, color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }

            filtered.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No se encontraron consolas", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Prueba con otro nombre o identificador.", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }

            else -> {
                val columns = if (isLandscape) {
                    GridCells.Fixed(maxOf(4, (configuration.screenWidthDp - 96) / 160))
                } else {
                    GridCells.Adaptive(minSize = 165.dp)
                }
                LazyVerticalGrid(
                    columns = columns,
                    contentPadding = PaddingValues(bottom = if (isLandscape) 12.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { console ->
                        ConsoleCard(
                            console = console,
                            compact = isLandscape,
                            locked = console.id in state.lockedConsoles,
                            onClick = { onConsoleClick(console) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleCard(console: ConsoleSummary, compact: Boolean = false, locked: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (compact) 11.dp else 14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(if (compact) 11.dp else 14.dp),
        color = BgCard,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 34.dp else 44.dp)
                    .clip(RoundedCornerShape(if (compact) 8.dp else 10.dp))
                    .background(BgCardElevated),
                contentAlignment = Alignment.Center
            ) {
                SubcomposeAsyncImage(
                    model = consoleIconAssetUri(console.id),
                    contentDescription = console.name,
                    modifier = Modifier
                        .size(if (compact) 26.dp else 34.dp)
                        .alpha(if (locked) 0.35f else 1f),
                    contentScale = ContentScale.Fit,
                    error = {
                        Icon(
                            Icons.Default.VideogameAsset,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier.size(if (compact) 18.dp else 24.dp)
                        )
                    }
                )
            }
            Spacer(Modifier.width(if (compact) 7.dp else 10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = console.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (compact) 12.sp else 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${console.count} juegos",
                    color = TextSecondary,
                    fontSize = if (compact) 10.sp else 12.sp,
                    maxLines = 1
                )
            }
            if (locked) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = "Bloqueada en la prueba gratuita",
                    tint = Color(0xFFFFBE3B),
                    modifier = Modifier.size(if (compact) 16.dp else 20.dp)
                )
            } else if (!compact) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = NeonCyan.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
