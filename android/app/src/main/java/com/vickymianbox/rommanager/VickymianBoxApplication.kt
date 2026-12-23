package com.vickymianbox.rommanager

import android.app.Application
import android.os.Build
import android.util.Log
import com.vickymianbox.rommanager.analytics.AnalyticsClient
import com.vickymianbox.rommanager.analytics.BugReportClient
import com.vickymianbox.rommanager.artwork.ArtworkRepository
import com.vickymianbox.rommanager.data.CatalogVaultReader
import com.vickymianbox.rommanager.data.SecurePrefsStore
import com.vickymianbox.rommanager.data.VaultKeyMaterial
import com.vickymianbox.rommanager.download.ArchiveAuthClient
import com.vickymianbox.rommanager.download.DownloadRepository
import com.vickymianbox.rommanager.emulator.BiosRepository
import com.vickymianbox.rommanager.emulator.LocalLibraryRepository
import com.vickymianbox.rommanager.emulator.RomExtractor
import com.vickymianbox.rommanager.emulator.SystemRuntimeRegistry
import com.vickymianbox.rommanager.emulator.VickymianStorageLayout
import com.vickymianbox.rommanager.update.UpdateRepository
import java.io.File

class VickymianBoxApplication : Application() {
    data class ReportContext(val console: String, val game: String, val core: String)
    @Volatile
    var reportContext: ReportContext? = null
    lateinit var prefsStore: SecurePrefsStore
        private set
    lateinit var vaultReader: CatalogVaultReader
        private set
    lateinit var artworkRepository: ArtworkRepository
        private set
    lateinit var archiveAuthClient: ArchiveAuthClient
        private set
    lateinit var systemRuntimeRegistry: SystemRuntimeRegistry
        private set
    lateinit var storageLayout: VickymianStorageLayout
        private set
    lateinit var romExtractor: RomExtractor
        private set
    lateinit var localLibraryRepository: LocalLibraryRepository
        private set
    lateinit var downloadRepository: DownloadRepository
        private set
    lateinit var updateRepository: UpdateRepository
        private set
    lateinit var biosRepository: BiosRepository
        private set
    lateinit var analyticsClient: AnalyticsClient
        private set
    lateinit var bugReportClient: BugReportClient
        private set

    private fun isPlayerProcess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName().endsWith(":player")
        } else {
            false
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefsStore = SecurePrefsStore(this)
        analyticsClient = AnalyticsClient(
            appVersion = BuildConfig.VERSION_NAME,
            isEnabledProvider = { prefsStore.isAnalyticsEnabled() },
            deviceManufacturer = Build.MANUFACTURER.orEmpty(),
            deviceModel = Build.MODEL.orEmpty()
        )
        bugReportClient = BugReportClient(
            appVersion = BuildConfig.VERSION_NAME,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            isAnalyticsEnabled = { prefsStore.isAnalyticsEnabled() }
        )

        // El proceso aislado `:player` no carga catálogos, portadas ni libtorrent4j para dejar
        // espacio de memoria limpio a los cores Libretro 3D y evitar que un fallo nativo cierre la app.
        if (isPlayerProcess()) {
            return
        }
        val crashDirectory = File(filesDir, "pending-bug-reports")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val context = reportContext
                bugReportClient.saveUncaughtException(
                    crashDirectory, context?.console.orEmpty(), context?.game.orEmpty(), context?.core.orEmpty(), error
                )
            } catch (reportError: Exception) {
                Log.e("VickymianBox", "No se pudo guardar el diagnóstico del cierre", reportError)
            } finally {
                previousHandler?.uncaughtException(thread, error)
            }
        }
        bugReportClient.retrySavedCrashes(crashDirectory)

        vaultReader = CatalogVaultReader(
            source = CatalogVaultReader.AssetVaultSource(this, "catalogs.vmb"),
            secret = VaultKeyMaterial.getVaultSecret()
        )
        artworkRepository = ArtworkRepository(this)
        archiveAuthClient = ArchiveAuthClient()
        systemRuntimeRegistry = SystemRuntimeRegistry.fromAssets(this)
        storageLayout = VickymianStorageLayout(this, systemRuntimeRegistry.storageConfig).apply {
            ensureBaseDirectories()
        }
        romExtractor = RomExtractor(
            cacheRootDir = storageLayout.romExtractCacheDir,
            persistentExtractRootDir = storageLayout.extractedRomsRootDir
        )
        localLibraryRepository = LocalLibraryRepository(
            context = this,
            runtimeRegistry = systemRuntimeRegistry,
            storageLayout = storageLayout,
            romExtractor = romExtractor
        )
        downloadRepository = DownloadRepository(
            context = this,
            prefsStore = prefsStore,
            archiveAuthClient = archiveAuthClient,
            resolveConsoleFolder = { consoleId ->
                consoleId.takeIf { it.isNotBlank() }?.let { systemRuntimeRegistry.storageFolderFor(it) }
            },
            onDownloadCompleted = { completed ->
                localLibraryRepository.registerDownloadedRom(
                    completed,
                    coverPath = completed.coverPath.takeIf { it.isNotBlank() }
                )
                analyticsClient.track(
                    event = AnalyticsClient.EVENT_DOWNLOAD_COMPLETE,
                    consoleId = completed.consoleId,
                    gameName = completed.name,
                    detail = completed.downloadType.name.lowercase()
                )
            },
            onDownloadFailed = { failed ->
                analyticsClient.track(
                    event = AnalyticsClient.EVENT_DOWNLOAD_FAIL,
                    consoleId = failed.consoleId,
                    gameName = failed.name,
                    detail = failed.downloadType.name.lowercase()
                )
            }
        )
        localLibraryRepository.reconcileCompletedDownloads(downloadRepository.downloads.value)
        updateRepository = UpdateRepository()
        biosRepository = BiosRepository()
        analyticsClient.track(AnalyticsClient.EVENT_APP_OPEN)
    }
}
