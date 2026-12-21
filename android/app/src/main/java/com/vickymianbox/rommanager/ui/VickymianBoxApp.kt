package com.vickymianbox.rommanager.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vickymianbox.rommanager.BuildConfig
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BgSidebar
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary

@Composable
fun VickymianBoxApp(
    viewModel: MainViewModel,
    onPickDownloadFolder: () -> Unit,
    onPickFolderForDownload: (Uri?) -> Unit,
    onOpenDownloadFolder: (DownloadRecord) -> Unit,
    onInstallUpdateApk: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val config = LocalConfiguration.current
    val useRail = config.screenWidthDp >= 700
    val activeDownloadCount = downloads.count { it.isActive }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.pickFolderForDownload.collect { initialUri ->
            onPickFolderForDownload(initialUri)
        }
    }

    BackHandler(enabled = state.currentTab != AppTab.CONSOLES) {
        viewModel.selectTab(AppTab.CONSOLES)
    }

    val navItems = buildList {
        add(Triple(AppTab.CONSOLES, "Consolas", Icons.Default.GridView))
        if (state.activeConsole != null) {
            add(Triple(AppTab.LIBRARY, state.activeConsole!!.name, Icons.Default.VideogameAsset))
        }
        add(Triple(AppTab.DOWNLOADS, "Descargas", Icons.Default.Download))
        add(Triple(AppTab.SETTINGS, "Ajustes", Icons.Default.Settings))
    }

    Scaffold(
        containerColor = BgDeep,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!useRail) {
                NavigationBar(containerColor = BgSidebar) {
                    navItems.forEach { (tab, label, icon) ->
                        NavigationBarItem(
                            selected = state.currentTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = {
                                if (tab == AppTab.DOWNLOADS && activeDownloadCount > 0) {
                                    BadgedBox(badge = { Badge(containerColor = NeonMagenta) { Text("$activeDownloadCount") } }) {
                                        Icon(icon, contentDescription = label)
                                    }
                                } else {
                                    Icon(icon, contentDescription = label)
                                }
                            },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NeonCyan,
                                selectedTextColor = NeonCyan,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = NeonCyan.copy(alpha = 0.14f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .padding(innerPadding)
        ) {
            if (useRail) {
                NavigationRail(containerColor = BgSidebar) {
                    navItems.forEach { (tab, label, icon) ->
                        NavigationRailItem(
                            selected = state.currentTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = {
                                if (tab == AppTab.DOWNLOADS && activeDownloadCount > 0) {
                                    BadgedBox(badge = { Badge(containerColor = NeonMagenta) { Text("$activeDownloadCount") } }) {
                                        Icon(icon, contentDescription = label)
                                    }
                                } else {
                                    Icon(icon, contentDescription = label)
                                }
                            },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = NeonCyan,
                                selectedTextColor = NeonCyan,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                                indicatorColor = NeonCyan.copy(alpha = 0.16f)
                            )
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                if (state.update.available && !state.update.bannerDismissed) {
                    Surface(
                        color = Color(0xFF0E2528),
                        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = NeonEmerald)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Nueva versión v${state.update.latestVersion} disponible",
                                    color = NeonEmerald,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "Conserva tus datos, carátulas y ROMs",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Button(
                                onClick = viewModel::openUpdateDialog,
                                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Actualizar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = viewModel::dismissUpdateBanner) {
                                Icon(Icons.Default.Close, contentDescription = "Ocultar", tint = TextSecondary)
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (state.currentTab) {
                        AppTab.CONSOLES -> ConsolesScreen(
                            state = state,
                            onSearchChange = viewModel::updateConsoleSearch,
                            onConsoleClick = viewModel::openConsole,
                            onReload = { viewModel.loadConsoleIndex(force = true) }
                        )

                        AppTab.LIBRARY -> LibraryScreen(
                            state = state,
                            onBackToConsoles = { viewModel.selectTab(AppTab.CONSOLES) },
                            onSubViewChange = viewModel::setSubView,
                            onSearchChange = viewModel::setSearchQuery,
                            onSortChange = viewModel::setSortOption,
                            onFiltersChange = viewModel::setFilters,
                            onClearFilters = viewModel::clearFilters,
                            onLoadMore = viewModel::loadMoreGames,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRequestAutoCover = viewModel::requestAutoCover,
                            onOpenDetails = viewModel::showDetails,
                            onDismissDetails = viewModel::dismissDetails,
                            onDownloadGroup = viewModel::onDownloadGroupClicked,
                            onDownloadVariant = viewModel::startDownload,
                            onDismissVersionPicker = viewModel::dismissVersionPicker,
                            onOpenArtworkSearch = viewModel::openManualArtworkDialog,
                            onDismissArtworkSearch = viewModel::dismissManualArtworkDialog,
                            onUpdateArtworkQuery = viewModel::updateManualArtworkQuery,
                            onRunArtworkSearch = viewModel::runManualArtworkSearch,
                            onSelectArtwork = viewModel::selectManualArtworkCandidate
                        )

                        AppTab.DOWNLOADS -> DownloadsScreen(
                            downloads = downloads,
                            onPause = viewModel::pauseDownload,
                            onResume = viewModel::resumeDownload,
                            onCancel = viewModel::cancelDownload,
                            onOpenFolder = onOpenDownloadFolder,
                            onClearFinished = viewModel::clearFinishedDownloads
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onCheckForUpdate = { viewModel.checkForAppUpdate(silent = false) },
                            onOpenUpdateDialog = viewModel::openUpdateDialog,
                            onPickDownloadFolder = onPickDownloadFolder,
                            onResetDownloadFolder = { viewModel.setDownloadFolderUri(null) },
                            onSaveArchive = viewModel::saveArchiveAccount,
                            onClearArchive = viewModel::clearArchiveAccount,
                            onSaveScreenScraper = viewModel::saveScreenScraperAccount,
                            onClearScreenScraper = viewModel::clearScreenScraperAccount,
                            onSaveTheGamesDbKey = viewModel::saveTheGamesDbApiKey
                        )
                    }
                }
            }
        }
    }

    if (state.update.showDialog) {
        val upd = state.update
        AlertDialog(
            onDismissRequest = { if (!upd.downloading) viewModel.dismissUpdateDialog() },
            containerColor = BgCard,
            title = {
                Column {
                    Text("ACTUALIZACIÓN · CLOUDFLARE R2", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (upd.available) "Nueva versión v${upd.latestVersion}" else "Actualizaciones",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (upd.available) {
                            "Actual: v${BuildConfig.VERSION_NAME} → Nueva: v${upd.latestVersion}" +
                                (upd.artifact?.size?.takeIf { it > 0L }?.let { " (${formatBytesEs(it)})" } ?: "")
                        } else {
                            "Versión actual: v${BuildConfig.VERSION_NAME}"
                        },
                        color = NeonCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Al actualizar se conservan todas tus configuraciones, credenciales cifradas, favoritos, carátulas y ROMs.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    if (upd.notes.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = BgCardElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = upd.notes,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    if (upd.downloading || upd.percent > 0) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { upd.percent / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = NeonEmerald,
                            trackColor = BgCardElevated
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${formatBytesEs(upd.downloadedBytes)}${if (upd.totalBytes > 0L) " / ${formatBytesEs(upd.totalBytes)}" else ""} · ${upd.percent}%",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    if (upd.statusMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = upd.statusMessage,
                            color = if (upd.isError) ErrorCoral else TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                if (upd.available) {
                    Button(
                        onClick = { viewModel.downloadAppUpdate(onInstallUpdateApk) },
                        enabled = !upd.downloading,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                    ) {
                        Text(
                            when {
                                upd.downloading -> "Descargando…"
                                upd.downloadedApkPath.isNotBlank() -> "Instalar actualización"
                                else -> "Descargar e instalar"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissUpdateDialog,
                    enabled = !upd.downloading
                ) {
                    Text(if (upd.available) "Más tarde" else "Cerrar", color = TextSecondary)
                }
            }
        )
    }
}
