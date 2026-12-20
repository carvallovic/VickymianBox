package com.vickymianbox.rommanager.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BgSidebar
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary

@Composable
fun VickymianBoxApp(
    viewModel: MainViewModel,
    onPickDownloadFolder: () -> Unit,
    onPickFolderForDownload: (Uri?) -> Unit,
    onOpenDownloadFolder: (DownloadRecord) -> Unit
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
