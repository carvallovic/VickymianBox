package com.vickymianbox.rommanager.ui

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vickymianbox.rommanager.BuildConfig
import com.vickymianbox.rommanager.VickymianBoxApplication
import com.vickymianbox.rommanager.analytics.AnalyticsClient
import com.vickymianbox.rommanager.artwork.LocalRomCatalogMatcher
import com.vickymianbox.rommanager.data.ArchiveCredentials
import com.vickymianbox.rommanager.data.ArtworkCandidate
import com.vickymianbox.rommanager.data.ArtworkProvider
import com.vickymianbox.rommanager.accounts.loadTrialLockedConsoles
import com.vickymianbox.rommanager.data.ConsoleSummary
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.GameGroup
import com.vickymianbox.rommanager.data.ScreenScraperCredentials
import com.vickymianbox.rommanager.emulator.AndroidEngineType
import com.vickymianbox.rommanager.emulator.BiosManager
import com.vickymianbox.rommanager.emulator.BiosRequirement
import com.vickymianbox.rommanager.emulator.ConnectedGamepadInfo
import com.vickymianbox.rommanager.emulator.ConsoleBiosSummary
import com.vickymianbox.rommanager.emulator.ControllerMappingConfig
import com.vickymianbox.rommanager.emulator.ControllerMappingHelper
import com.vickymianbox.rommanager.emulator.ControllerPreset
import com.vickymianbox.rommanager.emulator.CoreSystemAssetsExtractor
import com.vickymianbox.rommanager.emulator.InstalledStandaloneEmulator
import com.vickymianbox.rommanager.emulator.LocalLibraryIndex
import com.vickymianbox.rommanager.emulator.LocalLibraryRepository
import com.vickymianbox.rommanager.emulator.LocalRomEntry
import com.vickymianbox.rommanager.emulator.Ps2Emulator
import com.vickymianbox.rommanager.emulator.ResolvedSystemRuntime
import com.vickymianbox.rommanager.emulator.RetroButton
import com.vickymianbox.rommanager.emulator.RomLaunchPlan
import com.vickymianbox.rommanager.emulator.RomPreparationStage
import com.vickymianbox.rommanager.emulator.RomStreamProvider
import com.vickymianbox.rommanager.emulator.StandaloneEmulatorLauncher
import com.vickymianbox.rommanager.emulator.StandaloneLaunchResult
import com.vickymianbox.rommanager.emulator.SwitchAutoConfigurator
import com.vickymianbox.rommanager.emulator.WiiUAutoConfigurator
import com.vickymianbox.rommanager.emulator.openPs2ApkDownload
import com.vickymianbox.rommanager.update.AndroidArtifact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Collections

enum class AppTab {
    CONSOLES,
    MY_GAMES,
    LIBRARY,
    DOWNLOADS,
    SETTINGS
}

enum class LibrarySubView(val label: String) {
    ALL("Todos"),
    MY_GAMES("Mis juegos"),
    FAVORITES("Favoritos"),
    RECENT("Recientes")
}

enum class SortOption(val label: String) {
    FEATURED("Destacados"),
    NEWEST("Más nuevos"),
    OLDEST("Más antiguos"),
    AZ("Nombre A–Z")
}

data class LibraryFilters(
    val category: String = "",
    val genre: String = "",
    val language: String = "",
    val year: String = "",
    val players: String = ""
) {
    val activeCount: Int
        get() = listOf(category, genre, language, year, players).count { it.isNotEmpty() }
}

data class FilterOptions(
    val categories: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val years: List<String> = emptyList(),
    val players: List<String> = emptyList()
)

data class ManualArtworkUiState(
    val game: GameEntry? = null,
    val localRomEntryId: String? = null,
    val query: String = "",
    val provider: ArtworkProvider = ArtworkProvider.LIBRETRO,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val statusMessage: String = "",
    val isError: Boolean = false,
    val results: List<ArtworkCandidate> = emptyList()
)

data class UpdateUiState(
    val checking: Boolean = false,
    val available: Boolean = false,
    val bannerDismissed: Boolean = false,
    val showDialog: Boolean = false,
    val latestVersion: String = BuildConfig.VERSION_NAME,
    val notes: String = "",
    val artifact: AndroidArtifact? = null,
    val statusMessage: String = "",
    val isError: Boolean = false
)

data class LaunchUiState(
    val active: Boolean = false,
    val loading: Boolean = false,
    val title: String = "",
    val stageLabel: String = "",
    val plan: RomLaunchPlan? = null,
    val standaloneMissingApp: StandaloneLaunchResult.NotInstalled? = null,
    val error: String = "",
    val crashDiagnostic: String = ""
)

data class SwitchAutoSetupUiState(
    val visible: Boolean = false,
    val running: Boolean = false,
    val awaitingRestart: Boolean = false,
    val completedSummaryLines: List<String> = emptyList(),
    val emulatorName: String = "Eden",
    val packageName: String = "",
    val stepTitle: String = "",
    val detail: String = "",
    val progressFraction: Float? = null,
    val error: String = "",
    val hasPendingGameLaunch: Boolean = false
)

data class SwitchDiagnosticUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val emulatorName: String = "Eden",
    val report: String = ""
)

data class WiiUAutoSetupUiState(
    val visible: Boolean = false,
    val running: Boolean = false,
    val awaitingRestart: Boolean = false,
    val completedSummaryLines: List<String> = emptyList(),
    val emulatorName: String = "Cemu",
    val packageName: String = "",
    val stepTitle: String = "",
    val detail: String = "",
    val progressFraction: Float? = null,
    val error: String = "",
    val hasPendingGameLaunch: Boolean = false
)

data class WiiUDiagnosticUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val emulatorName: String = "Cemu",
    val report: String = ""
)

data class PendingBiosImport(
    val consoleFolder: String,
    val requirement: BiosRequirement
)

data class MainUiState(
    val currentTab: AppTab = AppTab.CONSOLES,
    val consolesLoading: Boolean = true,
    val consolesError: String = "",
    val consoles: List<ConsoleSummary> = emptyList(),
    val consoleSearch: String = "",
    val activeConsole: ConsoleSummary? = null,
    val consoleLoading: Boolean = false,
    val consoleError: String = "",
    val allGroups: List<GameGroup> = emptyList(),
    val filteredGroups: List<GameGroup> = emptyList(),
    val visibleLimit: Int = 40,
    val subView: LibrarySubView = LibrarySubView.ALL,
    val searchQuery: String = "",
    val filters: LibraryFilters = LibraryFilters(),
    val filterOptions: FilterOptions = FilterOptions(),
    val sortOption: SortOption = SortOption.FEATURED,
    val favorites: Set<String> = emptySet(),
    val localRoms: List<LocalRomEntry> = emptyList(),
    val loadingLocalCoverIds: Set<String> = emptySet(),
    val localScanBusy: Boolean = false,
    val myGamesSearch: String = "",
    val myGamesConsoleFilter: String = "",
    val launchState: LaunchUiState = LaunchUiState(),
    val detailGroup: GameGroup? = null,
    val versionPickerGroup: GameGroup? = null,
    val manualArtwork: ManualArtworkUiState = ManualArtworkUiState(),
    val archiveEmail: String = "",
    val archiveConfigured: Boolean = false,
    val screenScraperDevId: String = "",
    val screenScraperUsername: String = "",
    val screenScraperConfigured: Boolean = false,
    val theGamesDbConfigured: Boolean = false,
    val downloadFolderDisplay: String = "Descargas/VickymianBox (predeterminada)",
    val localRomsFolderDisplay: String = "No configurada (usa carpeta de descargas + roms/)",
    val localRomsFolderConfigured: Boolean = false,
    val romCacheSizeBytes: Long = 0L,
    val biosSummaries: List<ConsoleBiosSummary> = emptyList(),
    val showBiosDialog: Boolean = false,
    val biosSyncBusy: Boolean = false,
    val biosSyncStatus: String = "",
    val connectedGamepads: List<ConnectedGamepadInfo> = emptyList(),
    val controllerMapping: ControllerMappingConfig = ControllerMappingConfig(),
    val showControllerRemap: Boolean = false,
    val controllerRemapScopeId: String? = null,
    val capturingGamepadButton: RetroButton? = null,
    val controllerRemapStatus: String = "",
    val analyticsEnabled: Boolean = true,
    val showExternalEmulators: Boolean = false,
    val ps2Emulator: Ps2Emulator = Ps2Emulator.ARMSX2_LIBRETRO,
    val ps2ExternalEmulatorInstalled: InstalledStandaloneEmulator? = null,
    val switchEmulatorInstalled: InstalledStandaloneEmulator? = null,
    val switchAutoConfigured: Boolean = false,
    val switchAutoSetup: SwitchAutoSetupUiState = SwitchAutoSetupUiState(),
    val switchDiagnostic: SwitchDiagnosticUiState = SwitchDiagnosticUiState(),
    val wiiuEmulatorInstalled: InstalledStandaloneEmulator? = null,
    val wiiuAutoConfigured: Boolean = false,
    val wiiuAutoSetup: WiiUAutoSetupUiState = WiiUAutoSetupUiState(),
    val wiiuDiagnostic: WiiUDiagnosticUiState = WiiUDiagnosticUiState(),
    val settingsBusy: Boolean = false,
    val update: UpdateUiState = UpdateUiState(),
    val lockedConsoles: Set<String> = emptySet(),
    val premiumConsole: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VickymianBoxApplication
    private val prefs = app.prefsStore
    private val vault = app.vaultReader
    private val artwork = app.artworkRepository
    private val archiveAuth = app.archiveAuthClient
    private val runtimeRegistry = app.systemRuntimeRegistry
    private val storageLayout = app.storageLayout
    private val localLibrary = app.localLibraryRepository
    private val romExtractor = app.romExtractor
    private val downloadRepo = app.downloadRepository
    private val updateRepo = app.updateRepository
    private val biosRepo = app.biosRepository
    private val analytics = app.analyticsClient

    val downloads: StateFlow<List<DownloadRecord>> = downloadRepo.downloads

    private val _launchPlayer = MutableSharedFlow<RomLaunchPlan>(extraBufferCapacity = 2)
    val launchPlayer: SharedFlow<RomLaunchPlan> = _launchPlayer.asSharedFlow()

    private val _launchCemu = MutableSharedFlow<RomLaunchPlan>(extraBufferCapacity = 2)
    val launchCemu: SharedFlow<RomLaunchPlan> = _launchCemu.asSharedFlow()

    private val _pickBiosFile = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val pickBiosFile: SharedFlow<Unit> = _pickBiosFile.asSharedFlow()

    private var pendingBiosImport: PendingBiosImport? = null

    @Volatile
    private var localIndex: LocalLibraryIndex = localLibrary.buildIndex()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val trialLockedConsoles by lazy { loadTrialLockedConsoles(app) }

    fun setTrialRestrictions(trial: Boolean) {
        val locked = if (trial) trialLockedConsoles else emptySet()
        _uiState.update { state ->
            val closing = state.activeConsole?.id in locked
            state.copy(
                lockedConsoles = locked,
                premiumConsole = null,
                activeConsole = if (closing) null else state.activeConsole,
                currentTab = if (closing && state.currentTab == AppTab.LIBRARY) AppTab.CONSOLES else state.currentTab
            )
        }
    }

    fun dismissPremiumPrompt() {
        _uiState.update { it.copy(premiumConsole = null) }
    }

    private fun blockedByTrial(consoleId: String): Boolean {
        val locked = _uiState.value.lockedConsoles
        if (locked.isEmpty()) return false
        val runtime = runtimeRegistry.resolve(consoleId)
        if (consoleId.lowercase() !in locked && runtime?.canonicalId !in locked) return false
        _uiState.update {
            it.copy(premiumConsole = runtime?.name ?: consoleId.uppercase(), detailGroup = null, versionPickerGroup = null)
        }
        return true
    }

    fun submitBugReport(console: String, game: String, description: String, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            onComplete(app.bugReportClient.sendManual(console, game, description))
        }
    }

    private val _pickFolderForDownload = MutableSharedFlow<Uri?>(extraBufferCapacity = 2)
    val pickFolderForDownload: SharedFlow<Uri?> = _pickFolderForDownload.asSharedFlow()

    private val _pickSwitchEmulatorFolder = MutableSharedFlow<Uri>(extraBufferCapacity = 2)
    val pickSwitchEmulatorFolder: SharedFlow<Uri> = _pickSwitchEmulatorFolder.asSharedFlow()

    private val _pickWiiUEmulatorFolder = MutableSharedFlow<Uri>(extraBufferCapacity = 2)
    val pickWiiUEmulatorFolder: SharedFlow<Uri> = _pickWiiUEmulatorFolder.asSharedFlow()

    private var pendingDownloadGame: GameEntry? = null
    private var pendingSwitchLaunchPlan: RomLaunchPlan? = null
    private var awaitingSwitchInstallReturn: Boolean = false
    private var awaitingSwitchRestartReturn: Boolean = false
    private var pendingWiiULaunchPlan: RomLaunchPlan? = null
    private var awaitingWiiUInstallReturn: Boolean = false
    private var awaitingWiiURestartReturn: Boolean = false

    private val autoCoverSemaphore = Semaphore(4)
    private val attemptedAutoCoverIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val attemptedLocalCoverIds = Collections.synchronizedSet(mutableSetOf<String>())
    private var consoleLoadCounter = 0

    init {
        loadSavedSettings()
        observeLocalLibrary()
        loadConsoleIndex()
        checkForAppUpdate(silent = true)
    }

    private fun observeLocalLibrary() {
        viewModelScope.launch {
            localLibrary.entries.collect { allEntries ->
                val includeExternal = prefs.isShowExternalEmulatorsEnabled()
                val entries = allEntries.filter { runtimeRegistry.isSupportedOnAndroid(it.consoleId, includeExternal) }
                localIndex = localLibrary.buildIndex(entries)
                withContext(Dispatchers.IO) {
                    RomStreamProvider.syncSwitchRomCatalog(app, allEntries)
                }
                _uiState.update { state ->
                    val next = state.copy(
                        localRoms = entries,
                        romCacheSizeBytes = romExtractor.getCacheSizeBytes()
                    )
                    if (next.subView == LibrarySubView.MY_GAMES) {
                        next.copy(filteredGroups = computeFilteredGroups(next))
                    } else {
                        next
                    }
                }
                // Precargar automáticamente carátulas faltantes para "Mis juegos" en segundo plano
                entries.forEach { entry ->
                    if (entry.coverPath.isNullOrBlank() || !File(entry.coverPath).exists()) {
                        requestAutoCoverForLocalRom(entry)
                    }
                }
            }
        }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_uiState.value.update.checking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    update = it.update.copy(
                        checking = true,
                        showDialog = if (!silent) true else it.update.showDialog,
                        statusMessage = if (!silent) "Consultando última versión en Cloudflare R2…" else it.update.statusMessage,
                        isError = false
                    )
                )
            }
            try {
                val res = updateRepo.checkForUpdate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                _uiState.update { state ->
                    state.copy(
                        update = state.update.copy(
                            checking = false,
                            available = res.available,
                            bannerDismissed = if (res.available) false else state.update.bannerDismissed,
                            latestVersion = res.latestVersion,
                            notes = res.notes,
                            artifact = res.artifact,
                            statusMessage = if (res.available) {
                                "Nueva versión v${res.latestVersion} disponible desde Cloudflare R2."
                            } else {
                                "Tienes instalada la versión más reciente (v${BuildConfig.VERSION_NAME})."
                            },
                            isError = false
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        update = state.update.copy(
                            checking = false,
                            statusMessage = if (!silent) (e.message ?: "No se pudo buscar actualizaciones.") else state.update.statusMessage,
                            isError = !silent
                        )
                    )
                }
            }
        }
    }

    fun openUpdateDialog() {
        _uiState.update { it.copy(update = it.update.copy(showDialog = true)) }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(update = it.update.copy(showDialog = false)) }
    }

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(update = it.update.copy(bannerDismissed = true)) }
    }

    private fun loadSavedSettings() {
        val archiveCreds = prefs.getArchiveCredentials()
        val ssCreds = prefs.getScreenScraperCredentials()
        val tgdbKey = prefs.getTheGamesDbApiKey()
        val favorites = prefs.getFavorites()
        val folderDisplay = resolveDownloadFolderLabel(prefs.getDownloadTreeUri())
        val localRomsUri = prefs.getLocalRomsTreeUri()
        val localRomsDisplay = resolveLocalRomsFolderLabel(localRomsUri)
        val includeExternal = prefs.isShowExternalEmulatorsEnabled()
        _uiState.update {
            it.copy(
                favorites = favorites,
                archiveEmail = archiveCreds?.email.orEmpty(),
                archiveConfigured = archiveCreds != null,
                screenScraperDevId = ssCreds?.devId.orEmpty(),
                screenScraperUsername = ssCreds?.username.orEmpty(),
                screenScraperConfigured = ssCreds != null,
                theGamesDbConfigured = tgdbKey.isNotBlank(),
                downloadFolderDisplay = folderDisplay,
                localRomsFolderDisplay = localRomsDisplay,
                localRomsFolderConfigured = !localRomsUri.isNullOrBlank(),
                romCacheSizeBytes = romExtractor.getCacheSizeBytes(),
                biosSummaries = BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, includeExternal),
                connectedGamepads = ControllerMappingHelper.listConnectedGamepads(),
                controllerMapping = prefs.getControllerMappingConfig(),
                analyticsEnabled = prefs.isAnalyticsEnabled(),
                showExternalEmulators = includeExternal,
                ps2Emulator = prefs.getPs2Emulator(),
                ps2ExternalEmulatorInstalled = detectPs2ExternalEmulator(),
                switchEmulatorInstalled = detectSwitchEmulator(),
                switchAutoConfigured = isSwitchConfiguredForInstalled(detectSwitchEmulator()),
                wiiuEmulatorInstalled = detectWiiUEmulator(),
                wiiuAutoConfigured = isWiiUConfiguredForInstalled(detectWiiUEmulator())
            )
        }
    }

    private fun detectSwitchEmulator(): InstalledStandaloneEmulator? {
        val spec = runtimeRegistry.resolve("switch")?.spec?.android ?: return null
        return StandaloneEmulatorLauncher.detectInstalledEmulator(app, spec)
    }

    private fun detectPs2ExternalEmulator(): InstalledStandaloneEmulator? {
        val emulator = prefs.getPs2Emulator()
        val base = runtimeRegistry.resolve("ps2") ?: return null
        val runtime = emulator.resolve(base)?.takeIf { it.isExternalOnAndroid } ?: return null
        val spec = runtime.spec.android
        return StandaloneEmulatorLauncher.detectInstalledEmulator(app, spec)
    }

    fun setPs2Emulator(emulator: Ps2Emulator) {
        prefs.savePs2Emulator(emulator)
        val installed = detectPs2ExternalEmulator()
        _uiState.update { it.copy(ps2Emulator = emulator, ps2ExternalEmulatorInstalled = installed) }
    }

    fun openInstalledPs2ExternalEmulator() {
        if (blockedByTrial("ps2")) return
        val installed = detectPs2ExternalEmulator()
        if (installed == null || !StandaloneEmulatorLauncher.openEmulatorApp(app, installed.packageName)) {
            _messages.tryEmit("No se pudo abrir ${prefs.getPs2Emulator().label}. Comprueba que esté instalado.")
        }
    }

    fun openPs2ExternalEmulatorDownload(
        onOpenInBrowser: (String) -> Unit,
        onDownloadApk: (String, String) -> Unit
    ) {
        if (blockedByTrial("ps2")) return
        val emulator = prefs.getPs2Emulator()
        val spec = runtimeRegistry.resolve("ps2")?.let { emulator.resolve(it) }?.spec?.android
        val url = spec?.r2ApkUrl
        if (spec?.engine != "standalone_intent" || url.isNullOrBlank() || !url.startsWith("https://")) {
            _messages.tryEmit("No hay una descarga R2 válida configurada para ${emulator.label}.")
        } else {
            openPs2ApkDownload(url, spec.appName, spec.packageNames, onOpenInBrowser, onDownloadApk)
        }
    }

    private fun isSwitchConfiguredForInstalled(installed: InstalledStandaloneEmulator?): Boolean {
        if (installed == null) return false
        return prefs.getSwitchAutoConfiguredPackage() == installed.packageName &&
            prefs.getSwitchAutoConfiguredVersion() >= SwitchAutoConfigurator.CONFIG_SCHEMA_VERSION
    }

    private fun detectWiiUEmulator(): InstalledStandaloneEmulator? {
        val spec = runtimeRegistry.resolve("wiiu")?.spec?.android ?: return null
        return StandaloneEmulatorLauncher.detectInstalledEmulator(app, spec)
    }

    private fun isWiiUConfiguredForInstalled(installed: InstalledStandaloneEmulator?): Boolean {
        if (installed == null) return false
        return prefs.getWiiUAutoConfiguredPackage() == installed.packageName &&
            prefs.getWiiUAutoConfiguredVersion() >= WiiUAutoConfigurator.CONFIG_SCHEMA_VERSION
    }

    fun refreshStandaloneEmulators() {
        val prevInstalled = _uiState.value.switchEmulatorInstalled
        val installed = detectSwitchEmulator()
        val configured = isSwitchConfiguredForInstalled(installed)
        val prevWiiUInstalled = _uiState.value.wiiuEmulatorInstalled
        val wiiuInstalled = detectWiiUEmulator()
        val wiiuConfigured = isWiiUConfiguredForInstalled(wiiuInstalled)
        _uiState.update {
            it.copy(
                switchEmulatorInstalled = installed,
                switchAutoConfigured = configured,
                ps2ExternalEmulatorInstalled = detectPs2ExternalEmulator(),
                wiiuEmulatorInstalled = wiiuInstalled,
                wiiuAutoConfigured = wiiuConfigured
            )
        }

        if (installed != null && SwitchAutoConfigurator.supportsAutomaticProvisioning(installed.packageName)) {
            RomStreamProvider.grantSwitchTreeAccess(app, installed.packageName)
        }

        // Si el usuario acaba de volver tras pulsar «Forzar detención» en Eden, lanzar el juego
        // pendiente automáticamente en un proceso 100% limpio de Eden.
        if (awaitingSwitchRestartReturn) {
            awaitingSwitchRestartReturn = false
            val pendingPlan = pendingSwitchLaunchPlan
            pendingSwitchLaunchPlan = null
            _uiState.update { it.copy(switchAutoSetup = SwitchAutoSetupUiState()) }
            if (pendingPlan != null) {
                viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
            } else if (installed != null) {
                _messages.tryEmit("${installed.displayName} reiniciado con Turnip y botones posicionales listos.")
            }
            return
        }

        // Si el usuario acaba de volver tras pulsar «Forzar detención» en Cemu, lanzar el juego
        // pendiente automáticamente en un proceso 100% limpio de Cemu.
        if (awaitingWiiURestartReturn) {
            awaitingWiiURestartReturn = false
            val pendingPlan = pendingWiiULaunchPlan
            pendingWiiULaunchPlan = null
            _uiState.update { it.copy(wiiuAutoSetup = WiiUAutoSetupUiState()) }
            if (pendingPlan != null) {
                viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
            } else if (wiiuInstalled != null) {
                _messages.tryEmit("${wiiuInstalled.displayName} reiniciado con claves Wii U, Turnip y controles listos.")
            }
            return
        }

        // Verificar en segundo plano que la carpeta autorizada de Eden siga siendo la raíz
        // y conserve prod.keys + Firmware + driver Turnip (en Adreno) reales en disco.
        if (installed != null && configured && SwitchAutoConfigurator.supportsAutomaticProvisioning(installed.packageName)) {
            val savedUri = prefs.getSwitchAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (savedUri != null) {
                viewModelScope.launch {
                    val reallyProvisioned = SwitchAutoConfigurator.verifyAlreadyProvisioned(app, savedUri)
                    if (!reallyProvisioned) {
                        prefs.saveSwitchAutoConfiguredPackage(null)
                        _uiState.update { it.copy(switchAutoConfigured = false) }
                    }
                }
            }
        }

        // Verificar en segundo plano que Cemu siga conservando keys.txt en su carpeta raíz
        if (wiiuInstalled != null && wiiuConfigured && WiiUAutoConfigurator.supportsAutomaticProvisioning(wiiuInstalled.packageName)) {
            val savedUri = prefs.getWiiUAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (savedUri != null) {
                viewModelScope.launch {
                    val reallyProvisioned = WiiUAutoConfigurator.verifyAlreadyProvisioned(app, savedUri)
                    if (!reallyProvisioned) {
                        prefs.saveWiiUAutoConfiguredPackage(null)
                        _uiState.update { it.copy(wiiuAutoConfigured = false) }
                    }
                }
            }
        }

        // Si el usuario acaba de volver tras instalar Eden y aún no está configurado, ofrecer la
        // auto-configuración en 1 toque automáticamente.
        if (installed != null &&
            !configured &&
            SwitchAutoConfigurator.supportsAutomaticProvisioning(installed.packageName) &&
            (awaitingSwitchInstallReturn || prevInstalled == null && _uiState.value.launchState.standaloneMissingApp?.consoleId == "switch")
        ) {
            awaitingSwitchInstallReturn = false
            _uiState.update {
                it.copy(
                    launchState = LaunchUiState(),
                    switchAutoSetup = SwitchAutoSetupUiState(
                        visible = true,
                        running = false,
                        emulatorName = installed.displayName,
                        packageName = installed.packageName,
                        hasPendingGameLaunch = pendingSwitchLaunchPlan != null
                    )
                )
            }
        }

        // Si el usuario acaba de volver tras instalar Cemu y aún no está configurado, ofrecer la
        // auto-configuración en 1 toque automáticamente.
        if (wiiuInstalled != null &&
            !wiiuConfigured &&
            WiiUAutoConfigurator.supportsAutomaticProvisioning(wiiuInstalled.packageName) &&
            (awaitingWiiUInstallReturn || prevWiiUInstalled == null && _uiState.value.launchState.standaloneMissingApp?.consoleId == "wiiu")
        ) {
            awaitingWiiUInstallReturn = false
            _uiState.update {
                it.copy(
                    launchState = LaunchUiState(),
                    wiiuAutoSetup = WiiUAutoSetupUiState(
                        visible = true,
                        running = false,
                        emulatorName = wiiuInstalled.displayName,
                        packageName = wiiuInstalled.packageName,
                        hasPendingGameLaunch = pendingWiiULaunchPlan != null
                    )
                )
            }
        }
    }

    fun openInstalledSwitchEmulator() {
        if (blockedByTrial("switch")) return
        val installed = detectSwitchEmulator()
        _uiState.update {
            it.copy(
                switchEmulatorInstalled = installed,
                switchAutoConfigured = isSwitchConfiguredForInstalled(installed)
            )
        }
        if (installed == null) {
            _messages.tryEmit("No se detectó ningún emulador de Switch instalado todavía.")
            return
        }
        val opened = StandaloneEmulatorLauncher.openEmulatorApp(app, installed.packageName)
        if (!opened) {
            _messages.tryEmit("No se pudo abrir ${installed.displayName}.")
        }
    }

    fun openSwitchEmulatorDownload(onOpenUrl: (String) -> Unit) {
        if (blockedByTrial("switch")) return
        val spec = runtimeRegistry.resolve("switch")?.spec?.android ?: return
        awaitingSwitchInstallReturn = true
        viewModelScope.launch {
            val (bestUrl, isFromR2) = StandaloneEmulatorLauncher.resolveBestInstallUrl(spec)
            if (isFromR2) {
                _messages.tryEmit("Descargando Eden APK desde tu R2… Al terminar vuelve a VickymianBox.")
            }
            if (bestUrl.isNotBlank()) {
                onOpenUrl(bestUrl)
            }
        }
    }

    fun startSwitchAutoSetupDialog(forceReconfigure: Boolean = false) {
        if (blockedByTrial("switch")) return
        val installed = detectSwitchEmulator()
        if (installed == null) {
            _messages.tryEmit("Primero instala Eden desde Ajustes → Nintendo Switch.")
            return
        }
        if (!SwitchAutoConfigurator.supportsAutomaticProvisioning(installed.packageName)) {
            _messages.tryEmit("${installed.displayName} no expone DocumentProvider automático; ábrelo directamente.")
            return
        }
        // Si ya tenemos permiso persistente sobre la carpeta raíz de Eden y el usuario pidió re-configurar, ejecutar directo
        val savedUri = prefs.getSwitchAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (forceReconfigure &&
            savedUri != null &&
            SwitchAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installed.packageName) &&
            SwitchAutoConfigurator.isRootEmulatorTreeUri(savedUri)
        ) {
            runSwitchAutoProvisioning(savedUri, installed)
            return
        }
        _uiState.update {
            it.copy(
                switchAutoSetup = SwitchAutoSetupUiState(
                    visible = true,
                    running = false,
                    emulatorName = installed.displayName,
                    packageName = installed.packageName,
                    hasPendingGameLaunch = pendingSwitchLaunchPlan != null
                )
            )
        }
    }

    fun openSwitchDiagnostic() {
        val installed = detectSwitchEmulator()
        if (installed == null) {
            _messages.tryEmit("No se detectó ningún emulador de Switch instalado.")
            return
        }
        val savedUri = prefs.getSwitchAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        _uiState.update {
            it.copy(
                switchDiagnostic = SwitchDiagnosticUiState(
                    visible = true,
                    loading = true,
                    emulatorName = installed.displayName,
                    report = "Leyendo carpeta y log de ${installed.displayName}…"
                )
            )
        }
        viewModelScope.launch {
            val report = SwitchAutoConfigurator.collectEdenDiagnostic(
                context = app,
                treeUri = savedUri,
                installedPackage = installed.packageName
            )
            _uiState.update {
                it.copy(
                    switchDiagnostic = it.switchDiagnostic.copy(
                        loading = false,
                        report = report
                    )
                )
            }
        }
    }

    fun dismissSwitchDiagnostic() {
        _uiState.update { it.copy(switchDiagnostic = SwitchDiagnosticUiState()) }
    }

    fun requestSwitchEmulatorFolderPermission() {
        val installed = detectSwitchEmulator() ?: return
        val savedUri = prefs.getSwitchAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (savedUri != null &&
            SwitchAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installed.packageName) &&
            SwitchAutoConfigurator.isRootEmulatorTreeUri(savedUri)
        ) {
            val stillValid = runCatching {
                val doc = DocumentFile.fromTreeUri(app, savedUri)
                doc != null && doc.exists() && doc.canWrite()
            }.getOrDefault(false)
            if (stillValid) {
                runSwitchAutoProvisioning(savedUri, installed)
                return
            }
        }
        val initialUri = SwitchAutoConfigurator.buildInitialTreeUri(installed.packageName)
        _pickSwitchEmulatorFolder.tryEmit(initialUri)
    }

    fun onSwitchEmulatorFolderPicked(uri: Uri?) {
        val installed = detectSwitchEmulator() ?: return
        if (uri == null) {
            _uiState.update {
                it.copy(
                    switchAutoSetup = it.switchAutoSetup.copy(
                        running = false,
                        error = "No se otorgó permiso a la carpeta de ${installed.displayName}. Pulsa «Autorizar y configurar» y luego «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        if (!SwitchAutoConfigurator.isMatchingEmulatorTreeUri(uri, installed.packageName)) {
            _uiState.update {
                it.copy(
                    switchAutoSetup = it.switchAutoSetup.copy(
                        visible = true,
                        running = false,
                        error = "Elegiste otra carpeta. Abre el menú lateral izquierdo (☰), toca «${installed.displayName}» y luego pulsa «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        if (!SwitchAutoConfigurator.isRootEmulatorTreeUri(uri)) {
            val sub = SwitchAutoConfigurator.extractTreeSubfolder(uri).orEmpty()
            _uiState.update {
                it.copy(
                    switchAutoSetup = it.switchAutoSetup.copy(
                        visible = true,
                        running = false,
                        error = "Entraste en una subcarpeta (${sub.ifBlank { "interna" }}). Retrocede a la carpeta raíz «${installed.displayName}» sin entrar en subcarpetas y pulsa «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        prefs.saveSwitchAutoConfigTreeUri(uri.toString())
        runSwitchAutoProvisioning(uri, installed)
    }

    private fun runSwitchAutoProvisioning(treeUri: Uri, installed: InstalledStandaloneEmulator) {
        if (_uiState.value.switchAutoSetup.running) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    switchAutoSetup = SwitchAutoSetupUiState(
                        visible = true,
                        running = true,
                        emulatorName = installed.displayName,
                        packageName = installed.packageName,
                        stepTitle = "Iniciando configuración automática de ${installed.displayName}…",
                        progressFraction = 0.01f,
                        hasPendingGameLaunch = pendingSwitchLaunchPlan != null
                    )
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    RomStreamProvider.syncSwitchRomCatalog(app, localLibrary.entries.value)
                }
                val switchTreeUri = RomStreamProvider.switchRomsTreeUri(app.packageName).toString()
                val summary = SwitchAutoConfigurator.configureEmulatorFromR2(
                    context = app,
                    treeUri = treeUri,
                    installedPackage = installed.packageName,
                    switchRomsTreeUri = switchTreeUri,
                    biosRepository = biosRepo,
                    tempCacheDir = storageLayout.cacheRootDir
                ) { progress ->
                    _uiState.update { state ->
                        state.copy(
                            switchAutoSetup = state.switchAutoSetup.copy(
                                stepTitle = progress.stepTitle,
                                detail = progress.detail,
                                progressFraction = progress.progressFraction
                            )
                        )
                    }
                }
                prefs.saveSwitchAutoConfiguredPackage(installed.packageName)
                prefs.saveSwitchAutoConfiguredVersion(SwitchAutoConfigurator.CONFIG_SCHEMA_VERSION)
                analytics.track(
                    event = AnalyticsClient.EVENT_FEATURE_USED,
                    consoleId = "switch",
                    detail = "switch_auto_setup:${installed.displayName.lowercase()}"
                )
                val totalFw = summary.firmwareFilesInstalled + summary.firmwareFilesSkipped
                val summaryLines = buildList {
                    add("Claves prod.keys y title.keys (${summary.keysInstalled})")
                    add("Firmware Switch 22.5.0 ($totalFw archivos)")
                    if (summary.turnipDriverInstalled) add("Driver GPU ${summary.turnipDriverName} activado")
                    if (summary.positionalGamepadName.isNotBlank()) {
                        add("Mando posicional Switch: ${summary.positionalGamepadName} (A=Der, B=Abajo, X=Arriba, Y=Izq)")
                    }
                    if (summary.gameDirConfigured) add("Carpeta de ROMs + idioma Español")
                }
                _uiState.update {
                    it.copy(
                        switchAutoConfigured = true,
                        switchAutoSetup = SwitchAutoSetupUiState(
                            visible = true,
                            running = false,
                            awaitingRestart = true,
                            completedSummaryLines = summaryLines,
                            emulatorName = installed.displayName,
                            packageName = installed.packageName,
                            hasPendingGameLaunch = pendingSwitchLaunchPlan != null
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        switchAutoSetup = state.switchAutoSetup.copy(
                            visible = true,
                            running = false,
                            awaitingRestart = false,
                            error = e.message ?: "No se pudo completar la configuración automática de ${installed.displayName}."
                        )
                    )
                }
            }
        }
    }

    fun openSwitchAppInfoToRestart() {
        val pkg = _uiState.value.switchAutoSetup.packageName.ifBlank {
            detectSwitchEmulator()?.packageName.orEmpty()
        }
        if (pkg.isBlank()) return
        awaitingSwitchRestartReturn = true
        val opened = StandaloneEmulatorLauncher.openEmulatorAppInfo(app, pkg)
        if (!opened) {
            awaitingSwitchRestartReturn = false
            _messages.tryEmit("Cierra Eden desde apps recientes y vuelve a tocar ▶ Jugar.")
        }
    }

    fun finishSwitchSetupAndLaunchNow() {
        awaitingSwitchRestartReturn = false
        val pendingPlan = pendingSwitchLaunchPlan
        pendingSwitchLaunchPlan = null
        _uiState.update { it.copy(switchAutoSetup = SwitchAutoSetupUiState()) }
        if (pendingPlan != null) {
            viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
        }
    }

    fun skipSwitchAutoSetupAndLaunch() {
        val pendingPlan = pendingSwitchLaunchPlan
        pendingSwitchLaunchPlan = null
        _uiState.update { it.copy(switchAutoSetup = SwitchAutoSetupUiState()) }
        if (pendingPlan != null) {
            viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
        }
    }

    fun dismissSwitchAutoSetup() {
        if (_uiState.value.switchAutoSetup.running) return
        pendingSwitchLaunchPlan = null
        _uiState.update { it.copy(switchAutoSetup = SwitchAutoSetupUiState()) }
    }

    fun openInstalledWiiUEmulator() {
        if (blockedByTrial("wiiu")) return
        val installed = detectWiiUEmulator()
        _uiState.update {
            it.copy(
                wiiuEmulatorInstalled = installed,
                wiiuAutoConfigured = isWiiUConfiguredForInstalled(installed)
            )
        }
        if (installed == null) {
            _messages.tryEmit("No se detectó Cemu instalado todavía.")
            return
        }
        val opened = StandaloneEmulatorLauncher.openEmulatorApp(app, installed.packageName)
        if (!opened) {
            _messages.tryEmit("No se pudo abrir ${installed.displayName}.")
        }
    }

    fun openWiiUEmulatorDownload(onOpenUrl: (String) -> Unit) {
        if (blockedByTrial("wiiu")) return
        val spec = runtimeRegistry.resolve("wiiu")?.spec?.android ?: return
        awaitingWiiUInstallReturn = true
        viewModelScope.launch {
            val (bestUrl, isFromR2) = StandaloneEmulatorLauncher.resolveBestInstallUrl(spec)
            if (isFromR2) {
                _messages.tryEmit("Descargando Cemu APK desde tu R2… Al terminar vuelve a VickymianBox.")
            }
            if (bestUrl.isNotBlank()) {
                onOpenUrl(bestUrl)
            }
        }
    }

    fun startWiiUAutoSetupDialog(forceReconfigure: Boolean = false) {
        if (blockedByTrial("wiiu")) return
        val installed = detectWiiUEmulator()
        if (installed == null) {
            _messages.tryEmit("Primero instala Cemu desde Ajustes → Nintendo Wii U.")
            return
        }
        if (!WiiUAutoConfigurator.supportsAutomaticProvisioning(installed.packageName)) {
            _messages.tryEmit("${installed.displayName} no expone DocumentProvider automático; ábrelo directamente.")
            return
        }
        val savedUri = prefs.getWiiUAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (forceReconfigure &&
            savedUri != null &&
            WiiUAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installed.packageName) &&
            WiiUAutoConfigurator.isRootEmulatorTreeUri(savedUri)
        ) {
            runWiiUAutoProvisioning(savedUri, installed)
            return
        }
        _uiState.update {
            it.copy(
                wiiuAutoSetup = WiiUAutoSetupUiState(
                    visible = true,
                    running = false,
                    emulatorName = installed.displayName,
                    packageName = installed.packageName,
                    hasPendingGameLaunch = pendingWiiULaunchPlan != null
                )
            )
        }
    }

    fun openWiiUDiagnostic() {
        val installed = detectWiiUEmulator()
        if (installed == null) {
            _messages.tryEmit("No se detectó Cemu instalado.")
            return
        }
        val savedUri = prefs.getWiiUAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        _uiState.update {
            it.copy(
                wiiuDiagnostic = WiiUDiagnosticUiState(
                    visible = true,
                    loading = true,
                    emulatorName = installed.displayName,
                    report = "Leyendo carpeta y log de ${installed.displayName}…"
                )
            )
        }
        viewModelScope.launch {
            val report = WiiUAutoConfigurator.collectCemuDiagnostic(
                context = app,
                treeUri = savedUri,
                installedPackage = installed.packageName
            )
            _uiState.update {
                it.copy(
                    wiiuDiagnostic = it.wiiuDiagnostic.copy(
                        loading = false,
                        report = report
                    )
                )
            }
        }
    }

    fun dismissWiiUDiagnostic() {
        _uiState.update { it.copy(wiiuDiagnostic = WiiUDiagnosticUiState()) }
    }

    fun requestWiiUEmulatorFolderPermission() {
        val installed = detectWiiUEmulator() ?: return
        val savedUri = prefs.getWiiUAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (savedUri != null &&
            WiiUAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installed.packageName) &&
            WiiUAutoConfigurator.isRootEmulatorTreeUri(savedUri)
        ) {
            val stillValid = runCatching {
                val doc = DocumentFile.fromTreeUri(app, savedUri)
                doc != null && doc.exists() && doc.canWrite()
            }.getOrDefault(false)
            if (stillValid) {
                runWiiUAutoProvisioning(savedUri, installed)
                return
            }
        }
        val initialUri = WiiUAutoConfigurator.buildInitialTreeUri(installed.packageName)
        _pickWiiUEmulatorFolder.tryEmit(initialUri)
    }

    fun onWiiUEmulatorFolderPicked(uri: Uri?) {
        val installed = detectWiiUEmulator() ?: return
        if (uri == null) {
            _uiState.update {
                it.copy(
                    wiiuAutoSetup = it.wiiuAutoSetup.copy(
                        running = false,
                        error = "No se otorgó permiso a la carpeta de ${installed.displayName}. Pulsa «Autorizar y configurar» y luego «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        if (!WiiUAutoConfigurator.isMatchingEmulatorTreeUri(uri, installed.packageName)) {
            _uiState.update {
                it.copy(
                    wiiuAutoSetup = it.wiiuAutoSetup.copy(
                        visible = true,
                        running = false,
                        error = "Elegiste otra carpeta. Abre el menú lateral izquierdo (☰), toca «${installed.displayName}» y luego pulsa «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        if (!WiiUAutoConfigurator.isRootEmulatorTreeUri(uri)) {
            val sub = WiiUAutoConfigurator.extractTreeSubfolder(uri).orEmpty()
            _uiState.update {
                it.copy(
                    wiiuAutoSetup = it.wiiuAutoSetup.copy(
                        visible = true,
                        running = false,
                        error = "Entraste en una subcarpeta (${sub.ifBlank { "interna" }}). Retrocede a la carpeta raíz «${installed.displayName}» sin entrar en subcarpetas y pulsa «USAR ESTA CARPETA»."
                    )
                )
            }
            return
        }
        prefs.saveWiiUAutoConfigTreeUri(uri.toString())
        runWiiUAutoProvisioning(uri, installed)
    }

    private fun runWiiUAutoProvisioning(treeUri: Uri, installed: InstalledStandaloneEmulator) {
        if (_uiState.value.wiiuAutoSetup.running) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    wiiuAutoSetup = WiiUAutoSetupUiState(
                        visible = true,
                        running = true,
                        emulatorName = installed.displayName,
                        packageName = installed.packageName,
                        stepTitle = "Iniciando configuración automática de ${installed.displayName}…",
                        progressFraction = 0.01f,
                        hasPendingGameLaunch = pendingWiiULaunchPlan != null
                    )
                )
            }
            try {
                val summary = WiiUAutoConfigurator.configureEmulatorFromR2(
                    context = app,
                    treeUri = treeUri,
                    installedPackage = installed.packageName,
                    biosRepository = biosRepo,
                    tempCacheDir = storageLayout.cacheRootDir
                ) { progress ->
                    _uiState.update { state ->
                        state.copy(
                            wiiuAutoSetup = state.wiiuAutoSetup.copy(
                                stepTitle = progress.stepTitle,
                                detail = progress.detail,
                                progressFraction = progress.progressFraction
                            )
                        )
                    }
                }
                prefs.saveWiiUAutoConfiguredPackage(installed.packageName)
                prefs.saveWiiUAutoConfiguredVersion(WiiUAutoConfigurator.CONFIG_SCHEMA_VERSION)
                analytics.track(
                    event = AnalyticsClient.EVENT_FEATURE_USED,
                    consoleId = "wiiu",
                    detail = "wiiu_auto_setup:${installed.displayName.lowercase()}"
                )
                val summaryLines = buildList {
                    add("Claves Wii U (keys.txt)" + if (summary.otpInstalled && summary.seepromInstalled) " + otp.bin + seeprom.bin" else "")
                    if (summary.sharedDataInstalled) add("Datos compartidos Wii U (shareddata.bin, 32 MB)")
                    if (summary.turnipDriverInstalled) add("Driver GPU ${summary.turnipDriverName} activado")
                    if (summary.positionalGamepadName.isNotBlank()) {
                        add("Wii U GamePad posicional: ${summary.positionalGamepadName} (A=Der, B=Abajo, X=Arriba, Y=Izq)")
                    }
                    if (summary.spanishConfigured) add("Idioma Español + gráficos Vulkan")
                }
                _uiState.update {
                    it.copy(
                        wiiuAutoConfigured = true,
                        wiiuAutoSetup = WiiUAutoSetupUiState(
                            visible = true,
                            running = false,
                            awaitingRestart = true,
                            completedSummaryLines = summaryLines,
                            emulatorName = installed.displayName,
                            packageName = installed.packageName,
                            hasPendingGameLaunch = pendingWiiULaunchPlan != null
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        wiiuAutoSetup = it.wiiuAutoSetup.copy(
                            visible = true,
                            running = false,
                            error = e.message ?: "No se pudo completar la configuración automática de ${installed.displayName}."
                        )
                    )
                }
            }
        }
    }

    fun openWiiUAppInfoToRestart() {
        val pkg = _uiState.value.wiiuAutoSetup.packageName.ifBlank {
            detectWiiUEmulator()?.packageName.orEmpty()
        }
        if (pkg.isBlank()) return
        awaitingWiiURestartReturn = true
        val opened = StandaloneEmulatorLauncher.openEmulatorAppInfo(app, pkg)
        if (!opened) {
            awaitingWiiURestartReturn = false
            _messages.tryEmit("Cierra Cemu desde apps recientes y vuelve a tocar ▶ Jugar.")
        }
    }

    fun finishWiiUSetupAndLaunchNow() {
        awaitingWiiURestartReturn = false
        val pendingPlan = pendingWiiULaunchPlan
        pendingWiiULaunchPlan = null
        _uiState.update { it.copy(wiiuAutoSetup = WiiUAutoSetupUiState()) }
        if (pendingPlan != null) {
            viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
        }
    }

    fun skipWiiUAutoSetupAndLaunch() {
        val pendingPlan = pendingWiiULaunchPlan
        pendingWiiULaunchPlan = null
        _uiState.update { it.copy(wiiuAutoSetup = WiiUAutoSetupUiState()) }
        if (pendingPlan != null) {
            viewModelScope.launch { launchStandalonePlanDirect(pendingPlan) }
        }
    }

    fun dismissWiiUAutoSetup() {
        if (_uiState.value.wiiuAutoSetup.running) return
        pendingWiiULaunchPlan = null
        _uiState.update { it.copy(wiiuAutoSetup = WiiUAutoSetupUiState()) }
    }

    private fun resolveDownloadFolderLabel(uriString: String?): String {
        if (uriString.isNullOrBlank()) return "Descargas/VickymianBox (predeterminada)"
        return runCatching {
            val doc = DocumentFile.fromTreeUri(app, Uri.parse(uriString))
            doc?.name?.takeIf { it.isNotBlank() }?.let { "Carpeta personalizada: $it" }
        }.getOrNull() ?: "Carpeta personalizada seleccionada"
    }

    private fun resolveLocalRomsFolderLabel(uriString: String?): String {
        if (uriString.isNullOrBlank()) return "No configurada (usa carpeta de descargas + roms/)"
        return runCatching {
            val doc = DocumentFile.fromTreeUri(app, Uri.parse(uriString))
            doc?.name?.takeIf { it.isNotBlank() }?.let { "Carpeta local: $it" }
        }.getOrNull() ?: "Carpeta local seleccionada"
    }

    fun loadConsoleIndex(force: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(consolesLoading = true, consolesError = "") }
            try {
                val includeExternal = prefs.isShowExternalEmulatorsEnabled()
                val list = vault.readIndex(force = force)
                    .filter { console -> runtimeRegistry.isSupportedOnAndroid(console.id, includeExternal) }
                _uiState.update { it.copy(consolesLoading = false, consoles = list) }
                if (force) _messages.tryEmit("Catálogos actualizados.")
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        consolesLoading = false,
                        consolesError = e.message ?: "No se pudieron cargar los catálogos cifrados."
                    )
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { state ->
            if (tab == AppTab.LIBRARY && state.activeConsole == null) {
                state.copy(currentTab = AppTab.CONSOLES)
            } else {
                state.copy(currentTab = tab)
            }
        }
    }

    fun updateConsoleSearch(value: String) {
        _uiState.update { it.copy(consoleSearch = value) }
    }

    fun openConsole(console: ConsoleSummary, force: Boolean = false) {
        if (blockedByTrial(console.id)) return
        val token = ++consoleLoadCounter
        attemptedAutoCoverIds.clear()
        analytics.track(AnalyticsClient.EVENT_CONSOLE_OPEN, consoleId = console.id)
        _uiState.update {
            it.copy(
                currentTab = AppTab.LIBRARY,
                activeConsole = console,
                consoleLoading = true,
                consoleError = "",
                allGroups = emptyList(),
                filteredGroups = emptyList(),
                subView = LibrarySubView.ALL,
                searchQuery = "",
                filters = LibraryFilters(),
                filterOptions = FilterOptions(),
                sortOption = SortOption.FEATURED,
                visibleLimit = PAGE_SIZE
            )
        }

        viewModelScope.launch {
            try {
                val loaded = vault.loadConsole(console.id, force = force)
                val hydrated = withContext(Dispatchers.Default) {
                    val gamesById = loaded.games.associateBy { it.id }
                    val groups = loaded.gameGroups.mapNotNull { ids ->
                        val variants = ids.mapNotNull { gamesById[it] }
                        if (variants.isEmpty()) return@mapNotNull null
                        val coverVariant = variants.firstNotNullOfOrNull { v ->
                            artwork.getCachedCoverPath(v)?.let { path -> v to path }
                        }
                        val primary = coverVariant?.first
                            ?: variants.firstOrNull { it.img.isNotBlank() }
                            ?: variants.first()
                        val mergedLangs = variants.flatMap { v ->
                            v.languages.ifEmpty { v.language.split(",").map { s -> s.trim() }.filter { s -> s.isNotEmpty() } }
                        }.distinct().sorted()
                        GameGroup(
                            id = variants.first().id,
                            consoleId = console.id,
                            primary = primary,
                            variants = variants,
                            mergedLanguages = mergedLangs,
                            coverPath = coverVariant?.second
                        )
                    }
                    val opts = FilterOptions(
                        categories = loaded.games.mapNotNull { it.category.takeIf(String::isNotBlank) }.distinct().sorted(),
                        genres = loaded.games.mapNotNull { it.genre.substringBefore(" / ").trim().takeIf(String::isNotBlank) }.distinct().sorted(),
                        languages = loaded.games.flatMap { it.languages }.filter(String::isNotBlank).distinct().sorted(),
                        years = loaded.games.mapNotNull { it.year.takeIf(String::isNotBlank) }.distinct().sortedByDescending { it.toIntOrNull() ?: 0 },
                        players = loaded.games.mapNotNull { it.players.takeIf(String::isNotBlank) }.distinct().sorted()
                    )
                    groups to opts
                }
                if (token != consoleLoadCounter) return@launch
                _uiState.update { state ->
                    val next = state.copy(
                        consoleLoading = false,
                        allGroups = hydrated.first,
                        filterOptions = hydrated.second
                    )
                    next.copy(filteredGroups = computeFilteredGroups(next))
                }
            } catch (e: Exception) {
                if (token != consoleLoadCounter) return@launch
                _uiState.update {
                    it.copy(
                        consoleLoading = false,
                        consoleError = e.message ?: "No se pudo cargar el catálogo de ${console.name}."
                    )
                }
            }
        }
    }

    fun setSubView(subView: LibrarySubView) {
        _uiState.update { state ->
            val next = state.copy(subView = subView, visibleLimit = PAGE_SIZE)
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { state ->
            val next = state.copy(searchQuery = query, visibleLimit = PAGE_SIZE)
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun setFilters(filters: LibraryFilters) {
        _uiState.update { state ->
            val next = state.copy(filters = filters, visibleLimit = PAGE_SIZE)
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun clearFilters() {
        _uiState.update { state ->
            val next = state.copy(
                searchQuery = "",
                filters = LibraryFilters(),
                sortOption = SortOption.FEATURED,
                visibleLimit = PAGE_SIZE
            )
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun setSortOption(option: SortOption) {
        _uiState.update { state ->
            val next = state.copy(sortOption = option, visibleLimit = PAGE_SIZE)
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun loadMoreGames() {
        _uiState.update { it.copy(visibleLimit = it.visibleLimit + PAGE_SIZE) }
    }

    fun toggleFavorite(group: GameGroup) {
        _uiState.update { state ->
            val ids = group.variants.map { it.id }
            val alreadyFav = ids.any { it in state.favorites }
            val updatedFavs = if (alreadyFav) {
                state.favorites - ids.toSet()
            } else {
                state.favorites + ids
            }
            prefs.saveFavorites(updatedFavs)
            val next = state.copy(favorites = updatedFavs)
            next.copy(filteredGroups = computeFilteredGroups(next))
        }
    }

    fun isGroupFavorite(group: GameGroup, favorites: Set<String> = _uiState.value.favorites): Boolean {
        return group.variants.any { it.id in favorites }
    }

    fun requestAutoCover(group: GameGroup) {
        if (group.coverPath != null) return
        val game = group.primary
        if (!attemptedAutoCoverIds.add(game.id)) return

        viewModelScope.launch {
            autoCoverSemaphore.withPermit {
                val savedPath = artwork.loadAutoCover(
                    game = game,
                    screenScraperCredentials = prefs.getScreenScraperCredentials(),
                    allowLibretroFallback = game.img.isBlank()
                ) ?: return@withPermit
                applyUpdatedCover(group.id, savedPath)
            }
        }
    }

    fun requestAutoCoverForLocalRom(entry: LocalRomEntry) {
        if (!entry.coverPath.isNullOrBlank() && File(entry.coverPath).exists()) return
        if (!attemptedLocalCoverIds.add(entry.id)) return

        _uiState.update { it.copy(loadingLocalCoverIds = it.loadingLocalCoverIds + entry.id) }
        viewModelScope.launch {
            try {
                autoCoverSemaphore.withPermit {
                    val savedPath = resolveCoverForLocalRom(entry)
                    if (savedPath != null) {
                        localLibrary.updateEntryCover(entry.id, savedPath)
                        syncLocalCoverToActiveConsole(entry, savedPath)
                    }
                }
            } finally {
                _uiState.update { it.copy(loadingLocalCoverIds = it.loadingLocalCoverIds - entry.id) }
            }
        }
    }

    private suspend fun resolveCoverForLocalRom(entry: LocalRomEntry): String? {
        val ssCreds = prefs.getScreenScraperCredentials()
        val index = runCatching { vault.readIndex(force = false) }.getOrDefault(emptyList())
        val candidateConsoleIds = LocalRomCatalogMatcher.candidateCatalogConsoleIds(entry, index, runtimeRegistry)

        for (catalogConsoleId in candidateConsoleIds) {
            val catalog = runCatching { vault.loadConsole(catalogConsoleId, force = false) }.getOrNull() ?: continue
            val match = LocalRomCatalogMatcher.matchInCatalog(entry, catalog) { variant ->
                artwork.getCachedCoverPath(variant)
            } ?: continue

            val cached = match.cachedCoverPath
            if (!cached.isNullOrBlank() && File(cached).exists()) {
                return cached
            }

            // Intentar primero con la variante principal (R2 exacto -> Libretro -> ScreenScraper)
            val fromPrimary = artwork.loadAutoCover(
                game = match.primaryForCover,
                screenScraperCredentials = ssCreds,
                allowLibretroFallback = true
            )
            if (fromPrimary != null) return fromPrimary

            // Si hay variantes hermanas en el mismo grupo con distinto hash `img`, probar hasta 2 más
            val altVariants = match.groupVariants
                .filter { it.id != match.primaryForCover.id && it.img.isNotBlank() && it.img != match.primaryForCover.img }
                .distinctBy { it.img }
                .take(2)
            for (alt in altVariants) {
                val fromAlt = artwork.loadAutoCover(
                    game = alt,
                    screenScraperCredentials = ssCreds,
                    allowLibretroFallback = false
                )
                if (fromAlt != null) return fromAlt
            }
        }

        // Respaldo para ROMs locales no presentes en el catálogo (Libretro Thumbnails -> ScreenScraper)
        val runtime = runtimeRegistry.resolve(entry.consoleId)
        val fallbackGame = GameEntry(
            id = entry.gameId.ifBlank { entry.id },
            name = entry.title.ifBlank { LocalLibraryRepository.titleFromFilename(entry.filename) },
            file = entry.filename,
            downloadFilename = entry.filename,
            consoleId = entry.consoleId,
            consoleName = runtime?.name ?: entry.consoleId,
            consoleShortName = entry.consoleId.uppercase()
        )
        return artwork.loadAutoCover(
            game = fallbackGame,
            screenScraperCredentials = ssCreds,
            allowLibretroFallback = true
        )
    }

    private fun syncLocalCoverToActiveConsole(entry: LocalRomEntry, coverPath: String) {
        val activeGroups = _uiState.value.allGroups
        if (activeGroups.isEmpty()) return
        val matchingGroup = activeGroups.firstOrNull { group ->
            group.coverPath == null && localIndex.findForGroup(group)?.id == entry.id
        } ?: return
        applyUpdatedCover(matchingGroup.id, coverPath)
    }

    private fun applyUpdatedCover(groupId: String, coverPath: String) {
        val group = _uiState.value.allGroups.firstOrNull { it.id == groupId }
        if (group != null) {
            localIndex.findForGroup(group)?.let { localEntry ->
                localLibrary.updateEntryCover(localEntry.id, coverPath)
            }
        }
        _uiState.update { state ->
            val updatedAll = state.allGroups.map { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            val updatedFiltered = state.filteredGroups.map { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            val updatedDetail = state.detailGroup?.let { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            state.copy(allGroups = updatedAll, filteredGroups = updatedFiltered, detailGroup = updatedDetail)
        }
    }

    fun resolveRuntime(consoleId: String): ResolvedSystemRuntime? {
        return runtimeRegistry.resolve(consoleId)
    }

    fun findLocalRomForGroup(group: GameGroup): LocalRomEntry? {
        return localIndex.findForGroup(group)
    }

    fun findLocalRomsForGroup(group: GameGroup): Map<String, LocalRomEntry> {
        return localIndex.findAllForGroup(group)
    }

    fun countLocalGroupsInActiveConsole(groups: List<GameGroup>): Int {
        return groups.count { localIndex.findForGroup(it) != null }
    }

    fun setMyGamesSearch(query: String) {
        _uiState.update { it.copy(myGamesSearch = query) }
    }

    fun setMyGamesConsoleFilter(consoleId: String) {
        _uiState.update { it.copy(myGamesConsoleFilter = consoleId) }
    }

    fun scanLocalLibrary(showMessage: Boolean = true) {
        if (_uiState.value.localScanBusy) return
        attemptedLocalCoverIds.clear()
        viewModelScope.launch {
            _uiState.update { it.copy(localScanBusy = true) }
            try {
                val summary = localLibrary.scanLocalFolders(
                    downloadTreeUri = prefs.getDownloadTreeUri(),
                    localRomsTreeUri = prefs.getLocalRomsTreeUri()
                )
                if (showMessage) {
                    val msg = if (summary.addedCount > 0) {
                        "Escaneo completado: ${summary.addedCount} nuevos ROMs (${summary.totalCount} en total)."
                    } else {
                        "Biblioteca local al día (${summary.totalCount} juegos)."
                    }
                    _messages.tryEmit(msg)
                }
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "No se pudieron escanear las carpetas locales.")
            } finally {
                _uiState.update { it.copy(localScanBusy = false) }
            }
        }
    }

    fun setLocalRomsFolderUri(uri: Uri?) {
        prefs.saveLocalRomsTreeUri(uri?.toString())
        val label = resolveLocalRomsFolderLabel(uri?.toString())
        _uiState.update {
            it.copy(
                localRomsFolderDisplay = label,
                localRomsFolderConfigured = uri != null
            )
        }
        if (uri != null) {
            scanLocalLibrary(showMessage = true)
        } else {
            _messages.tryEmit("Carpeta local opcional restablecida.")
        }
    }

    fun clearRomExtractCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) {
                val bytes = romExtractor.clearCache()
                localLibrary.clearAllExtractedRomPaths()
                bytes
            }
            _uiState.update { it.copy(romCacheSizeBytes = romExtractor.getCacheSizeBytes()) }
            _messages.tryEmit(
                if (freed > 0L) "Archivos descomprimidos y caché liberados (${formatBytesEs(freed)})."
                else "No había archivos descomprimidos ni caché temporal."
            )
        }
    }

    fun removeLocalRomEntry(entry: LocalRomEntry) {
        localLibrary.removeEntry(entry.id)
        _messages.tryEmit("${entry.title} quitado de Mis juegos.")
    }

    fun playGameGroup(group: GameGroup) {
        val local = localIndex.findForGroup(group)
        if (local == null) {
            onDownloadGroupClicked(group)
            return
        }
        if (group.coverPath != null && local.coverPath != group.coverPath) {
            localLibrary.updateEntryCover(local.id, group.coverPath)
        }
        _uiState.update { it.copy(detailGroup = null, versionPickerGroup = null) }
        playLocalRom(local)
    }

    fun playCompletedDownload(record: DownloadRecord) {
        val entry = localLibrary.registerDownloadedRom(
            record,
            coverPath = record.coverPath.takeIf { it.isNotBlank() }
        )
        if (entry == null) {
            _messages.tryEmit("No se encontró el archivo descargado para ejecutar.")
            return
        }
        playLocalRom(entry)
    }

    fun playLocalRom(entry: LocalRomEntry) {
        if (blockedByTrial(entry.consoleId)) return
        _uiState.update {
            it.copy(
                detailGroup = null,
                versionPickerGroup = null,
                launchState = LaunchUiState(
                    active = true,
                    loading = true,
                    title = entry.title,
                    stageLabel = RomPreparationStage.CHECKING_CACHE.label
                )
            )
        }
        viewModelScope.launch {
            try {
                val baseRuntime = runtimeRegistry.resolve(entry.consoleId)
                val selectedRuntime = if (baseRuntime?.canonicalId == "ps2") {
                    prefs.getPs2Emulator().resolve(baseRuntime)
                        ?: error("No está configurado el emulador seleccionado de PS2.")
                } else {
                    baseRuntime
                }
                if (selectedRuntime?.spec?.android?.core == "armsx2" &&
                    android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P
                ) {
                    error("ARMSX2 Libretro requiere Android 9 o superior. Selecciona otro emulador de PS2.")
                }
                val plan = localLibrary.prepareRomForLaunch(entry, selectedRuntime) { stage ->
                    _uiState.update { state ->
                        state.copy(launchState = state.launchState.copy(stageLabel = stage.label))
                    }
                }
                val runtime = plan.runtime
                _uiState.update { state ->
                    state.copy(
                        romCacheSizeBytes = romExtractor.getCacheSizeBytes(),
                        biosSummaries = BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, state.showExternalEmulators)
                    )
                }

                when (runtime?.engineType) {
                    AndroidEngineType.LIBRETRO -> {
                        var effectivePlan = plan
                        if (plan.missingRequiredBios.isNotEmpty()) {
                            _uiState.update { state ->
                                state.copy(
                                    launchState = state.launchState.copy(
                                        stageLabel = "Descargando BIOS requerida desde R2…"
                                    )
                                )
                            }
                            val ensured = biosRepo.ensureRequiredBiosForConsole(runtime, storageLayout)
                            if (ensured.downloadedFilenames.isNotEmpty()) {
                                _messages.tryEmit("BIOS lista: ${ensured.downloadedFilenames.joinToString(", ")}")
                                analytics.track(
                                    event = AnalyticsClient.EVENT_FEATURE_USED,
                                    consoleId = runtime.storageFolder,
                                    detail = "bios_auto_download"
                                )
                            }
                            _uiState.update { state ->
                                state.copy(
                                    biosSummaries = BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, state.showExternalEmulators)
                                )
                            }
                            effectivePlan = plan.copy(
                                biosStatus = storageLayout.checkBiosStatus(runtime)
                            )
                        }

                        if (effectivePlan.missingRequiredBios.isEmpty()) {
                            val coreLib = runtime.spec.android.coreLibrary
                            if (coreLib.contains("armsx2", ignoreCase = true)) {
                                _uiState.update { state ->
                                    state.copy(
                                        launchState = state.launchState.copy(
                                            stageLabel = "Preparando recursos de ARMSX2…"
                                        )
                                    )
                                }
                                withContext(Dispatchers.IO) {
                                    CoreSystemAssetsExtractor.ensureArmsx2Resources(app, effectivePlan.biosDir)
                                    check(
                                        CoreSystemAssetsExtractor.syncPcsx2Bios(
                                            effectivePlan.biosDir,
                                            CoreSystemAssetsExtractor.armsx2SystemDir(effectivePlan.biosDir)
                                        ) != null
                                    ) { "No se pudo preparar la BIOS de PS2 para ARMSX2." }
                                }
                            }
                            if (coreLib.contains("dolphin", ignoreCase = true)) {
                                _uiState.update { state ->
                                    state.copy(
                                        launchState = state.launchState.copy(
                                            stageLabel = "Preparando archivos del sistema Dolphin…"
                                        )
                                    )
                                }
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        CoreSystemAssetsExtractor.ensureCoreSystemAssets(
                                            app,
                                            coreLib,
                                            effectivePlan.biosDir
                                        )
                                    }
                                }
                            }
                            _uiState.update { it.copy(launchState = LaunchUiState()) }
                            _launchPlayer.tryEmit(effectivePlan)
                        } else {
                            _uiState.update { state ->
                                state.copy(
                                    launchState = LaunchUiState(
                                        active = true,
                                        loading = false,
                                        title = entry.title,
                                        stageLabel = RomPreparationStage.READY.label,
                                        plan = effectivePlan
                                    )
                                )
                            }
                        }
                    }

                    AndroidEngineType.STANDALONE_INTENT -> {
                        // Para Nintendo Switch: si Eden ya está instalado pero aún no pasó por la
                        // auto-configuración de keys + Firmware 22.5.0 + Español, ofrecerla en 1 toque
                        // antes de lanzar el juego y abrir el juego automáticamente al terminar.
                        if (runtime.canonicalId == "switch") {
                            val installedSwitch = StandaloneEmulatorLauncher.detectInstalledEmulator(app, runtime.spec.android)
                            if (installedSwitch != null &&
                                SwitchAutoConfigurator.supportsAutomaticProvisioning(installedSwitch.packageName) &&
                                !isSwitchConfiguredForInstalled(installedSwitch)
                            ) {
                                val savedUri = prefs.getSwitchAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                val hasValidSavedRoot = savedUri != null &&
                                    SwitchAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installedSwitch.packageName) &&
                                    SwitchAutoConfigurator.isRootEmulatorTreeUri(savedUri)
                                val alreadyProvisioned = hasValidSavedRoot &&
                                    SwitchAutoConfigurator.verifyAlreadyProvisioned(app, savedUri!!)
                                if (alreadyProvisioned) {
                                    prefs.saveSwitchAutoConfiguredPackage(installedSwitch.packageName)
                                    prefs.saveSwitchAutoConfiguredVersion(SwitchAutoConfigurator.CONFIG_SCHEMA_VERSION)
                                    _uiState.update { it.copy(switchAutoConfigured = true) }
                                } else if (hasValidSavedRoot) {
                                    val canWriteSaved = runCatching {
                                        val doc = DocumentFile.fromTreeUri(app, savedUri!!)
                                        doc != null && doc.exists() && doc.canWrite()
                                    }.getOrDefault(false)
                                    if (canWriteSaved) {
                                        // Ya teníamos la carpeta raíz autorizada: actualizar Turnip / config.ini
                                        // automáticamente en pocos segundos sin volver a pedir autorización al usuario.
                                        pendingSwitchLaunchPlan = plan
                                        _uiState.update {
                                            it.copy(
                                                launchState = LaunchUiState(),
                                                switchEmulatorInstalled = installedSwitch
                                            )
                                        }
                                        runSwitchAutoProvisioning(savedUri!!, installedSwitch)
                                        return@launch
                                    }
                                    pendingSwitchLaunchPlan = plan
                                    _uiState.update {
                                        it.copy(
                                            launchState = LaunchUiState(),
                                            switchEmulatorInstalled = installedSwitch,
                                            switchAutoSetup = SwitchAutoSetupUiState(
                                                visible = true,
                                                running = false,
                                                emulatorName = installedSwitch.displayName,
                                                packageName = installedSwitch.packageName,
                                                hasPendingGameLaunch = true
                                            )
                                        )
                                    }
                                    return@launch
                                } else {
                                    pendingSwitchLaunchPlan = plan
                                    _uiState.update {
                                        it.copy(
                                            launchState = LaunchUiState(),
                                            switchEmulatorInstalled = installedSwitch,
                                            switchAutoSetup = SwitchAutoSetupUiState(
                                                visible = true,
                                                running = false,
                                                emulatorName = installedSwitch.displayName,
                                                packageName = installedSwitch.packageName,
                                                hasPendingGameLaunch = true
                                            )
                                        )
                                    }
                                    return@launch
                                }
                            } else if (installedSwitch == null) {
                                pendingSwitchLaunchPlan = plan
                                awaitingSwitchInstallReturn = true
                            }
                        } else if (runtime.canonicalId == "wiiu") {
                            val installedWiiU = StandaloneEmulatorLauncher.detectInstalledEmulator(app, runtime.spec.android)
                            if (installedWiiU != null &&
                                WiiUAutoConfigurator.supportsAutomaticProvisioning(installedWiiU.packageName) &&
                                !isWiiUConfiguredForInstalled(installedWiiU)
                            ) {
                                val savedUri = prefs.getWiiUAutoConfigTreeUri()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                val hasValidSavedRoot = savedUri != null &&
                                    WiiUAutoConfigurator.isMatchingEmulatorTreeUri(savedUri, installedWiiU.packageName) &&
                                    WiiUAutoConfigurator.isRootEmulatorTreeUri(savedUri)
                                if (hasValidSavedRoot) {
                                    val canWriteSaved = runCatching {
                                        val doc = DocumentFile.fromTreeUri(app, savedUri!!)
                                        doc != null && doc.exists() && doc.canWrite()
                                    }.getOrDefault(false)
                                    if (canWriteSaved) {
                                        pendingWiiULaunchPlan = plan
                                        _uiState.update {
                                            it.copy(
                                                launchState = LaunchUiState(),
                                                wiiuEmulatorInstalled = installedWiiU
                                            )
                                        }
                                        runWiiUAutoProvisioning(savedUri!!, installedWiiU)
                                        return@launch
                                    }
                                    pendingWiiULaunchPlan = plan
                                    _uiState.update {
                                        it.copy(
                                            launchState = LaunchUiState(),
                                            wiiuEmulatorInstalled = installedWiiU,
                                            wiiuAutoSetup = WiiUAutoSetupUiState(
                                                visible = true,
                                                running = false,
                                                emulatorName = installedWiiU.displayName,
                                                packageName = installedWiiU.packageName,
                                                hasPendingGameLaunch = true
                                            )
                                        )
                                    }
                                    return@launch
                                } else {
                                    pendingWiiULaunchPlan = plan
                                    _uiState.update {
                                        it.copy(
                                            launchState = LaunchUiState(),
                                            wiiuEmulatorInstalled = installedWiiU,
                                            wiiuAutoSetup = WiiUAutoSetupUiState(
                                                visible = true,
                                                running = false,
                                                emulatorName = installedWiiU.displayName,
                                                packageName = installedWiiU.packageName,
                                                hasPendingGameLaunch = true
                                            )
                                        )
                                    }
                                    return@launch
                                }
                            } else if (installedWiiU == null) {
                                pendingWiiULaunchPlan = plan
                                awaitingWiiUInstallReturn = true
                            }
                        }
                        launchStandalonePlanDirect(plan)
                    }

                    else -> {
                        _uiState.update { state ->
                            state.copy(
                                launchState = LaunchUiState(
                                    active = true,
                                    loading = false,
                                    title = entry.title,
                                    stageLabel = RomPreparationStage.READY.label,
                                    plan = plan
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        launchState = LaunchUiState(
                            active = true,
                            loading = false,
                            title = entry.title,
                            error = e.message ?: "No se pudo preparar el ROM para ejecutar."
                        )
                    )
                }
            }
        }
    }

    private suspend fun launchStandalonePlanDirect(plan: RomLaunchPlan) {
        if (plan.runtime?.canonicalId == "wiiu") {
            _launchCemu.emit(plan)
            return
        }
        onStandaloneLaunchResult(plan, StandaloneEmulatorLauncher.launch(app, plan))
    }

    fun onStandaloneLaunchResult(plan: RomLaunchPlan, result: StandaloneLaunchResult) {
        val entry = plan.entry
        when (val res = result) {
            is StandaloneLaunchResult.Launched -> {
                _uiState.update { it.copy(launchState = LaunchUiState()) }
                analytics.track(
                    event = AnalyticsClient.EVENT_FEATURE_USED,
                    consoleId = entry.consoleId,
                    gameName = entry.title,
                    detail = "standalone_launch:${res.appName}"
                )
                _messages.tryEmit("Abriendo en ${res.appName}…")
            }
            is StandaloneLaunchResult.NotInstalled -> {
                _uiState.update { state ->
                    state.copy(
                        launchState = LaunchUiState(
                            active = true,
                            loading = false,
                            title = entry.title,
                            stageLabel = RomPreparationStage.READY.label,
                            plan = plan,
                            standaloneMissingApp = res
                        )
                    )
                }
            }
            is StandaloneLaunchResult.Failed -> {
                _uiState.update { state ->
                    state.copy(
                        launchState = LaunchUiState(
                            active = true,
                            loading = false,
                            title = entry.title,
                            plan = plan,
                            error = res.message
                        )
                    )
                }
            }
        }
    }

    fun forceLaunchPreparedLibretroPlan() {
        val plan = _uiState.value.launchState.plan ?: return
        if (plan.runtime?.spec?.android?.core == "armsx2") {
            _messages.tryEmit("ARMSX2 necesita una BIOS PS2 válida. Descárgala o impórtala y vuelve a intentarlo.")
            return
        }
        _uiState.update { it.copy(launchState = LaunchUiState()) }
        _launchPlayer.tryEmit(plan)
    }

    fun dismissLaunchDialog() {
        _uiState.update { it.copy(launchState = LaunchUiState()) }
    }

    fun showPlayerCrashDialog(title: String, coreName: String, diagnostic: String) {
        _uiState.update {
            it.copy(
                launchState = LaunchUiState(
                    active = true,
                    loading = false,
                    title = title,
                    error = "El core $coreName se cerró inesperadamente. La app principal siguió estable; copia este diagnóstico para corregirlo:",
                    crashDiagnostic = diagnostic
                )
            )
        }
    }

    fun applyControllerMappingJsonFromPlayer(rawJson: String) {
        val decoded = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<ControllerMappingConfig>(rawJson)
        }.getOrNull() ?: return
        prefs.saveControllerMappingConfig(decoded)
        _uiState.update { it.copy(controllerMapping = decoded) }
    }

    fun openBiosManager() {
        refreshBiosSummaries()
        _uiState.update {
            it.copy(
                launchState = LaunchUiState(),
                showBiosDialog = true,
                biosSyncStatus = ""
            )
        }
    }

    fun dismissBiosManager() {
        _uiState.update { it.copy(showBiosDialog = false, biosSyncStatus = "") }
    }

    fun syncAllBiosFromR2() {
        if (_uiState.value.biosSyncBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(biosSyncBusy = true, biosSyncStatus = "Consultando manifiesto de BIOS en R2…")
            }
            try {
                val res = biosRepo.syncAllMissingBios(runtimeRegistry, storageLayout)
                val includeExt = _uiState.value.showExternalEmulators
                val summaries = withContext(Dispatchers.IO) {
                    BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, includeExt)
                }
                if (res.downloadedCount > 0) {
                    analytics.track(
                        event = AnalyticsClient.EVENT_FEATURE_USED,
                        detail = "bios_sync_r2:${res.downloadedCount}"
                    )
                }
                val summaryMsg = buildString {
                    when {
                        res.downloadedCount > 0 -> append("${res.downloadedCount} BIOS descargada(s) y verificada(s)")
                        res.alreadyPresentCount > 0 && res.notPublishedCount == 0 -> append("Todas las BIOS disponibles ya están instaladas")
                        res.alreadyPresentCount > 0 -> append("BIOS disponibles ya instaladas (${res.alreadyPresentCount})")
                        else -> append("No hay BIOS nuevas publicadas aún en R2")
                    }
                    if (res.notPublishedCount > 0) {
                        append(" · ${res.notPublishedCount} aún no publicadas en R2")
                    }
                    if (res.failedMessages.isNotEmpty()) {
                        append(" · ${res.failedMessages.size} con error")
                    }
                }
                _uiState.update {
                    it.copy(
                        biosSummaries = summaries,
                        biosSyncBusy = false,
                        biosSyncStatus = summaryMsg
                    )
                }
                _messages.tryEmit(summaryMsg)
            } catch (e: Exception) {
                val msg = e.message ?: "No se pudo sincronizar BIOS desde R2."
                _uiState.update { it.copy(biosSyncBusy = false, biosSyncStatus = msg) }
                _messages.tryEmit(msg)
            }
        }
    }

    fun downloadSingleBiosFromR2(consoleFolder: String, requirement: BiosRequirement) {
        if (_uiState.value.biosSyncBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(biosSyncBusy = true, biosSyncStatus = "Descargando ${requirement.filename} desde R2…")
            }
            try {
                val res = biosRepo.downloadSingleBios(consoleFolder, requirement.filename, storageLayout)
                val includeExt = _uiState.value.showExternalEmulators
                val summaries = withContext(Dispatchers.IO) {
                    BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, includeExt)
                }
                val msg = "BIOS ${res.file.name} descargada y verificada desde R2."
                _uiState.update {
                    it.copy(biosSummaries = summaries, biosSyncBusy = false, biosSyncStatus = msg)
                }
                _messages.tryEmit(msg)
            } catch (e: Exception) {
                val msg = e.message ?: "No se pudo descargar ${requirement.filename} desde R2."
                _uiState.update { it.copy(biosSyncBusy = false, biosSyncStatus = msg) }
                _messages.tryEmit(msg)
            }
        }
    }

    fun refreshBiosSummaries() {
        viewModelScope.launch(Dispatchers.IO) {
            val summaries = BiosManager.listAllBiosStatuses(
                runtimeRegistry,
                storageLayout,
                includeExternal = prefs.isShowExternalEmulatorsEnabled()
            )
            _uiState.update { it.copy(biosSummaries = summaries) }
        }
    }

    fun requestImportBios(consoleFolder: String, requirement: BiosRequirement) {
        pendingBiosImport = PendingBiosImport(consoleFolder, requirement)
        _pickBiosFile.tryEmit(Unit)
    }

    fun completeImportBios(uri: Uri?) {
        val pending = pendingBiosImport ?: return
        pendingBiosImport = null
        if (uri == null) return

        viewModelScope.launch {
            try {
                val res = BiosManager.importBiosFromUri(
                    context = app,
                    sourceUri = uri,
                    consoleFolder = pending.consoleFolder,
                    targetFilename = pending.requirement.filename,
                    expectedMd5 = pending.requirement.md5,
                    storageLayout = storageLayout
                )
                refreshBiosSummaries()
                analytics.track(
                    event = AnalyticsClient.EVENT_FEATURE_USED,
                    consoleId = pending.consoleFolder,
                    detail = "bios_import"
                )
                val msg = when {
                    pending.requirement.md5.isBlank() -> "BIOS ${res.file.name} importada correctamente."
                    res.md5Matches -> "BIOS ${res.file.name} verificada (MD5 correcto)."
                    else -> "BIOS ${res.file.name} importada, pero su MD5 (${res.md5Actual.take(8)}…) no coincide con el esperado."
                }
                _messages.tryEmit(msg)
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "No se pudo importar el archivo BIOS.")
            }
        }
    }

    fun deleteBiosFile(file: java.io.File) {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = BiosManager.deleteBios(file)
            if (deleted) {
                val summaries = BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, _uiState.value.showExternalEmulators)
                _uiState.update { it.copy(biosSummaries = summaries) }
                _messages.tryEmit("BIOS ${file.name} eliminada.")
            }
        }
    }

    fun showDetails(group: GameGroup) {
        _uiState.update { it.copy(detailGroup = group) }
    }

    fun dismissDetails() {
        _uiState.update { it.copy(detailGroup = null) }
    }

    fun onDownloadGroupClicked(group: GameGroup) {
        val downloadable = group.variants.filter { it.url.isNotBlank() || it.torrentUrl.isNotBlank() }
        if (downloadable.isEmpty()) {
            _messages.tryEmit("Este juego no tiene un enlace de descarga disponible.")
            return
        }
        if (downloadable.size > 1) {
            _uiState.update { it.copy(detailGroup = null, versionPickerGroup = group) }
        } else {
            startDownload(downloadable.first())
        }
    }

    fun dismissVersionPicker() {
        _uiState.update { it.copy(versionPickerGroup = null) }
    }

    fun startDownload(game: GameEntry) {
        if (blockedByTrial(game.consoleId)) return
        _uiState.update { it.copy(versionPickerGroup = null, detailGroup = null) }
        pendingDownloadGame = game
        val lastUri = prefs.getDownloadTreeUri()?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        _pickFolderForDownload.tryEmit(lastUri)
    }

    fun confirmDownloadWithFolder(uri: Uri?) {
        val game = pendingDownloadGame ?: return
        pendingDownloadGame = null
        if (uri == null) {
            _messages.tryEmit("Descarga cancelada.")
            return
        }
        val uriString = uri.toString()
        prefs.saveDownloadTreeUri(uriString)
        _uiState.update { it.copy(downloadFolderDisplay = resolveDownloadFolderLabel(uriString)) }
        val existingCover = artwork.getCachedCoverPath(game)
            ?: _uiState.value.allGroups
                .firstOrNull { g -> g.variants.any { it.id == game.id } }
                ?.coverPath
                ?.takeIf { File(it).exists() }
        runCatching {
            downloadRepo.startNewDownload(game, targetTreeUri = uriString, coverPath = existingCover)
            analytics.track(
                event = AnalyticsClient.EVENT_DOWNLOAD_START,
                consoleId = game.consoleId,
                gameName = game.name,
                detail = if (game.isTorrent) "torrent" else "http"
            )
            _messages.tryEmit("Descargando ${game.name}…")
        }.onFailure { error ->
            _messages.tryEmit(error.message ?: "No se pudo iniciar la descarga.")
        }
    }

    fun pauseDownload(id: String) = downloadRepo.pauseDownload(id)
    fun resumeDownload(id: String) {
        val record = downloads.value.firstOrNull { it.id == id }
        if (record != null && blockedByTrial(record.consoleId)) return
        downloadRepo.resumeDownload(id)
    }
    fun cancelDownload(id: String) = downloadRepo.cancelDownload(id)
    fun clearFinishedDownloads() = downloadRepo.clearFinishedDownloads()

    fun openManualArtworkDialog(group: GameGroup) {
        _uiState.update {
            it.copy(
                manualArtwork = ManualArtworkUiState(
                    game = group.primary,
                    localRomEntryId = localIndex.findForGroup(group)?.id,
                    query = group.primary.name,
                    provider = ArtworkProvider.LIBRETRO,
                    statusMessage = "Pulsa Buscar para intentar Libretro → ScreenScraper → TheGamesDB, o elige un origen directo."
                )
            )
        }
    }

    fun openManualArtworkDialogForLocalRom(entry: LocalRomEntry) {
        val runtime = runtimeRegistry.resolve(entry.consoleId)
        val cleanTitle = entry.title
            .ifBlank { LocalLibraryRepository.titleFromFilename(entry.filename) }
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { entry.title }
        val targetGame = GameEntry(
            id = entry.gameId.ifBlank { entry.id },
            name = cleanTitle,
            file = entry.filename,
            downloadFilename = entry.filename,
            consoleId = entry.consoleId,
            consoleName = runtime?.name ?: entry.consoleId.uppercase(),
            consoleShortName = entry.consoleId.uppercase()
        )
        _uiState.update {
            it.copy(
                manualArtwork = ManualArtworkUiState(
                    game = targetGame,
                    localRomEntryId = entry.id,
                    query = cleanTitle,
                    provider = ArtworkProvider.LIBRETRO,
                    statusMessage = "Pulsa Buscar para intentar Libretro → ScreenScraper → TheGamesDB, o elige un origen directo."
                )
            )
        }
    }

    fun dismissManualArtworkDialog() {
        _uiState.update { it.copy(manualArtwork = ManualArtworkUiState()) }
    }

    fun updateManualArtworkQuery(query: String) {
        _uiState.update { it.copy(manualArtwork = it.manualArtwork.copy(query = query)) }
    }

    fun runManualArtworkSearch(provider: ArtworkProvider = ArtworkProvider.LIBRETRO, refresh: Boolean = false) {
        val game = _uiState.value.manualArtwork.game ?: return
        val query = _uiState.value.manualArtwork.query.trim()
        if (query.isEmpty()) {
            _uiState.update {
                it.copy(manualArtwork = it.manualArtwork.copy(statusMessage = "Escribe un nombre para buscar.", isError = true))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    manualArtwork = it.manualArtwork.copy(
                        loading = true,
                        provider = provider,
                        isError = false,
                        results = emptyList(),
                        statusMessage = "Buscando en ${provider.label}…"
                    )
                )
            }
            try {
                val tgdbKey = prefs.getTheGamesDbApiKey()
                val ssCreds = prefs.getScreenScraperCredentials()
                var response = runCatching {
                    artwork.searchArtwork(game, query, provider, tgdbKey, ssCreds, refresh)
                }.getOrNull()

                if (provider == ArtworkProvider.LIBRETRO && (response == null || response.results.isEmpty())) {
                    if (ssCreds != null) {
                        _uiState.update {
                            it.copy(manualArtwork = it.manualArtwork.copy(statusMessage = "Sin coincidencias en Libretro. Probando ScreenScraper…"))
                        }
                        response = runCatching {
                            artwork.searchArtwork(game, query, ArtworkProvider.SCREENSCRAPER, tgdbKey, ssCreds, refresh)
                        }.getOrNull()
                    }
                    if ((response == null || response.results.isEmpty()) && tgdbKey.isNotBlank()) {
                        _uiState.update {
                            it.copy(manualArtwork = it.manualArtwork.copy(statusMessage = "Probando TheGamesDB…"))
                        }
                        response = artwork.searchArtwork(game, query, ArtworkProvider.THEGAMESDB, tgdbKey, ssCreds, refresh)
                    }
                }

                val finalResp = response ?: artwork.searchArtwork(game, query, provider, tgdbKey, ssCreds, refresh)
                val msg = if (finalResp.results.isEmpty()) {
                    "No se encontraron portadas en ${finalResp.provider.label}."
                } else {
                    val allowance = finalResp.remainingAllowance?.let { " Saldo mensual: $it." } ?: ""
                    "${finalResp.results.size} portadas encontradas en ${finalResp.provider.label}.$allowance"
                }
                _uiState.update {
                    it.copy(
                        manualArtwork = it.manualArtwork.copy(
                            loading = false,
                            provider = finalResp.provider,
                            results = finalResp.results,
                            statusMessage = msg,
                            isError = false
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        manualArtwork = it.manualArtwork.copy(
                            loading = false,
                            statusMessage = e.message ?: "No se pudieron buscar portadas.",
                            isError = true
                        )
                    )
                }
            }
        }
    }

    fun selectManualArtworkCandidate(candidate: ArtworkCandidate) {
        val manualState = _uiState.value.manualArtwork
        val game = manualState.game ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(manualArtwork = it.manualArtwork.copy(saving = true, statusMessage = "Descargando portada…", isError = false))
            }
            try {
                val path = artwork.saveCover(game, candidate)
                manualState.localRomEntryId?.let { localId ->
                    localLibrary.updateEntryCover(localId, path)
                }
                val groupId = _uiState.value.allGroups.firstOrNull { g -> g.variants.any { it.id == game.id } }?.id ?: game.id
                applyUpdatedCover(groupId, path)
                dismissManualArtworkDialog()
                _messages.tryEmit("Portada guardada para ${game.name}.")
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        manualArtwork = it.manualArtwork.copy(
                            saving = false,
                            statusMessage = e.message ?: "No se pudo guardar la portada.",
                            isError = true
                        )
                    )
                }
            }
        }
    }

    fun setDownloadFolderUri(uri: Uri?) {
        prefs.saveDownloadTreeUri(uri?.toString())
        val label = resolveDownloadFolderLabel(uri?.toString())
        _uiState.update { it.copy(downloadFolderDisplay = label) }
        _messages.tryEmit("Carpeta de descargas actualizada.")
    }

    fun saveArchiveAccount(email: String, password: String, onDone: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(settingsBusy = true) }
            val result = runCatching {
                val cleanEmail = email.trim()
                archiveAuth.loginArchiveOrg(cleanEmail, password)
                prefs.saveArchiveCredentials(ArchiveCredentials(cleanEmail, password))
                _uiState.update { it.copy(archiveEmail = cleanEmail, archiveConfigured = true) }
            }
            _uiState.update { it.copy(settingsBusy = false) }
            if (result.isSuccess) _messages.tryEmit("Cuenta de Archive.org conectada y cifrada.")
            onDone(result)
        }
    }

    fun clearArchiveAccount() {
        prefs.saveArchiveCredentials(null)
        archiveAuth.clearSession()
        _uiState.update { it.copy(archiveEmail = "", archiveConfigured = false) }
        _messages.tryEmit("Cuenta de Archive.org desvinculada.")
    }

    fun saveScreenScraperAccount(creds: ScreenScraperCredentials, onDone: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(settingsBusy = true) }
            val result = runCatching {
                val verified = artwork.verifyScreenScraperCredentials(creds)
                prefs.saveScreenScraperCredentials(verified)
                artwork.clearScreenScraperMisses()
                attemptedAutoCoverIds.clear()
                attemptedLocalCoverIds.clear()
                _uiState.update {
                    it.copy(
                        screenScraperDevId = verified.devId,
                        screenScraperUsername = verified.username,
                        screenScraperConfigured = true
                    )
                }
            }
            _uiState.update { it.copy(settingsBusy = false) }
            if (result.isSuccess) _messages.tryEmit("ScreenScraper conectado y cifrado.")
            onDone(result)
        }
    }

    fun clearScreenScraperAccount() {
        prefs.saveScreenScraperCredentials(null)
        viewModelScope.launch { artwork.clearScreenScraperMisses() }
        _uiState.update {
            it.copy(screenScraperDevId = "", screenScraperUsername = "", screenScraperConfigured = false)
        }
        _messages.tryEmit("Credenciales de ScreenScraper eliminadas.")
    }

    fun setAnalyticsEnabled(enabled: Boolean) {
        prefs.saveAnalyticsEnabled(enabled)
        _uiState.update { it.copy(analyticsEnabled = enabled) }
        _messages.tryEmit(
            if (enabled) "Estadísticas anónimas activadas."
            else "Estadísticas anónimas desactivadas."
        )
    }

    fun setShowExternalEmulators(enabled: Boolean) {
        prefs.saveShowExternalEmulatorsEnabled(enabled)
        val filteredLocal = localLibrary.entries.value.filter {
            runtimeRegistry.isSupportedOnAndroid(it.consoleId, includeExternal = enabled)
        }
        localIndex = localLibrary.buildIndex(filteredLocal)
        _uiState.update {
            it.copy(
                showExternalEmulators = enabled,
                localRoms = filteredLocal,
                biosSummaries = BiosManager.listAllBiosStatuses(runtimeRegistry, storageLayout, includeExternal = enabled)
            )
        }
        loadConsoleIndex(force = false)
        _messages.tryEmit(
            if (enabled) "Consolas externas adicionales activadas (PS Vita / Vita3K)."
            else "Ocultando consolas externas adicionales (Nintendo Switch sigue disponible)."
        )
    }

    fun refreshConnectedGamepads() {
        _uiState.update {
            it.copy(
                connectedGamepads = ControllerMappingHelper.listConnectedGamepads(),
                controllerMapping = prefs.getControllerMappingConfig()
            )
        }
    }

    fun openControllerRemap() {
        _uiState.update {
            it.copy(
                connectedGamepads = ControllerMappingHelper.listConnectedGamepads(),
                controllerMapping = prefs.getControllerMappingConfig(),
                showControllerRemap = true,
                capturingGamepadButton = null,
                controllerRemapStatus = ""
            )
        }
    }

    fun dismissControllerRemap() {
        _uiState.update {
            it.copy(
                showControllerRemap = false,
                capturingGamepadButton = null,
                controllerRemapStatus = ""
            )
        }
    }

    fun selectControllerRemapScope(scopeId: String?) {
        _uiState.update {
            it.copy(
                controllerRemapScopeId = scopeId,
                capturingGamepadButton = null,
                controllerRemapStatus = ""
            )
        }
    }

    fun startCapturingGamepadButton(button: RetroButton) {
        _uiState.update {
            it.copy(
                capturingGamepadButton = button,
                controllerRemapStatus = ""
            )
        }
    }

    fun cancelCapturingGamepadButton() {
        _uiState.update {
            it.copy(
                capturingGamepadButton = null,
                controllerRemapStatus = "Captura cancelada."
            )
        }
    }

    fun isCapturingGamepadButton(): Boolean {
        val st = _uiState.value
        return st.showControllerRemap && st.capturingGamepadButton != null
    }

    fun onPhysicalGamepadKeyCaptured(physicalKeyCode: Int) {
        val st = _uiState.value
        val target = st.capturingGamepadButton ?: return
        val updated = st.controllerMapping.rebind(st.controllerRemapScopeId, target, physicalKeyCode)
        prefs.saveControllerMappingConfig(updated)
        val (btnLabel, _) = target.labelForConsole(st.controllerRemapScopeId)
        val keyLabel = ControllerMappingHelper.formatPhysicalKeyLabel(physicalKeyCode)
        analytics.track(
            event = AnalyticsClient.EVENT_FEATURE_USED,
            consoleId = st.controllerRemapScopeId.orEmpty(),
            detail = "gamepad_remap"
        )
        _uiState.update {
            it.copy(
                controllerMapping = updated,
                capturingGamepadButton = null,
                controllerRemapStatus = "$btnLabel → $keyLabel"
            )
        }
    }

    fun unbindGamepadButton(button: RetroButton) {
        val st = _uiState.value
        val updated = st.controllerMapping.unbind(st.controllerRemapScopeId, button)
        prefs.saveControllerMappingConfig(updated)
        val (btnLabel, _) = button.labelForConsole(st.controllerRemapScopeId)
        _uiState.update {
            it.copy(
                controllerMapping = updated,
                capturingGamepadButton = null,
                controllerRemapStatus = "$btnLabel quedó sin asignar."
            )
        }
    }

    fun applyControllerPreset(preset: ControllerPreset) {
        val st = _uiState.value
        val updated = st.controllerMapping.applyPreset(st.controllerRemapScopeId, preset)
        prefs.saveControllerMappingConfig(updated)
        _uiState.update {
            it.copy(
                controllerMapping = updated,
                capturingGamepadButton = null,
                controllerRemapStatus = "Ajuste aplicado: ${preset.label}"
            )
        }
    }

    fun resetCurrentControllerScope() {
        val st = _uiState.value
        val updated = st.controllerMapping.resetScope(st.controllerRemapScopeId)
        prefs.saveControllerMappingConfig(updated)
        _uiState.update {
            it.copy(
                controllerMapping = updated,
                capturingGamepadButton = null,
                controllerRemapStatus = if (st.controllerRemapScopeId == null) {
                    "Perfil Global restablecido a posición original."
                } else {
                    "Consola restablecida para heredar el perfil Global."
                }
            )
        }
    }

    fun resetAllControllerMappings() {
        val updated = ControllerMappingConfig()
        prefs.saveControllerMappingConfig(updated)
        _uiState.update {
            it.copy(
                controllerMapping = updated,
                capturingGamepadButton = null,
                controllerRemapStatus = "Todos los perfiles fueron restablecidos a posición original."
            )
        }
        _messages.tryEmit("Mapeo de mandos restablecido a posición original.")
    }

    fun saveTheGamesDbApiKey(apiKey: String) {
        prefs.saveTheGamesDbApiKey(apiKey)
        _uiState.update { it.copy(theGamesDbConfigured = apiKey.trim().isNotEmpty()) }
        _messages.tryEmit(if (apiKey.trim().isNotEmpty()) "API key de TheGamesDB guardada cifrada." else "API key de TheGamesDB eliminada.")
    }

    private fun computeFilteredGroups(state: MainUiState): List<GameGroup> {
        val term = state.searchQuery.trim().lowercase()
        val f = state.filters
        val matched = state.allGroups.filter { group ->
            val subOk = when (state.subView) {
                LibrarySubView.ALL -> true
                LibrarySubView.MY_GAMES -> localIndex.findForGroup(group) != null
                LibrarySubView.FAVORITES -> group.variants.any { it.id in state.favorites }
                LibrarySubView.RECENT -> group.variants.any { (it.yearInt ?: 0) >= 2021 }
            }
            if (!subOk) return@filter false
            group.variants.any { game ->
                (f.category.isEmpty() || game.category == f.category) &&
                    (f.genre.isEmpty() || game.genre.startsWith(f.genre)) &&
                    (f.language.isEmpty() || f.language in game.languages) &&
                    (f.year.isEmpty() || game.year == f.year) &&
                    (f.players.isEmpty() || game.players == f.players) &&
                    (term.isEmpty() || game.name.lowercase().contains(term))
            }
        }

        return when (state.sortOption) {
            SortOption.FEATURED -> matched
            SortOption.NEWEST -> matched.sortedByDescending { g -> g.variants.mapNotNull { it.yearInt }.maxOrNull() ?: 0 }
            SortOption.OLDEST -> matched.sortedBy { g -> g.variants.mapNotNull { it.yearInt }.minOrNull() ?: Int.MAX_VALUE }
            SortOption.AZ -> matched.sortedBy { it.name.lowercase() }
        }
    }

    companion object {
        private const val PAGE_SIZE = 40
    }
}
