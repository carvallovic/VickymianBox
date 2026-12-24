package com.vickymianbox.rommanager

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.vickymianbox.rommanager.accounts.AccountsGate
import com.vickymianbox.rommanager.accounts.AccountsGateState
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.emulator.ControllerMappingHelper
import com.vickymianbox.rommanager.emulator.RomLaunchPlan
import com.vickymianbox.rommanager.emulator.StandaloneEmulatorLauncher
import com.vickymianbox.rommanager.player.PlayerActivity
import com.vickymianbox.rommanager.player.PlayerCrashDiagnostics
import com.vickymianbox.rommanager.ui.MainViewModel
import com.vickymianbox.rommanager.ui.VickymianBoxApp
import com.vickymianbox.rommanager.ui.theme.VickymianBoxTheme
import com.vickymianbox.rommanager.update.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity(), InputManager.InputDeviceListener {
    private val viewModel: MainViewModel by viewModels()
    private val accountsGateState: AccountsGateState by viewModels()
    private var inputManager: InputManager? = null
    private var lastCapturedGamepadKey: Int = 0
    private var activePlayerPlan: RomLaunchPlan? = null
    private var activePlayerLaunchMs: Long = 0L
    private val mappingJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val playerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val updatedJson = result.data?.getStringExtra(PlayerActivity.EXTRA_UPDATED_MAPPING_JSON).orEmpty()
            if (updatedJson.isNotBlank()) {
                viewModel.applyControllerMappingJsonFromPlayer(updatedJson)
            }
            val updatedVideoJson = result.data?.getStringExtra(PlayerActivity.EXTRA_UPDATED_VIDEO_SETTINGS_JSON).orEmpty()
            if (updatedVideoJson.isNotBlank()) {
                val app = application as VickymianBoxApplication
                runCatching {
                    val decoded = mappingJson.decodeFromString<com.vickymianbox.rommanager.emulator.PlayerVideoSettings>(updatedVideoJson)
                    app.prefsStore.savePlayerVideoSettings(decoded)
                }
            }
            val cleanExit = result.resultCode == Activity.RESULT_OK &&
                result.data?.getBooleanExtra(PlayerActivity.EXTRA_CLEAN_EXIT, false) == true
            val plan = activePlayerPlan
            val launchMs = activePlayerLaunchMs
            activePlayerPlan = null
            (application as VickymianBoxApplication).reportContext = null
            if (!cleanExit && plan != null) {
                val app = application as VickymianBoxApplication
                val coreLib = plan.runtime?.spec?.android?.coreLibrary.orEmpty()
                lifecycleScope.launch {
                    delay(300L)
                    val report = withContext(Dispatchers.IO) {
                        PlayerCrashDiagnostics.collectCrashReport(
                            context = this@MainActivity,
                            logsDir = app.storageLayout.logsDir,
                            consoleId = plan.entry.consoleId,
                            coreLibrary = coreLib,
                            romName = plan.prepared.romFile.name,
                            launchTimeMs = launchMs
                        )
                    }
                    val reason = report.lineSequence()
                        .firstOrNull { it.startsWith("Motivo salida:") }
                        ?: "Cierre inesperado del proceso del emulador"
                    app.bugReportClient.reportAutomatic(
                        console = plan.entry.consoleId,
                        game = plan.entry.title,
                        core = coreLib,
                        description = "Cierre inesperado del emulador. $reason"
                    )
                    viewModel.showPlayerCrashDialog(
                        title = plan.entry.title,
                        coreName = PlayerActivity.formatCoreDisplayName(coreLib),
                        diagnostic = report
                    )
                }
            }
        }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.setDownloadFolderUri(uri)
        }
    }

    private val localRomsFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.setLocalRomsFolderUri(uri)
        }
    }

    private val biosFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.completeImportBios(uri)
    }

    private val downloadFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        }
        viewModel.confirmDownloadWithFolder(uri)
    }

    private val switchEmulatorFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        }
        viewModel.onSwitchEmulatorFolderPicked(uri)
    }

    private val wiiuEmulatorFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        }
        viewModel.onWiiUEmulatorFolderPicked(uri)
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            accountsGateState.lockForLauncher()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        requestNotificationPermissionIfNeeded()

        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        inputManager?.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))

        setContent {
            VickymianBoxTheme {
                AccountsGate(accountsGateState) { accountsClient, access, signOut ->
                    VickymianBoxApp(
                    viewModel = viewModel,
                    accountsClient = accountsClient,
                    accountAccess = access,
                    onSignOut = signOut,
                    onPickDownloadFolder = { folderPicker.launch(null) },
                    onPickLocalRomsFolder = { localRomsFolderPicker.launch(null) },
                    onPickBiosFile = { biosFilePicker.launch(arrayOf("*/*")) },
                    onPickFolderForDownload = { initialUri -> downloadFolderPicker.launch(initialUri) },
                    onPickSwitchEmulatorFolder = { initialUri -> switchEmulatorFolderPicker.launch(initialUri) },
                    onPickWiiUEmulatorFolder = { initialUri -> wiiuEmulatorFolderPicker.launch(initialUri) },
                    onOpenDownloadFolder = ::openDownloadFolder,
                    onLaunchLibretroPlayer = ::launchLibretroPlayer,
                    onLaunchCemu = ::launchCemu,
                    onDownloadPs2Apk = ::downloadPs2Apk,
                    onOpenExternalUrl = ::openExternalBrowserUrl,
                    onOpenUpdateUrl = ::openUpdateUrlInBrowser
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshConnectedGamepads()
        viewModel.refreshStandaloneEmulators()
    }

    override fun onDestroy() {
        inputManager?.unregisterInputDeviceListener(this)
        super.onDestroy()
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        viewModel.refreshConnectedGamepads()
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        viewModel.refreshConnectedGamepads()
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        viewModel.refreshConnectedGamepads()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.isCapturingGamepadButton()) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    viewModel.cancelCapturingGamepadButton()
                }
                return true
            }
            if (ControllerMappingHelper.isCapturablePhysicalKey(event.keyCode)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    lastCapturedGamepadKey = event.keyCode
                    viewModel.onPhysicalGamepadKeyCaptured(event.keyCode)
                }
                return true
            }
        }
        if (lastCapturedGamepadKey != 0 && event.keyCode == lastCapturedGamepadKey) {
            if (event.action == KeyEvent.ACTION_UP) {
                lastCapturedGamepadKey = 0
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (viewModel.isCapturingGamepadButton() &&
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        ) {
            val l2 = maxOf(
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_BRAKE)
            )
            val r2 = maxOf(
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_GAS)
            )
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val synthesized = when {
                l2 >= 0.6f -> KeyEvent.KEYCODE_BUTTON_L2
                r2 >= 0.6f -> KeyEvent.KEYCODE_BUTTON_R2
                hatY <= -0.6f -> KeyEvent.KEYCODE_DPAD_UP
                hatY >= 0.6f -> KeyEvent.KEYCODE_DPAD_DOWN
                hatX <= -0.6f -> KeyEvent.KEYCODE_DPAD_LEFT
                hatX >= 0.6f -> KeyEvent.KEYCODE_DPAD_RIGHT
                else -> 0
            }
            if (synthesized != 0) {
                viewModel.onPhysicalGamepadKeyCaptured(synthesized)
            }
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun launchLibretroPlayer(plan: RomLaunchPlan) {
        val app = application as VickymianBoxApplication
        val coreLib = plan.runtime?.spec?.android?.coreLibrary.orEmpty()
        if (coreLib.isBlank()) {
            Toast.makeText(this, "Esta consola no tiene un core Libretro asignado.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = PlayerActivity.createIntent(
            context = this,
            romPath = plan.prepared.romFile.absolutePath,
            consoleId = plan.entry.consoleId,
            gameTitle = plan.entry.title,
            coreLibrary = coreLib,
            fallbackCoreLibrary = plan.runtime?.spec?.android?.fallbackCoreLibrary.orEmpty(),
            biosDir = plan.biosDir.absolutePath,
            savesDir = plan.savesDir.absolutePath,
            statesDir = plan.statesDir.absolutePath,
            logsDir = app.storageLayout.logsDir.absolutePath,
            controllerMappingJson = mappingJson.encodeToString(app.prefsStore.getControllerMappingConfig()),
            videoSettingsJson = mappingJson.encodeToString(app.prefsStore.getPlayerVideoSettings())
        )
        activePlayerPlan = plan
        app.reportContext = VickymianBoxApplication.ReportContext(plan.entry.consoleId, plan.entry.title, coreLib)
        activePlayerLaunchMs = System.currentTimeMillis()
        playerLauncher.launch(intent)
    }

    private fun openExternalBrowserUrl(url: String) {
        if (!url.startsWith("https://")) return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { err ->
            Toast.makeText(this, "No se pudo abrir el enlace: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchCemu(plan: RomLaunchPlan) {
        lifecycleScope.launch {
            val result = StandaloneEmulatorLauncher.launch(this@MainActivity, plan)
            viewModel.onStandaloneLaunchResult(plan, result)
        }
    }

    private fun downloadPs2Apk(url: String, appName: String) {
        if (appName !in setOf("NetherSX2", "ARMSX2")) {
            Toast.makeText(this, "Emulador PS2 desconocido: $appName", Toast.LENGTH_LONG).show()
            return
        }
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) {
            Toast.makeText(this, "La dirección de descarga de $appName no es válida.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val request = DownloadManager.Request(uri)
                .setTitle(appName)
                .setDescription("Toca la descarga terminada para instalar")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(
                    this, Environment.DIRECTORY_DOWNLOADS, "$appName-${System.currentTimeMillis()}.apk"
                )
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        }.onSuccess {
            Toast.makeText(this, "Descargando $appName. Al finalizar, toca la notificación para instalar.", Toast.LENGTH_LONG).show()
        }.onFailure { err ->
            Toast.makeText(this, "No se pudo iniciar la descarga de $appName: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openUpdateUrlInBrowser(url: String) {
        val app = application as VickymianBoxApplication
        val result = runCatching {
            UpdateRepository.validateTrustedHttpsUrl(url, app.updateRepository.trustedHost())
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(browserIntent)
        }
        result.onFailure { err ->
            Toast.makeText(
                this,
                "No se pudo abrir la descarga en el navegador: ${err.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openDownloadFolder(record: DownloadRecord) {
        val app = application as VickymianBoxApplication
        val savedTreeUri = record.targetTreeUri.ifBlank { app.prefsStore.getDownloadTreeUri().orEmpty() }

        val candidateIntents = buildList {
            // 1. Si el usuario eligió una carpeta SAF personalizada, abrir exactamente ese árbol
            if (!savedTreeUri.isNullOrBlank()) {
                val treeUri = Uri.parse(savedTreeUri)
                val docUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri)
                    )
                }.getOrDefault(treeUri)
                add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }

            // 2. Carpeta predeterminada Descargas/VickymianBox en DocumentsUI / gestor de archivos
            val defaultFolderUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download/VickymianBox"
            )
            add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(defaultFolderUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })

            // 3. Fallback universal: abrir la app de Descargas del sistema
            add(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }

        for (intent in candidateIntents) {
            val launched = runCatching {
                startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }

        val location = record.destinationDisplay.ifBlank { "Descargas/VickymianBox" }
        Toast.makeText(this, "Guardado en: $location", Toast.LENGTH_LONG).show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
