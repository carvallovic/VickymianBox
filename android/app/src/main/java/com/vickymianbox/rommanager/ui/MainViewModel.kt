package com.vickymianbox.rommanager.ui

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vickymianbox.rommanager.BuildConfig
import com.vickymianbox.rommanager.VickymianBoxApplication
import com.vickymianbox.rommanager.data.ArchiveCredentials
import com.vickymianbox.rommanager.data.ArtworkCandidate
import com.vickymianbox.rommanager.data.ArtworkProvider
import com.vickymianbox.rommanager.data.ConsoleSummary
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.GameGroup
import com.vickymianbox.rommanager.data.ScreenScraperCredentials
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
import java.util.Collections

enum class AppTab {
    CONSOLES,
    LIBRARY,
    DOWNLOADS,
    SETTINGS
}

enum class LibrarySubView(val label: String) {
    ALL("Todos"),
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
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int = 0,
    val downloadedApkPath: String = "",
    val statusMessage: String = "",
    val isError: Boolean = false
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
    val settingsBusy: Boolean = false,
    val update: UpdateUiState = UpdateUiState()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VickymianBoxApplication
    private val prefs = app.prefsStore
    private val vault = app.vaultReader
    private val artwork = app.artworkRepository
    private val archiveAuth = app.archiveAuthClient
    private val downloadRepo = app.downloadRepository
    private val updateRepo = app.updateRepository

    val downloads: StateFlow<List<DownloadRecord>> = downloadRepo.downloads

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _pickFolderForDownload = MutableSharedFlow<Uri?>(extraBufferCapacity = 2)
    val pickFolderForDownload: SharedFlow<Uri?> = _pickFolderForDownload.asSharedFlow()

    private var pendingDownloadGame: GameEntry? = null

    private val autoCoverSemaphore = Semaphore(4)
    private val attemptedAutoCoverIds = Collections.synchronizedSet(mutableSetOf<String>())
    private var consoleLoadCounter = 0

    init {
        loadSavedSettings()
        loadConsoleIndex()
        checkForAppUpdate(silent = true)
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_uiState.value.update.checking || _uiState.value.update.downloading) return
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
                                "Nueva versión v${res.latestVersion} lista para descargar (verificación SHA-256)."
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

    fun downloadAppUpdate(onReadyToInstall: (String) -> Unit) {
        val currentUpdate = _uiState.value.update
        if (currentUpdate.downloading) return
        if (currentUpdate.downloadedApkPath.isNotBlank() && java.io.File(currentUpdate.downloadedApkPath).exists()) {
            onReadyToInstall(currentUpdate.downloadedApkPath)
            return
        }
        val artifact = currentUpdate.artifact ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    update = it.update.copy(
                        downloading = true,
                        downloadedBytes = 0L,
                        totalBytes = artifact.size,
                        percent = 0,
                        statusMessage = "Descargando v${currentUpdate.latestVersion} y verificando SHA-256…",
                        isError = false
                    )
                )
            }
            try {
                val apkFile = updateRepo.downloadAndVerifyApk(
                    artifact = artifact,
                    version = currentUpdate.latestVersion
                ) { downloaded, total, pct ->
                    _uiState.update { state ->
                        state.copy(
                            update = state.update.copy(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                percent = pct
                            )
                        )
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        update = state.update.copy(
                            downloading = false,
                            percent = 100,
                            downloadedApkPath = apkFile.absolutePath,
                            statusMessage = "APK verificado (SHA-256 OK). Abriendo instalador de Android…",
                            isError = false
                        )
                    )
                }
                onReadyToInstall(apkFile.absolutePath)
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        update = state.update.copy(
                            downloading = false,
                            statusMessage = e.message ?: "No se pudo descargar la actualización.",
                            isError = true
                        )
                    )
                }
            }
        }
    }

    private fun loadSavedSettings() {
        val archiveCreds = prefs.getArchiveCredentials()
        val ssCreds = prefs.getScreenScraperCredentials()
        val tgdbKey = prefs.getTheGamesDbApiKey()
        val favorites = prefs.getFavorites()
        val folderDisplay = resolveDownloadFolderLabel(prefs.getDownloadTreeUri())
        _uiState.update {
            it.copy(
                favorites = favorites,
                archiveEmail = archiveCreds?.email.orEmpty(),
                archiveConfigured = archiveCreds != null,
                screenScraperDevId = ssCreds?.devId.orEmpty(),
                screenScraperUsername = ssCreds?.username.orEmpty(),
                screenScraperConfigured = ssCreds != null,
                theGamesDbConfigured = tgdbKey.isNotBlank(),
                downloadFolderDisplay = folderDisplay
            )
        }
    }

    private fun resolveDownloadFolderLabel(uriString: String?): String {
        if (uriString.isNullOrBlank()) return "Descargas/VickymianBox (predeterminada)"
        return runCatching {
            val doc = DocumentFile.fromTreeUri(app, Uri.parse(uriString))
            doc?.name?.takeIf { it.isNotBlank() }?.let { "Carpeta personalizada: $it" }
        }.getOrNull() ?: "Carpeta personalizada seleccionada"
    }

    fun loadConsoleIndex(force: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(consolesLoading = true, consolesError = "") }
            try {
                val list = vault.readIndex(force = force)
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
        val token = ++consoleLoadCounter
        attemptedAutoCoverIds.clear()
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
                val savedPath = artwork.loadAutoCover(game, prefs.getScreenScraperCredentials()) ?: return@withPermit
                applyUpdatedCover(group.id, savedPath)
            }
        }
    }

    private fun applyUpdatedCover(groupId: String, coverPath: String) {
        _uiState.update { state ->
            val updatedAll = state.allGroups.map { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            val updatedFiltered = state.filteredGroups.map { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            val updatedDetail = state.detailGroup?.let { if (it.id == groupId) it.copy(coverPath = coverPath) else it }
            state.copy(allGroups = updatedAll, filteredGroups = updatedFiltered, detailGroup = updatedDetail)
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
        runCatching {
            downloadRepo.startNewDownload(game, targetTreeUri = uriString)
            _messages.tryEmit("Descargando ${game.name}…")
        }.onFailure { error ->
            _messages.tryEmit(error.message ?: "No se pudo iniciar la descarga.")
        }
    }

    fun pauseDownload(id: String) = downloadRepo.pauseDownload(id)
    fun resumeDownload(id: String) = downloadRepo.resumeDownload(id)
    fun cancelDownload(id: String) = downloadRepo.cancelDownload(id)
    fun clearFinishedDownloads() = downloadRepo.clearFinishedDownloads()

    fun openManualArtworkDialog(group: GameGroup) {
        _uiState.update {
            it.copy(
                manualArtwork = ManualArtworkUiState(
                    game = group.primary,
                    query = group.primary.name,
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
        val game = _uiState.value.manualArtwork.game ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(manualArtwork = it.manualArtwork.copy(saving = true, statusMessage = "Descargando portada…", isError = false))
            }
            try {
                val path = artwork.saveCover(game, candidate)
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
