package com.vickymianbox.rommanager.ui

import android.net.Uri
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VideogameAsset
import com.vickymianbox.rommanager.ui.theme.RetroAlertDialog as AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vickymianbox.rommanager.BuildConfig
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.emulator.AndroidEngineType
import com.vickymianbox.rommanager.emulator.ARMSX2_SOURCE_URL
import com.vickymianbox.rommanager.emulator.BiosRequirement
import com.vickymianbox.rommanager.emulator.ConsoleBiosSummary
import com.vickymianbox.rommanager.emulator.ControllerMappingHelper
import com.vickymianbox.rommanager.emulator.RomLaunchPlan
import com.vickymianbox.rommanager.emulator.openPs2ApkDownload
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BgSidebar
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonAmber
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import com.vickymianbox.rommanager.accounts.AccountsClient
import com.vickymianbox.rommanager.accounts.LicenseAccess
import com.vickymianbox.rommanager.accounts.PremiumDialog

@Composable
fun VickymianBoxApp(
    viewModel: MainViewModel,
    accountsClient: AccountsClient,
    accountAccess: LicenseAccess,
    onSignOut: () -> Unit,
    onPickDownloadFolder: () -> Unit,
    onPickLocalRomsFolder: () -> Unit,
    onPickBiosFile: () -> Unit,
    onPickFolderForDownload: (Uri?) -> Unit,
    onPickSwitchEmulatorFolder: (Uri) -> Unit,
    onPickWiiUEmulatorFolder: (Uri) -> Unit,
    onOpenDownloadFolder: (DownloadRecord) -> Unit,
    onLaunchLibretroPlayer: (RomLaunchPlan) -> Unit,
    onLaunchCemu: (RomLaunchPlan) -> Unit,
    onDownloadPs2Apk: (String, String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenUpdateUrl: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val config = LocalConfiguration.current
    val useRail = config.screenWidthDp >= 700
    val activeDownloadCount = downloads.count { it.isActive }
    val localGamesCount = state.localRoms.size

    LaunchedEffect(accountAccess.trial) {
        viewModel.setTrialRestrictions(accountAccess.trial)
    }

    state.premiumConsole?.let { consoleName ->
        PremiumDialog(
            consoleName = consoleName,
            onRegister = {
                viewModel.dismissPremiumPrompt()
                onSignOut()
            },
            onDismiss = viewModel::dismissPremiumPrompt
        )
    }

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

    LaunchedEffect(Unit) {
        viewModel.pickSwitchEmulatorFolder.collect { initialUri ->
            onPickSwitchEmulatorFolder(initialUri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.pickWiiUEmulatorFolder.collect { initialUri ->
            onPickWiiUEmulatorFolder(initialUri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.launchPlayer.collect { plan ->
            onLaunchLibretroPlayer(plan)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.launchCemu.collect { plan ->
            onLaunchCemu(plan)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.pickBiosFile.collect {
            onPickBiosFile()
        }
    }

    BackHandler(enabled = state.showControllerRemap) {
        if (state.capturingGamepadButton != null) {
            viewModel.cancelCapturingGamepadButton()
        } else {
            viewModel.dismissControllerRemap()
        }
    }

    BackHandler(enabled = !state.showControllerRemap && state.currentTab != AppTab.CONSOLES) {
        viewModel.selectTab(AppTab.CONSOLES)
    }

    val navItems = buildList {
        add(Triple(AppTab.CONSOLES, "Consolas", Icons.Default.GridView))
        add(Triple(AppTab.MY_GAMES, "Mis juegos", Icons.Default.SportsEsports))
        if (state.activeConsole != null) {
            add(Triple(AppTab.LIBRARY, state.activeConsole!!.name, Icons.Default.VideogameAsset))
        }
        add(Triple(AppTab.DOWNLOADS, "Descargas", Icons.Default.Download))
        add(Triple(AppTab.SETTINGS, "Ajustes", Icons.Default.Settings))
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                                when {
                                    tab == AppTab.DOWNLOADS && activeDownloadCount > 0 -> {
                                        BadgedBox(badge = { Badge(containerColor = NeonMagenta) { Text("$activeDownloadCount") } }) {
                                            Icon(icon, contentDescription = label)
                                        }
                                    }
                                    tab == AppTab.MY_GAMES && localGamesCount > 0 -> {
                                        BadgedBox(badge = { Badge(containerColor = NeonEmerald, contentColor = Color(0xFF052418)) { Text("$localGamesCount") } }) {
                                            Icon(icon, contentDescription = label)
                                        }
                                    }
                                    else -> Icon(icon, contentDescription = label)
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
                                when {
                                    tab == AppTab.DOWNLOADS && activeDownloadCount > 0 -> {
                                        BadgedBox(badge = { Badge(containerColor = NeonMagenta) { Text("$activeDownloadCount") } }) {
                                            Icon(icon, contentDescription = label)
                                        }
                                    }
                                    tab == AppTab.MY_GAMES && localGamesCount > 0 -> {
                                        BadgedBox(badge = { Badge(containerColor = NeonEmerald, contentColor = Color(0xFF052418)) { Text("$localGamesCount") } }) {
                                            Icon(icon, contentDescription = label)
                                        }
                                    }
                                    else -> Icon(icon, contentDescription = label)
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

                        AppTab.MY_GAMES -> MyGamesScreen(
                            state = state,
                            resolveRuntime = viewModel::resolveRuntime,
                            onSearchChange = viewModel::setMyGamesSearch,
                            onConsoleFilterChange = viewModel::setMyGamesConsoleFilter,
                            onScanNow = { viewModel.scanLocalLibrary(showMessage = true) },
                            onPickLocalFolder = onPickLocalRomsFolder,
                            onGoToConsoles = { viewModel.selectTab(AppTab.CONSOLES) },
                            onRequestAutoCover = viewModel::requestAutoCoverForLocalRom,
                            onChangeCover = viewModel::openManualArtworkDialogForLocalRom,
                            onPlayRom = viewModel::playLocalRom,
                            onRemoveEntry = viewModel::removeLocalRomEntry
                        )

                        AppTab.LIBRARY -> LibraryScreen(
                            state = state,
                            localCountInConsole = viewModel.countLocalGroupsInActiveConsole(state.allGroups),
                            findLocalRom = viewModel::findLocalRomForGroup,
                            findLocalRomsForGroup = viewModel::findLocalRomsForGroup,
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
                            onPlayGroup = viewModel::playGameGroup,
                            onPlayLocalRom = viewModel::playLocalRom,
                            onDownloadGroup = viewModel::onDownloadGroupClicked,
                            onDownloadVariant = viewModel::startDownload,
                            onDismissVersionPicker = viewModel::dismissVersionPicker,
                            onOpenArtworkSearch = viewModel::openManualArtworkDialog
                        )

                        AppTab.DOWNLOADS -> DownloadsScreen(
                            downloads = downloads,
                            onPause = viewModel::pauseDownload,
                            onResume = viewModel::resumeDownload,
                            onCancel = viewModel::cancelDownload,
                            onPlayCompleted = viewModel::playCompletedDownload,
                            onOpenFolder = onOpenDownloadFolder,
                            onClearFinished = viewModel::clearFinishedDownloads
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            accountsClient = accountsClient,
                            accountAccess = accountAccess,
                            onSignOut = onSignOut,
                            onCheckForUpdate = { viewModel.checkForAppUpdate(silent = false) },
                            onOpenUpdateDialog = viewModel::openUpdateDialog,
                            onPickDownloadFolder = onPickDownloadFolder,
                            onResetDownloadFolder = { viewModel.setDownloadFolderUri(null) },
                            onPickLocalRomsFolder = onPickLocalRomsFolder,
                            onResetLocalRomsFolder = { viewModel.setLocalRomsFolderUri(null) },
                            onScanLocalLibrary = { viewModel.scanLocalLibrary(showMessage = true) },
                            onClearRomCache = viewModel::clearRomExtractCache,
                            onOpenBiosManager = viewModel::openBiosManager,
                            onOpenSwitchEmulator = viewModel::openInstalledSwitchEmulator,
                            onInstallSwitchEmulator = { viewModel.openSwitchEmulatorDownload(onOpenExternalUrl) },
                            onAutoConfigureSwitch = { force -> viewModel.startSwitchAutoSetupDialog(forceReconfigure = force) },
                            onOpenSwitchDiagnostic = viewModel::openSwitchDiagnostic,
                            onOpenWiiUEmulator = viewModel::openInstalledWiiUEmulator,
                            onInstallWiiUEmulator = { viewModel.openWiiUEmulatorDownload(onOpenExternalUrl) },
                            onAutoConfigureWiiU = { force -> viewModel.startWiiUAutoSetupDialog(forceReconfigure = force) },
                            onOpenWiiUDiagnostic = viewModel::openWiiUDiagnostic,
                            onSetPs2Emulator = viewModel::setPs2Emulator,
                            onOpenPs2ExternalEmulator = viewModel::openInstalledPs2ExternalEmulator,
                            onInstallPs2ExternalEmulator = {
                                viewModel.openPs2ExternalEmulatorDownload(onOpenExternalUrl, onDownloadPs2Apk)
                            },
                            onOpenControllerRemap = viewModel::openControllerRemap,
                            onResetAllControllerMappings = viewModel::resetAllControllerMappings,
                            onToggleShowExternalEmulators = viewModel::setShowExternalEmulators,
                            onToggleAnalytics = viewModel::setAnalyticsEnabled,
                            onSubmitBugReport = viewModel::submitBugReport,
                            onSaveArchive = viewModel::saveArchiveAccount,
                            onClearArchive = viewModel::clearArchiveAccount,
                            onSaveScreenScraper = viewModel::saveScreenScraperAccount,
                            onClearScreenScraper = viewModel::clearScreenScraperAccount,
                            onSaveTheGamesDbKey = viewModel::saveTheGamesDbApiKey,
                            onOpenExternalUrl = onOpenExternalUrl
                        )
                    }
                }
            }
        }
    }

    if (state.showControllerRemap) {
        ControllerRemapOverlay(
            config = state.controllerMapping,
            connectedGamepads = state.connectedGamepads,
            scopes = ControllerMappingHelper.REMAP_SCOPES,
            selectedScopeId = state.controllerRemapScopeId,
            capturingButton = state.capturingGamepadButton,
            statusMessage = state.controllerRemapStatus,
            onSelectScope = viewModel::selectControllerRemapScope,
            onStartCapture = viewModel::startCapturingGamepadButton,
            onCancelCapture = viewModel::cancelCapturingGamepadButton,
            onUnbindButton = viewModel::unbindGamepadButton,
            onApplyPreset = viewModel::applyControllerPreset,
            onResetScope = viewModel::resetCurrentControllerScope,
            onClose = viewModel::dismissControllerRemap
        )
    }
    }

    if (state.update.showDialog) {
        val upd = state.update
        AlertDialog(
            onDismissRequest = viewModel::dismissUpdateDialog,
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
                        if (upd.available) {
                            "Se abrirá la descarga oficial en tu navegador. Al tocar el APK descargado se actualizará encima conservando tus configuraciones, credenciales cifradas, favoritos, carátulas y ROMs."
                        } else {
                            "Al actualizar se conservan todas tus configuraciones, credenciales cifradas, favoritos, carátulas y ROMs."
                        },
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
                val downloadUrl = upd.artifact?.url.orEmpty()
                if (upd.available && downloadUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            viewModel.dismissUpdateDialog()
                            onOpenUpdateUrl(downloadUrl)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                    ) {
                        Text("Descargar actualización", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissUpdateDialog) {
                    Text(if (upd.available) "Más tarde" else "Cerrar", color = TextSecondary)
                }
            }
        )
    }

    if (state.launchState.active) {
        LaunchPreparationDialog(
            launch = state.launchState,
            onDismiss = viewModel::dismissLaunchDialog,
            onOpenBiosManager = viewModel::openBiosManager,
            onForcePlayLibretro = viewModel::forceLaunchPreparedLibretroPlan,
            onOpenInstallUrl = onOpenExternalUrl,
            onDownloadPs2Apk = onDownloadPs2Apk
        )
    }

    if (state.showBiosDialog) {
        BiosManagerDialog(
            summaries = state.biosSummaries,
            syncBusy = state.biosSyncBusy,
            syncStatus = state.biosSyncStatus,
            onSyncAllFromR2 = viewModel::syncAllBiosFromR2,
            onDownloadBiosFromR2 = viewModel::downloadSingleBiosFromR2,
            onImportBios = viewModel::requestImportBios,
            onDeleteBios = viewModel::deleteBiosFile,
            onDismiss = viewModel::dismissBiosManager
        )
    }

    if (state.manualArtwork.game != null) {
        ManualArtworkDialog(
            ui = state.manualArtwork,
            onDismiss = viewModel::dismissManualArtworkDialog,
            onQueryChange = viewModel::updateManualArtworkQuery,
            onSearch = viewModel::runManualArtworkSearch,
            onSelectCandidate = viewModel::selectManualArtworkCandidate
        )
    }

    if (state.switchAutoSetup.visible) {
        SwitchAutoSetupDialog(
            ui = state.switchAutoSetup,
            onAuthorizeAndConfigure = viewModel::requestSwitchEmulatorFolderPermission,
            onRestartEmulatorAppInfo = viewModel::openSwitchAppInfoToRestart,
            onLaunchNowAfterSetup = viewModel::finishSwitchSetupAndLaunchNow,
            onSkipAndLaunch = viewModel::skipSwitchAutoSetupAndLaunch,
            onDismiss = viewModel::dismissSwitchAutoSetup
        )
    }

    if (state.switchDiagnostic.visible) {
        SwitchDiagnosticDialog(
            ui = state.switchDiagnostic,
            onReconfigure = {
                viewModel.dismissSwitchDiagnostic()
                viewModel.startSwitchAutoSetupDialog(forceReconfigure = true)
            },
            onDismiss = viewModel::dismissSwitchDiagnostic
        )
    }

    if (state.wiiuAutoSetup.visible) {
        WiiUAutoSetupDialog(
            ui = state.wiiuAutoSetup,
            onAuthorizeAndConfigure = viewModel::requestWiiUEmulatorFolderPermission,
            onRestartEmulatorAppInfo = viewModel::openWiiUAppInfoToRestart,
            onLaunchNowAfterSetup = viewModel::finishWiiUSetupAndLaunchNow,
            onSkipAndLaunch = viewModel::skipWiiUAutoSetupAndLaunch,
            onDismiss = viewModel::dismissWiiUAutoSetup
        )
    }

    if (state.wiiuDiagnostic.visible) {
        WiiUDiagnosticDialog(
            ui = state.wiiuDiagnostic,
            onReconfigure = {
                viewModel.dismissWiiUDiagnostic()
                viewModel.startWiiUAutoSetupDialog(forceReconfigure = true)
            },
            onDismiss = viewModel::dismissWiiUDiagnostic
        )
    }
}

@Composable
private fun LaunchPreparationDialog(
    launch: LaunchUiState,
    onDismiss: () -> Unit,
    onOpenBiosManager: () -> Unit,
    onForcePlayLibretro: () -> Unit,
    onOpenInstallUrl: (String) -> Unit,
    onDownloadPs2Apk: (String, String) -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!launch.loading) onDismiss() },
        containerColor = BgCard,
        title = {
            Column {
                val missingStandalone = launch.standaloneMissingApp
                Text(
                    text = when {
                        launch.loading -> "PREPARANDO EJECUCIÓN"
                        launch.error.isNotEmpty() -> "ERROR DE PREPARACIÓN"
                        missingStandalone != null -> "EMULADOR EXTERNO NO INSTALADO"
                        else -> "VERIFICACIÓN ANTES DE JUGAR"
                    },
                    color = when {
                        launch.error.isNotEmpty() -> ErrorCoral
                        missingStandalone != null -> NeonAmber
                        else -> NeonEmerald
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = launch.title,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                when {
                    launch.loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(color = NeonEmerald)
                            Text(launch.stageLabel, color = TextPrimary, fontSize = 13.sp)
                        }
                    }

                    launch.standaloneMissingApp != null -> {
                        val missing = launch.standaloneMissingApp
                        if (missing.consoleId == "switch") {
                            Text(
                                text = "Nintendo Switch requiere el emulador nativo ${missing.appName} (o Citron / Sudachi / Kenji-NX) instalado una sola vez en Android.",
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = BgCardElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text("Pasos rápidos (una sola vez):", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text("1. Toca «Instalar ${missing.appName}»" + if (missing.isFromR2) " y autoriza la instalación (APK directo desde tu R2)." else " y autoriza la instalación del APK arm64.", color = TextPrimary, fontSize = 11.sp)
                                    Text("2. Al volver a VickymianBox solo autoriza 1 permiso de carpeta: la app instalará automáticamente prod.keys, title.keys, Firmware 22.5.0 e idioma Español.", color = TextPrimary, fontSize = 11.sp)
                                    Text("3. Tu juego abrirá automáticamente sin que tengas que configurar nada manual.", color = TextPrimary, fontSize = 11.sp)
                                }
                            }
                        } else if (missing.consoleId == "wiiu") {
                            Text(
                                text = "Nintendo Wii U requiere el emulador nativo ${missing.appName} instalado una sola vez en Android.",
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = BgCardElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text("Pasos rápidos (una sola vez):", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text("1. Toca «Instalar ${missing.appName}»" + if (missing.isFromR2) " y autoriza la instalación (APK directo desde tu R2)." else " y autoriza la instalación del APK arm64.", color = TextPrimary, fontSize = 11.sp)
                                    Text("2. Al volver a VickymianBox solo autoriza 1 permiso de carpeta: la app instalará automáticamente keys.txt, otp.bin, seeprom.bin, shareddata.bin, driver Mesa Turnip, controles posicionales e idioma Español.", color = TextPrimary, fontSize = 11.sp)
                                    Text("3. Tu juego (.wua/.wux/.wud) abrirá automáticamente sin configuración manual.", color = TextPrimary, fontSize = 11.sp)
                                }
                            }
                        } else if (missing.consoleId == "ps2") {
                            Text(
                                text = if ("com.armsx2" in missing.candidatePackages) "Descarga ARMSX2 en el navegador e instala el APK. Ábrelo y completa su asistente: importa tu BIOS desde «BIOS PS2 - VickymianBox» y elige una carpeta de juegos. Luego vuelve y pulsa ▶ Jugar. Comprueba el mando en ARMSX2." else "Descarga NetherSX2 e instálalo desde la notificación. Completa su asistente con tu BIOS y configura el mando en Ajustes de mandos → Puerto 1. Luego vuelve y pulsa ▶ Jugar.",
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                            if (missing.appName == "ARMSX2") {
                                TextButton(onClick = { onOpenInstallUrl(ARMSX2_SOURCE_URL) }) {
                                    Text("Código fuente y licencia de ARMSX2")
                                }
                            }
                        } else {
                            Text(
                                text = "Esta consola requiere el emulador dedicado ${missing.appName} instalado en Android.",
                                color = TextPrimary,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Una vez instalado ${missing.appName}, vuelve a tocar ▶ Jugar y VickymianBox abrirá este ROM directamente vía Intent.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        if (missing.candidatePackages.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Compatibles: ${missing.candidatePackages.take(5).joinToString(", ")}" +
                                    if (missing.candidatePackages.size > 5) " (+${missing.candidatePackages.size - 5})" else "",
                                color = TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }

                    launch.error.isNotEmpty() -> {
                        Text(launch.error, color = ErrorCoral, fontSize = 13.sp)
                        if (launch.crashDiagnostic.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = BgCardElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = launch.crashDiagnostic,
                                    color = TextPrimary,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    launch.plan != null -> {
                        val plan = launch.plan
                        val runtime = plan.runtime
                        val prep = plan.prepared

                        Text(
                            text = runtime?.runtimeBadgeLabel ?: "Sistema sin motor Android configurado",
                            color = NeonCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Archivo listo: ${prep.romFile.name} (${formatBytesEs(prep.sizeBytes)})",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )

                        if (plan.missingRequiredBios.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = Color(0xFF2B200E),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, NeonAmber.copy(alpha = 0.65f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "BIOS requeridas faltantes en bios/${plan.entry.consoleId}/:",
                                        color = NeonAmber,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    plan.missingRequiredBios.forEach { bios ->
                                        Text(
                                            text = "• ${bios.requirement.filename} (${bios.requirement.description})",
                                            color = TextPrimary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        } else if (runtime?.engineType == AndroidEngineType.UNSUPPORTED || runtime == null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Este sistema está configurado para ejecución en Windows (PC) y no tiene motor Android asignado.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!launch.loading) {
                val context = LocalContext.current
                val missing = launch.standaloneMissingApp
                val plan = launch.plan
                when {
                    launch.crashDiagnostic.isNotEmpty() -> {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("VickymianBox diagnóstico", launch.crashDiagnostic))
                                Toast.makeText(context, "Diagnóstico copiado al portapapeles", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                        ) {
                            Text("Copiar diagnóstico", fontWeight = FontWeight.Bold)
                        }
                    }
                    missing != null && missing.installUrl.isNotBlank() -> {
                        Button(
                            onClick = {
                                onDismiss()
                                if (missing.consoleId == "ps2") {
                                    openPs2ApkDownload(
                                        missing.installUrl, missing.appName, missing.candidatePackages,
                                        onOpenInstallUrl, onDownloadPs2Apk
                                    )
                                } else {
                                    onOpenInstallUrl(missing.installUrl)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color(0xFF1A1202))
                        ) {
                            Text("Instalar ${missing.appName}", fontWeight = FontWeight.Bold)
                        }
                    }
                    plan != null && plan.runtime?.engineType == AndroidEngineType.LIBRETRO -> {
                        Button(
                            onClick = onOpenBiosManager,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                        ) {
                            Text("Gestionar BIOS", fontWeight = FontWeight.Bold)
                        }
                    }
                    else -> {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                        ) {
                            Text("Entendido", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (!launch.loading) {
                val plan = launch.plan
                Row {
                    if (plan != null && plan.runtime?.engineType == AndroidEngineType.LIBRETRO &&
                        plan.runtime.spec.android.core != "armsx2" && plan.missingRequiredBios.isNotEmpty()
                    ) {
                        TextButton(onClick = onForcePlayLibretro) {
                            Text("Jugar igualmente", color = NeonEmerald)
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cerrar", color = TextSecondary)
                    }
                }
            }
        }
    )
}

@Composable
private fun BiosManagerDialog(
    summaries: List<ConsoleBiosSummary>,
    syncBusy: Boolean,
    syncStatus: String,
    onSyncAllFromR2: () -> Unit,
    onDownloadBiosFromR2: (String, BiosRequirement) -> Unit,
    onImportBios: (String, BiosRequirement) -> Unit,
    onDeleteBios: (java.io.File) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!syncBusy) onDismiss() },
        containerColor = BgCard,
        title = {
            Column {
                Text("VERIFICADOR MD5/SHA-256 · bios/<consola>/", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Gestor de BIOS", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSyncAllFromR2,
                    enabled = !syncBusy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonEmerald,
                        contentColor = Color(0xFF052418)
                    )
                ) {
                    Text(
                        text = if (syncBusy) "Sincronizando BIOS desde R2…" else "Descargar BIOS disponibles desde R2",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                if (syncStatus.isNotBlank()) {
                    Text(
                        text = syncStatus,
                        color = NeonCyan,
                        fontSize = 11.sp
                    )
                }
                summaries.forEach { summary ->
                    Surface(
                        color = BgCardElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${summary.consoleName} (bios/${summary.storageFolder}/)",
                                color = NeonCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            summary.items.forEach { status ->
                                val statusColor = when {
                                    status.isReady -> NeonEmerald
                                    status.exists && !status.md5Matches -> NeonAmber
                                    status.requirement.required -> ErrorCoral
                                    else -> TextSecondary
                                }
                                val statusText = when {
                                    status.isReady && status.requirement.md5.isNotBlank() -> "Verificada (MD5 OK)"
                                    status.isReady -> "Presente"
                                    status.exists && !status.md5Matches -> "MD5 distinto (${status.md5Actual?.take(8)})"
                                    status.requirement.required -> "Falta (requerida)"
                                    else -> "Falta (opcional)"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(status.requirement.filename, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(statusText, color = statusColor, fontSize = 11.sp)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (!status.isReady) {
                                            TextButton(
                                                onClick = { onDownloadBiosFromR2(summary.storageFolder, status.requirement) },
                                                enabled = !syncBusy,
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text("R2", color = NeonEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        TextButton(
                                            onClick = { onImportBios(summary.storageFolder, status.requirement) },
                                            enabled = !syncBusy,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(if (status.exists) "Cambiar" else "Importar", color = NeonCyan, fontSize = 11.sp)
                                        }
                                        if (status.exists) {
                                            TextButton(
                                                onClick = { onDeleteBios(status.file) },
                                                enabled = !syncBusy,
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text("Quitar", color = ErrorCoral, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                enabled = !syncBusy,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text("Cerrar", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun SwitchDiagnosticDialog(
    ui: SwitchDiagnosticUiState,
    onReconfigure: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = {
            Column {
                Text("DIAGNÓSTICO Y LOG · SWITCH", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Estado real de ${ui.emulatorName}", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ui.loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = NeonCyan,
                        trackColor = BgCardElevated
                    )
                }
                Surface(
                    color = BgCardElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = ui.report,
                        color = TextPrimary,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Diagnóstico Eden", ui.report))
                    Toast.makeText(context, "Diagnóstico copiado al portapapeles", Toast.LENGTH_SHORT).show()
                },
                enabled = !ui.loading && ui.report.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text("Copiar diagnóstico", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onReconfigure, enabled = !ui.loading) {
                    Text("Re-configurar", color = NeonEmerald)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun SwitchAutoSetupDialog(
    ui: SwitchAutoSetupUiState,
    onAuthorizeAndConfigure: () -> Unit,
    onRestartEmulatorAppInfo: () -> Unit,
    onLaunchNowAfterSetup: () -> Unit,
    onSkipAndLaunch: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!ui.running) onDismiss() },
        containerColor = BgCard,
        title = {
            Column {
                Text("CONFIGURACIÓN AUTOMÁTICA · SWITCH", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        ui.running -> "Configurando ${ui.emulatorName}…"
                        ui.awaitingRestart -> "¡${ui.emulatorName} configurado!"
                        else -> "Preparar ${ui.emulatorName} automáticamente"
                    },
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    ui.running -> {
                        Text(ui.stepTitle, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (ui.progressFraction != null) {
                            LinearProgressIndicator(
                                progress = { ui.progressFraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = NeonEmerald,
                                trackColor = BgCardElevated
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = NeonEmerald,
                                trackColor = BgCardElevated
                            )
                        }
                        if (ui.detail.isNotBlank()) {
                            Text(ui.detail, color = NeonCyan, fontSize = 11.sp)
                        }
                        Text(
                            "No cierres la app; al terminar todo quedará listo automáticamente.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    ui.awaitingRestart -> {
                        Surface(
                            color = BgCardElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ui.completedSummaryLines.forEach { line ->
                                    Text("✓ $line", color = NeonEmerald, fontSize = 12.sp)
                                }
                            }
                        }
                        Text(
                            "Último paso (1 sola vez): toca «Reiniciar ${ui.emulatorName}», pulsa «Forzar detención» y vuelve atrás. Al regresar, ${if (ui.hasPendingGameLaunch) "tu juego arrancará automáticamente con Turnip y el mapeo posicional activos." else "${ui.emulatorName} cargará Turnip y tus controles desde cero."}",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }

                    else -> {
                        Text(
                            "VickymianBox instalará automáticamente dentro de ${ui.emulatorName} (sin pasos manuales):",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Surface(
                            color = BgCardElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("• Claves prod.keys y title.keys (desde R2)", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Firmware Nintendo Switch 22.5.0 completo (238 archivos)", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Driver GPU Mesa Turnip v26.0.0-R8 en dispositivos Adreno/Snapdragon", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Mapeo posicional Nintendo Switch del mando físico (A=Der, B=Abajo, X=Arriba, Y=Izq)", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Carpeta de ROMs de VickymianBox + idioma Español", color = NeonEmerald, fontSize = 12.sp)
                            }
                        }
                        Text(
                            "Al tocar el botón se abrirá la carpeta de ${ui.emulatorName}: solo pulsa «USAR ESTA CARPETA» → «PERMITIR» (si aparece otra carpeta, abre el menú ☰ y toca «${ui.emulatorName}»).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        if (ui.error.isNotBlank()) {
                            Text(ui.error, color = ErrorCoral, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                ui.running -> Unit
                ui.awaitingRestart -> {
                    Button(
                        onClick = onRestartEmulatorAppInfo,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Reiniciar ${ui.emulatorName}", fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Button(
                        onClick = onAuthorizeAndConfigure,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Autorizar y configurar", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            if (!ui.running) {
                Row {
                    if (ui.awaitingRestart) {
                        TextButton(onClick = onLaunchNowAfterSetup) {
                            Text(
                                if (ui.hasPendingGameLaunch) "Jugar ya" else "Listo",
                                color = NeonCyan,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        if (ui.hasPendingGameLaunch) {
                            TextButton(onClick = onSkipAndLaunch) {
                                Text("Abrir sin configurar", color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Cancelar", color = TextSecondary)
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun WiiUDiagnosticDialog(
    ui: WiiUDiagnosticUiState,
    onReconfigure: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = {
            Column {
                Text("DIAGNÓSTICO · NINTENDO WII U", color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("Estado y log de ${ui.emulatorName}", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ui.loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = NeonCyan)
                        Text(ui.report, color = TextPrimary, fontSize = 12.sp)
                    }
                } else {
                    Surface(
                        color = BgCardElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = ui.report,
                            color = TextPrimary,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Diagnóstico Cemu", ui.report))
                    Toast.makeText(context, "Diagnóstico copiado al portapapeles", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text("Copiar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onReconfigure) {
                    Text("Re-configurar", color = NeonEmerald)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun WiiUAutoSetupDialog(
    ui: WiiUAutoSetupUiState,
    onAuthorizeAndConfigure: () -> Unit,
    onRestartEmulatorAppInfo: () -> Unit,
    onLaunchNowAfterSetup: () -> Unit,
    onSkipAndLaunch: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!ui.running) onDismiss() },
        containerColor = BgCard,
        title = {
            Column {
                Text("CONFIGURACIÓN AUTOMÁTICA · WII U", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        ui.running -> "Configurando ${ui.emulatorName}…"
                        ui.awaitingRestart -> "¡${ui.emulatorName} configurado!"
                        else -> "Preparar ${ui.emulatorName} automáticamente"
                    },
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    ui.running -> {
                        Text(ui.stepTitle, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (ui.progressFraction != null) {
                            LinearProgressIndicator(
                                progress = { ui.progressFraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = NeonEmerald,
                                trackColor = BgCardElevated
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = NeonEmerald,
                                trackColor = BgCardElevated
                            )
                        }
                        if (ui.detail.isNotBlank()) {
                            Text(ui.detail, color = NeonCyan, fontSize = 11.sp)
                        }
                        Text(
                            "No cierres la app; al terminar todo quedará listo automáticamente.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    ui.awaitingRestart -> {
                        Surface(
                            color = BgCardElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ui.completedSummaryLines.forEach { line ->
                                    Text("✓ $line", color = NeonEmerald, fontSize = 12.sp)
                                }
                            }
                        }
                        Text(
                            "Último paso (1 sola vez): toca «Reiniciar ${ui.emulatorName}», pulsa «Forzar detención» y vuelve atrás. Al regresar, ${if (ui.hasPendingGameLaunch) "tu juego arrancará automáticamente con keys.txt, Turnip y controles posicionales activos." else "${ui.emulatorName} cargará keys.txt, Turnip y tus controles desde cero."}",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }

                    else -> {
                        Text(
                            "VickymianBox instalará automáticamente dentro de ${ui.emulatorName} (sin pasos manuales):",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Surface(
                            color = BgCardElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("• Claves Wii U (keys.txt), otp.bin, seeprom.bin y shareddata.bin", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Driver GPU Mesa Turnip v26.0.0-R8 en dispositivos Adreno/Snapdragon", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Mapeo posicional Wii U GamePad del mando físico (A=Der, B=Abajo, X=Arriba, Y=Izq)", color = NeonEmerald, fontSize = 12.sp)
                                Text("• Idioma Español + gráficos Vulkan con compilación asíncrona", color = NeonEmerald, fontSize = 12.sp)
                            }
                        }
                        Text(
                            "Al tocar el botón se abrirá la carpeta de ${ui.emulatorName}: solo pulsa «USAR ESTA CARPETA» → «PERMITIR» (si aparece otra carpeta, abre el menú ☰ y toca «${ui.emulatorName}»).",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        if (ui.error.isNotBlank()) {
                            Text(ui.error, color = ErrorCoral, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                ui.running -> Unit
                ui.awaitingRestart -> {
                    Button(
                        onClick = onRestartEmulatorAppInfo,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Reiniciar ${ui.emulatorName}", fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    Button(
                        onClick = onAuthorizeAndConfigure,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Autorizar y configurar", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            if (!ui.running) {
                Row {
                    if (ui.awaitingRestart) {
                        TextButton(onClick = onLaunchNowAfterSetup) {
                            Text(
                                if (ui.hasPendingGameLaunch) "Jugar ya" else "Listo",
                                color = NeonCyan,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        if (ui.hasPendingGameLaunch) {
                            TextButton(onClick = onSkipAndLaunch) {
                                Text("Abrir sin configurar", color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Cancelar", color = TextSecondary)
                        }
                    }
                }
            }
        }
    )
}
