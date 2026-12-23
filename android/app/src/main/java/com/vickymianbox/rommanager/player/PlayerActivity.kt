package com.vickymianbox.rommanager.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.system.Os
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.ViewportAlignment
import com.vickymianbox.rommanager.VickymianBoxApplication
import com.vickymianbox.rommanager.analytics.AnalyticsClient
import com.vickymianbox.rommanager.emulator.AspectRatioOption
import com.vickymianbox.rommanager.emulator.ConnectedGamepadInfo
import com.vickymianbox.rommanager.emulator.ConsoleRemapScope
import com.vickymianbox.rommanager.emulator.ControllerMappingConfig
import com.vickymianbox.rommanager.emulator.ControllerMappingHelper
import com.vickymianbox.rommanager.emulator.ControllerPreset
import com.vickymianbox.rommanager.emulator.CoreResolutionProfile
import com.vickymianbox.rommanager.emulator.CoreResolutionRegistry
import com.vickymianbox.rommanager.emulator.CoreSystemAssetsExtractor
import com.vickymianbox.rommanager.emulator.FpsMeter
import com.vickymianbox.rommanager.emulator.GamepadLayoutFactory
import com.vickymianbox.rommanager.emulator.GamepadLayoutProfile
import com.vickymianbox.rommanager.emulator.PlayerVideoSettings
import com.vickymianbox.rommanager.emulator.ResolutionPreset
import com.vickymianbox.rommanager.emulator.RetroButton
import com.vickymianbox.rommanager.emulator.SaveStateManager
import com.vickymianbox.rommanager.emulator.SaveStateSlotInfo
import com.vickymianbox.rommanager.emulator.normalizeConsoleScope
import com.vickymianbox.rommanager.ui.ControllerRemapOverlay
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
import com.vickymianbox.rommanager.ui.theme.VickymianBoxTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.hypot

enum class VideoFilterOption(val label: String) {
    SHARP("Nítido"),
    DEFAULT("Suave"),
    CRT("CRT"),
    LCD("LCD")
}

enum class EmulationSpeed(val multiplier: Int, val label: String) {
    X1(1, "1x"),
    X2(2, "2x"),
    X3(3, "3x"),
    X4(4, "4x"),
    X8(8, "8x");

    fun next(): EmulationSpeed {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

enum class NdsScreenLayout(val label: String, val coreValue: String) {
    TOP_BOTTOM("Arriba/Abajo", "Top/Bottom"),
    LEFT_RIGHT("Lado a lado", "Left/Right"),
    HYBRID_TOP("Híbrido", "Hybrid Top"),
    BOTTOM_ONLY("Solo táctil", "Bottom Only");

    companion object {
        fun fromPreference(value: String): NdsScreenLayout =
            entries.firstOrNull { it.name == value } ?: TOP_BOTTOM
    }
}

enum class CitraScreenLayout(val label: String, val coreValue: String) {
    TOP_BOTTOM("Arriba/Abajo", "Default Top-Bottom Screen"),
    SIDE_BY_SIDE("Lado a lado", "Side by Side"),
    HYBRID("Híbrido", "Large Screen, Small Screen"),
    SINGLE("Solo 1", "Single Screen Only");

    companion object {
        fun fromPreference(value: String): CitraScreenLayout =
            entries.firstOrNull { it.name == value } ?: TOP_BOTTOM
    }
}

enum class WiiControllerMode(val label: String, val deviceId: Int) {
    NUNCHUK("Nunchuk", (3 shl 8) or 1),      // RETRO_DEVICE_WIIMOTE_NC = 769
    SIDEWAYS("Horizontal", (2 shl 8) or 1),  // RETRO_DEVICE_WIIMOTE_SW = 513
    CLASSIC("Classic", (4 shl 8) or 1),      // RETRO_DEVICE_WIIMOTE_CC = 1025
    GAMECUBE("GameCube", (6 shl 8) or 1)     // RETRO_DEVICE_GC_ON_WII = 1537
}

class PlayerActivity : ComponentActivity(), InputManager.InputDeviceListener {
    private var retroView: GLRetroView? = null
    private lateinit var saveManager: SaveStateManager
    private lateinit var layoutProfile: GamepadLayoutProfile
    private var sessionLogFile: File? = null
    private var inputManager: InputManager? = null

    private var consoleId: String = ""
    private var gameTitle: String = ""
    private var coreLibrary: String = ""
    private var fallbackCoreLibrary: String = ""
    private var romPath: String = ""
    private var biosDirPath: String = ""
    private var savesDirPath: String = ""
    private var statesDirPath: String = ""
    private var logsDirPath: String = ""

    private var menuOpen by mutableStateOf(false)
    private var emulationSpeed by mutableStateOf(EmulationSpeed.X1)
    private var audioEnabled by mutableStateOf(true)
    private var hapticsEnabled by mutableStateOf(true)
    private var videoFilter by mutableStateOf(VideoFilterOption.SHARP)
    private var ndsScreenLayout by mutableStateOf(NdsScreenLayout.TOP_BOTTOM)
    private var citraScreenLayout by mutableStateOf(CitraScreenLayout.TOP_BOTTOM)
    private var wiiControllerMode by mutableStateOf(WiiControllerMode.NUNCHUK)
    private var physicalGamepadDetected by mutableStateOf(false)
    private var connectedGamepads by mutableStateOf<List<ConnectedGamepadInfo>>(emptyList())
    private var controllerMapping by mutableStateOf(ControllerMappingConfig())
    private var controllerMappingModified = false
    private val mappingJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var remapPanelOpen by mutableStateOf(false)
    private var remapScopeId by mutableStateOf<String?>(null)
    private var capturingButton by mutableStateOf<RetroButton?>(null)
    private var remapStatusBanner by mutableStateOf("")
    private var lastCapturedPhysicalKey: Int = 0
    private val digitalTriggerSeenByPort = mutableSetOf<Pair<Int, Int>>()
    private val analogTriggerStateByPort = mutableMapOf<Pair<Int, Int>, Boolean>()
    private val hatDirectionStateByPort = mutableMapOf<Pair<Int, Int>, Boolean>()
    private var showTouchControls by mutableStateOf(true)
    private var analogAsDpadEnabled by mutableStateOf(true)
    private var videoSettings by mutableStateOf(PlayerVideoSettings())
    private var videoSettingsModified = false
    private var fpsMonitorEnabled by mutableStateOf(false)
    private var currentFps by mutableFloatStateOf(0f)
    private val fpsMeter = FpsMeter()
    private var resolutionProfile: CoreResolutionProfile? = null
    private var selectedResolutionPreset by mutableStateOf<ResolutionPreset?>(null)
    private var selectedAspectRatio by mutableStateOf(AspectRatioOption.ORIGINAL)
    private var appliedStartupResolutionId: String = ""
    private var resolutionRestartPending by mutableStateOf(false)
    private var framesRenderedCount: Int = 0
    private var hasFirstFrame by mutableStateOf(false)
    private var firstFrameLogged = false
    private var sessionStartedAtMs = 0L
    private var playEndTracked = false
    private var fatalError by mutableStateOf("")
    private var fatalErrorReported = false
    private var statusToast by mutableStateOf("")
    private var activeSystemToast: Toast? = null
    private var saveSlots by mutableStateOf<List<SaveStateSlotInfo>>(emptyList())
    private var slotRefreshVersion by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveMode()

        romPath = intent.getStringExtra(EXTRA_ROM_PATH).orEmpty()
        consoleId = intent.getStringExtra(EXTRA_CONSOLE_ID).orEmpty().ifBlank { "snes" }
        gameTitle = intent.getStringExtra(EXTRA_GAME_TITLE).orEmpty().ifBlank { File(romPath).name }
        coreLibrary = intent.getStringExtra(EXTRA_CORE_LIBRARY).orEmpty()
        fallbackCoreLibrary = intent.getStringExtra(EXTRA_FALLBACK_CORE_LIBRARY).orEmpty()
        biosDirPath = intent.getStringExtra(EXTRA_BIOS_DIR).orEmpty().ifBlank { File(filesDir, "bios/$consoleId").absolutePath }
        savesDirPath = intent.getStringExtra(EXTRA_SAVES_DIR).orEmpty().ifBlank { File(filesDir, "saves/$consoleId").absolutePath }
        statesDirPath = intent.getStringExtra(EXTRA_STATES_DIR).orEmpty().ifBlank { File(filesDir, "states/$consoleId").absolutePath }
        logsDirPath = intent.getStringExtra(EXTRA_LOGS_DIR).orEmpty().ifBlank { File(filesDir, "logs").absolutePath }

        val logsDirFile = File(logsDirPath)
        PlayerCrashDiagnostics.resetSessionLogs(logsDirFile)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            PlayerCrashDiagnostics.writeUncaughtException(logsDirFile, throwable)
            PlayerCrashDiagnostics.appendMilestone(logsDirFile, "UNCAUGHT_JVM: ${throwable.javaClass.simpleName}: ${throwable.message}")
            previousHandler?.uncaughtException(thread, throwable)
        }

        layoutProfile = GamepadLayoutFactory.forConsole(consoleId)
        analogAsDpadEnabled = !layoutProfile.showAnalogStick
        val saveSubdir = if (coreLibrary.contains("armsx2", ignoreCase = true)) "armsx2-libretro" else ""
        saveManager = SaveStateManager(
            savesDir = File(savesDirPath, saveSubdir),
            statesDir = File(statesDirPath, saveSubdir),
            logsDir = logsDirFile,
            romFilename = File(romPath).name.ifBlank { gameTitle }
        )
        sessionLogFile = saveManager.createSessionLogFile(consoleId)
        saveSlots = saveManager.listSlots()

        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        refreshConnectedGamepads(notifyChange = false)
        val passedMappingJson = intent.getStringExtra(EXTRA_CONTROLLER_MAPPING_JSON).orEmpty()
        controllerMapping = if (passedMappingJson.isNotBlank()) {
            runCatching { mappingJson.decodeFromString<ControllerMappingConfig>(passedMappingJson) }
                .getOrElse { prefsStore()?.getControllerMappingConfig() ?: ControllerMappingConfig() }
        } else {
            prefsStore()?.getControllerMappingConfig() ?: ControllerMappingConfig()
        }
        remapScopeId = normalizeConsoleScope(consoleId)
        inputManager?.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))

        val passedVideoJson = intent.getStringExtra(EXTRA_VIDEO_SETTINGS_JSON).orEmpty()
        videoSettings = if (passedVideoJson.isNotBlank()) {
            runCatching { mappingJson.decodeFromString<PlayerVideoSettings>(passedVideoJson) }
                .getOrElse { prefsStore()?.getPlayerVideoSettings() ?: PlayerVideoSettings() }
        } else {
            prefsStore()?.getPlayerVideoSettings() ?: PlayerVideoSettings()
        }
        fpsMonitorEnabled = videoSettings.fpsMonitorEnabled
        ndsScreenLayout = NdsScreenLayout.fromPreference(videoSettings.ndsScreenLayout)
        citraScreenLayout = CitraScreenLayout.fromPreference(videoSettings.citraScreenLayout)
        resolutionProfile = CoreResolutionRegistry.profileForCore(coreLibrary)
        selectedResolutionPreset = resolutionProfile?.resolvePreset(videoSettings.resolutionPresetIdFor(consoleId))
        selectedAspectRatio = videoSettings.aspectRatioFor(consoleId)
        appliedStartupResolutionId = selectedResolutionPreset?.id.orEmpty()

        logSession(
            "Starting session: console=$consoleId title='$gameTitle' core=$coreLibrary " +
                "res=${selectedResolutionPreset?.id ?: "n/a"} fpsHud=$fpsMonitorEnabled rom=$romPath"
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    fatalError.isNotEmpty() -> finishCleanly()
                    capturingButton != null -> capturingButton = null
                    remapPanelOpen -> remapPanelOpen = false
                    else -> updateMenuState(!menuOpen)
                }
            }
        })

        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val romFile = File(romPath)
        val coreFile = File(applicationInfo.nativeLibraryDir, coreLibrary)
        if (!romFile.exists() || !romFile.isFile) {
            fatalError = "El archivo ROM no existe o no es accesible:\n$romPath"
            reportFatalError("El archivo ROM no existe o no es accesible.")
            logSession("ERROR: ROM not found at $romPath")
        } else if (coreLibrary.isBlank() || !coreFile.exists()) {
            fatalError = "No se encontró el core nativo '$coreLibrary' en este APK (${applicationInfo.nativeLibraryDir}).\nEjecuta 'npm run fetch:cores' y recompila la APK."
            reportFatalError("No se encontró el core nativo en la APK.")
            logSession("ERROR: Core library not found: ${coreFile.absolutePath}")
        } else {
            val existingSrm = saveManager.readSrmBytes()
            if (existingSrm != null) {
                logSession("Loaded SRAM (${existingSrm.size} bytes) from ${saveManager.srmFile().absolutePath}")
            }

            val biosDir = File(biosDirPath).apply { mkdirs() }
            val resolvedSystemDir = if (coreLibrary.contains("armsx2", ignoreCase = true)) {
                CoreSystemAssetsExtractor.armsx2SystemDir(biosDir)
            } else {
                biosDir
            }
            var preferredBiosFilename = ""
            if (coreLibrary.contains("play", ignoreCase = true)) {
                // Play! lee getenv("EXTERNAL_STORAGE") en retro_init() para crear "Play Data Files".
                // En Android 10+ /storage/emulated/0 no es escribible (Scoped Storage) y lanza std::filesystem_error.
                val playHome = File(saveManager.savesDir, "play_home").apply { mkdirs() }
                File(playHome, "Play Data Files").mkdirs()
                runCatching {
                    Os.setenv("EXTERNAL_STORAGE", playHome.absolutePath, true)
                    Os.setenv("HOME", playHome.absolutePath, true)
                }.onSuccess {
                    logSession("Configured Play! EXTERNAL_STORAGE=${playHome.absolutePath}")
                }.onFailure { err ->
                    logSession("WARN: Could not override EXTERNAL_STORAGE for Play!: ${err.message}")
                }
            } else if (coreLibrary.contains("pcsx2", ignoreCase = true)) {
                runCatching {
                    val selected = CoreSystemAssetsExtractor.syncPcsx2Bios(resolvedSystemDir).orEmpty()
                    preferredBiosFilename = selected
                    logSession("Synced LRPS2 (PS2) BIOS into ${File(resolvedSystemDir, "pcsx2/bios").absolutePath} (selected='$selected')")
                }.onFailure { err ->
                    logSession("WARN: LRPS2 BIOS sync failed: ${err.message}")
                }
            } else if (coreLibrary.contains("citra", ignoreCase = true)) {
                runCatching {
                    val synced = CoreSystemAssetsExtractor.syncCitraSysData(resolvedSystemDir, saveManager.savesDir)
                    logSession("Synced Citra sysdata files ($synced updated) into ${File(saveManager.savesDir, "Citra/sysdata").absolutePath}")
                }.onFailure { err ->
                    logSession("WARN: Citra sysdata sync failed: ${err.message}")
                }
            } else if (coreLibrary.contains("flycast", ignoreCase = true)) {
                runCatching {
                    val synced = CoreSystemAssetsExtractor.syncFlycastBios(resolvedSystemDir)
                    if (synced > 0) {
                        logSession("Synced Flycast BIOS files ($synced updated) into ${File(resolvedSystemDir, "dc").absolutePath}")
                    }
                }.onFailure { err ->
                    logSession("WARN: Flycast BIOS sync failed: ${err.message}")
                }
            } else if (coreLibrary.contains("dolphin", ignoreCase = true)) {
                runCatching {
                    if (CoreSystemAssetsExtractor.ensureCoreSystemAssets(this, coreLibrary, resolvedSystemDir)) {
                        logSession("Extracted Dolphin Sys assets into ${resolvedSystemDir.absolutePath}")
                    }
                }.onFailure { err ->
                    logSession("WARN: Dolphin Sys extraction failed: ${err.message}")
                }
            }

            val data = GLRetroViewData(this).apply {
                coreFilePath = coreFile.absolutePath
                gameFilePath = romFile.absolutePath
                systemDirectory = resolvedSystemDir.absolutePath
                savesDirectory = saveManager.savesDir.absolutePath
                saveRAMState = existingSrm
                variables = defaultCoreVariables(coreLibrary, preferredBiosFilename, selectedResolutionPreset, videoSettings)
                shader = ShaderConfig.Sharp
                aspectRatioOverride = if (CoreResolutionRegistry.supportsAspectRatio(coreLibrary)) selectedAspectRatio.nativeRatio else 0f
                viewportAlignment = ViewportAlignment.CENTER
                // Cores 3D pesados (PS2, GameCube/Wii, Dreamcast, 3DS) entregan audio en ráfagas: el stream
                // de baja latencia (~66 ms) se vacía y produce crepitaciones; usar búfer amplio estable.
                preferLowLatencyAudio = !usesLargeAudioBuffer(coreLibrary)
                rumbleEventsEnabled = true
            }

            logSession("Creating GLRetroView (core=${coreFile.name}, rom=${romFile.name}, size=${romFile.length()})")
            val view = GLRetroView(this, data).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
                setOnTouchListener { _, ev ->
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        LibretroDroid.onTouchEvent(-10f, 10f)
                    }
                    false
                }
            }
            retroView = view
            lifecycle.addObserver(view)
            root.addView(view)
            logSession("GLRetroView attached to root")

            lifecycleScope.launch {
                view.getGLRetroEvents().collect { event ->
                    when (event) {
                        GLRetroView.GLRetroEvents.SurfaceCreated -> {
                            logSession("GLRetroView surface created")
                            // Dolphin (GameCube/Wii), LRPS2 (PS2) y Flycast (Dreamcast/NAOMI) requieren
                            // conectar explícitamente el dispositivo tras cargar el juego.
                            // En Flycast Libretro, los 4 puertos Maple arrancan en MDT_None y
                            // retro_set_controller_port_device solo refresca descriptores/VMU al inicializar los 4 puertos.
                            if (coreLibrary.contains("flycast", ignoreCase = true)) {
                                runCatching {
                                    view.setControllerType(0, 1) // Port A: RETRO_DEVICE_JOYPAD (MDT_SegaController)
                                    view.setControllerType(1, 1) // Port B: RETRO_DEVICE_JOYPAD (MDT_SegaController)
                                    view.setControllerType(2, 0) // Port C: NONE
                                    view.setControllerType(3, 0) // Port D: NONE
                                    logSession("Configured Flycast Maple ports [1, 1, 0, 0] for $consoleId")
                                }.onFailure { err ->
                                    logSession("WARN: Flycast setControllerType failed: ${err.message}")
                                }
                            } else if (coreLibrary.contains("dolphin", ignoreCase = true) ||
                                coreLibrary.contains("armsx2", ignoreCase = true) ||
                                coreLibrary.contains("pcsx2", ignoreCase = true)
                            ) {
                                val targetDeviceId = if (consoleId.equals("wii", ignoreCase = true)) {
                                    wiiControllerMode.deviceId
                                } else {
                                    1 // RETRO_DEVICE_JOYPAD
                                }
                                runCatching {
                                    view.setControllerType(0, targetDeviceId)
                                    logSession("Configured port 0 controller type = $targetDeviceId for $coreLibrary ($consoleId)")
                                }.onFailure { err ->
                                    logSession("WARN: setControllerType failed: ${err.message}")
                                }
                            }
                        }
                        GLRetroView.GLRetroEvents.FrameRendered -> {
                            framesRenderedCount++
                            if (!hasFirstFrame) {
                                hasFirstFrame = true
                            }
                            if (fpsMonitorEnabled && !menuOpen) {
                                val sampledFps = fpsMeter.onFrame(SystemClock.elapsedRealtimeNanos())
                                if (sampledFps != null) {
                                    currentFps = sampledFps
                                }
                            }
                            if (!firstFrameLogged) {
                                firstFrameLogged = true
                                sessionStartedAtMs = System.currentTimeMillis()
                                logSession("FIRST_FRAME_RENDERED core=$coreLibrary rom=${romFile.name}")
                                Log.i(TAG, "FIRST_FRAME_RENDERED console=$consoleId core=$coreLibrary rom=${romFile.name}")
                                analyticsClient()?.track(
                                    event = AnalyticsClient.EVENT_GAME_PLAY_START,
                                    consoleId = consoleId,
                                    gameName = gameTitle,
                                    core = formatCoreDisplayName(coreLibrary)
                                )
                            }
                        }
                    }
                }
            }

            lifecycleScope.launch {
                view.getGLRetroErrors().collect { code ->
                    val desc = describeRetroError(code)
                    fatalError = desc
                    reportFatalError("Error Libretro $code: $desc")
                    logSession("RETRO_ERROR code=$code message=$desc")
                    Log.e(TAG, "LibretroDroid error $code: $desc")
                }
            }
        }

        val overlay = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                VickymianBoxTheme {
                    val hasFallbackCore = fallbackCoreLibrary.isNotBlank() &&
                        fallbackCoreLibrary != coreLibrary &&
                        File(applicationInfo.nativeLibraryDir, fallbackCoreLibrary).exists()
                    PlayerOverlay(
                        gameTitle = gameTitle,
                        consoleId = consoleId,
                        activeCoreName = formatCoreDisplayName(coreLibrary),
                        fallbackCoreName = if (hasFallbackCore) formatCoreDisplayName(fallbackCoreLibrary) else "",
                        profile = layoutProfile,
                        showTouchControls = showTouchControls,
                        analogAsDpadEnabled = analogAsDpadEnabled,
                        physicalGamepadConnected = physicalGamepadDetected,
                        connectedGamepads = connectedGamepads,
                        controllerMapping = controllerMapping,
                        remapPanelOpen = remapPanelOpen,
                        remapScopeId = remapScopeId,
                        capturingButton = capturingButton,
                        remapStatusBanner = remapStatusBanner,
                        menuOpen = menuOpen,
                        emulationSpeed = emulationSpeed,
                        audioEnabled = audioEnabled,
                        hapticsEnabled = hapticsEnabled,
                        fpsMonitorEnabled = fpsMonitorEnabled,
                        currentFps = currentFps,
                        videoFilter = videoFilter,
                        resolutionProfile = resolutionProfile,
                        selectedResolutionPreset = selectedResolutionPreset,
                        selectedAspectRatio = selectedAspectRatio,
                        showAspectRatioOption = CoreResolutionRegistry.supportsAspectRatio(coreLibrary),
                        resolutionRestartPending = resolutionRestartPending,
                        showNdsLayoutOption = coreLibrary.contains("melonds", ignoreCase = true),
                        ndsScreenLayout = ndsScreenLayout,
                        showCitraLayoutOption = coreLibrary.contains("citra", ignoreCase = true),
                        citraScreenLayout = citraScreenLayout,
                        showWiiControllerOption = consoleId.equals("wii", ignoreCase = true) &&
                            coreLibrary.contains("dolphin", ignoreCase = true),
                        wiiControllerMode = wiiControllerMode,
                        hasFirstFrame = hasFirstFrame,
                        fatalError = fatalError,
                        statusBanner = statusToast,
                        slots = saveSlots,
                        slotRefreshVersion = slotRefreshVersion,
                        onOpenMenu = { updateMenuState(true) },
                        onCloseMenu = { updateMenuState(false) },
                        onOpenRemapPanel = {
                            remapScopeId = normalizeConsoleScope(consoleId)
                            capturingButton = null
                            remapStatusBanner = ""
                            remapPanelOpen = true
                        },
                        onCloseRemapPanel = {
                            capturingButton = null
                            remapPanelOpen = false
                        },
                        onSelectRemapScope = { scope ->
                            capturingButton = null
                            remapStatusBanner = ""
                            remapScopeId = scope
                        },
                        onStartCaptureButton = { btn ->
                            capturingButton = btn
                            remapStatusBanner = ""
                        },
                        onCancelCaptureButton = { capturingButton = null },
                        onUnbindButton = ::unbindControllerButton,
                        onApplyPreset = ::applyControllerPreset,
                        onResetRemapScope = ::resetControllerScope,
                        onCycleSpeed = ::cycleEmulationSpeed,
                        onSelectSpeed = ::selectEmulationSpeed,
                        onToggleAudio = ::toggleAudio,
                        onToggleHaptics = { hapticsEnabled = !hapticsEnabled },
                        onToggleFpsMonitor = ::toggleFpsMonitor,
                        onSelectVideoFilter = ::selectVideoFilter,
                        onSelectResolutionPreset = ::selectResolutionPreset,
                        onSelectAspectRatio = ::selectAspectRatio,
                        onApplyResolutionRestart = ::relaunchWithUpdatedResolution,
                        onSelectNdsScreenLayout = ::selectNdsScreenLayout,
                        onSelectCitraScreenLayout = ::selectCitraScreenLayout,
                        onSelectWiiControllerMode = ::selectWiiControllerMode,
                        onToggleTouchControls = { showTouchControls = !showTouchControls },
                        onToggleAnalogAsDpad = {
                            analogAsDpadEnabled = !analogAsDpadEnabled
                            releaseSynthesizedDpad(retroView)
                            showToast(
                                if (analogAsDpadEnabled) "Análogos como cruceta activados"
                                else "Análogos como cruceta desactivados"
                            )
                        },
                        onSwitchCore = ::switchToFallbackCore,
                        onViewportChange = { rect ->
                            if (framesRenderedCount > 0) {
                                retroView?.viewport = rect
                            }
                        },
                        onResetGame = ::resetGame,
                        onSaveSlot = ::saveStateSlot,
                        onLoadSlot = ::loadStateSlot,
                        onExitGame = ::saveSrmAndExit,
                        onKeyEvent = { action, keyCode ->
                            retroView?.sendKeyEvent(action, keyCode, port = 0)
                        },
                        onAnalogEvent = { x, y ->
                            retroView?.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y, port = 0)
                        }
                    )
                }
            }
        }
        root.addView(overlay)
        setContentView(root)
    }

    override fun onPause() {
        flushSrmAsync()
        super.onPause()
    }

    override fun onDestroy() {
        trackPlayEndIfNeeded()
        inputManager?.unregisterInputDeviceListener(this)
        super.onDestroy()
        // Lanzar el nuevo core únicamente DESPUÉS de que super.onDestroy() haya ejecutado LibretroDroid.destroy()
        val relaunch = pendingCoreSwitchIntent
        if (relaunch != null && isFinishing) {
            pendingCoreSwitchIntent = null
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching {
                    applicationContext.startActivity(
                        relaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }, 120L)
        }
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        refreshConnectedGamepads(notifyChange = true)
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        refreshConnectedGamepads(notifyChange = true)
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        refreshConnectedGamepads(notifyChange = true)
    }

    private fun refreshConnectedGamepads(notifyChange: Boolean) {
        val wasConnected = physicalGamepadDetected
        val list = ControllerMappingHelper.listConnectedGamepads()
        val nowConnected = list.isNotEmpty()
        connectedGamepads = list
        physicalGamepadDetected = nowConnected

        if (!notifyChange) {
            // Al iniciar: si hay mando físico conectado, ocultar controles táctiles automáticamente;
            // si no hay mando físico, dejar los botones táctiles visibles por defecto.
            showTouchControls = !nowConnected
        } else if (nowConnected && !wasConnected) {
            showTouchControls = false
            showToast("Mando físico conectado: controles táctiles ocultos")
        } else if (!nowConnected && wasConnected) {
            showTouchControls = true
            showToast("Mando físico desconectado: controles táctiles visibles")
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 1. Modo captura interactiva en el panel de remapeo dentro del menú
        val targetCapture = capturingButton
        if (remapPanelOpen && targetCapture != null) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    capturingButton = null
                    remapStatusBanner = "Captura cancelada."
                }
                return true
            }
            if (ControllerMappingHelper.isCapturablePhysicalKey(event.keyCode)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    lastCapturedPhysicalKey = event.keyCode
                    applyCapturedPhysicalKey(targetCapture, event.keyCode)
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // Evitar que el ACTION_UP inmediato tras capturar dispare un clic en la UI
        if (remapPanelOpen && lastCapturedPhysicalKey != 0 && event.keyCode == lastCapturedPhysicalKey) {
            if (event.action == KeyEvent.ACTION_UP) {
                lastCapturedPhysicalKey = 0
            }
            return true
        }

        val view = retroView
        if (view != null && fatalError.isEmpty()) {
            val resolved = controllerMapping.resolvePhysicalKey(consoleId, event.keyCode)

            // Permitir abrir/cerrar menú con el botón asignado a MENU incluso cuando está abierto
            if (resolved == RetroButton.MENU && !remapPanelOpen) {
                if (event.action == KeyEvent.ACTION_UP) updateMenuState(!menuOpen)
                return true
            }

            if (!menuOpen && resolved != null) {
                val port = resolvePlayerPort(event.device)
                if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L2 || event.keyCode == KeyEvent.KEYCODE_BUTTON_R2) {
                    digitalTriggerSeenByPort.add(port to event.keyCode)
                }
                if (event.repeatCount == 0) {
                    dispatchResolvedRetroButton(view, resolved, event.action, port)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick) return super.dispatchGenericMotionEvent(event)

        // 1. Captura de gatillos analógicos (L2/R2) y cruceta HAT durante remapeo interactivo
        val targetCapture = capturingButton
        if (remapPanelOpen && targetCapture != null) {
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
                applyCapturedPhysicalKey(targetCapture, synthesized)
            }
            return true
        }

        val view = retroView
        if (view != null && !menuOpen && fatalError.isEmpty()) {
            val port = resolvePlayerPort(event.device)
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val leftX = event.getAxisValue(MotionEvent.AXIS_X)
            val leftY = event.getAxisValue(MotionEvent.AXIS_Y)
            val axisZ = event.getAxisValue(MotionEvent.AXIS_Z)
            val axisRz = event.getAxisValue(MotionEvent.AXIS_RZ)
            val axisRx = event.getAxisValue(MotionEvent.AXIS_RX)
            val axisRy = event.getAxisValue(MotionEvent.AXIS_RY)
            val rightX = if (kotlin.math.abs(axisZ) >= kotlin.math.abs(axisRx)) axisZ else axisRx
            val rightY = if (kotlin.math.abs(axisRz) >= kotlin.math.abs(axisRy)) axisRz else axisRy

            val mergedDpad = ControllerMappingHelper.resolveMergedDpadState(
                hatX = hatX,
                hatY = hatY,
                leftStickX = leftX,
                leftStickY = leftY,
                rightStickX = rightX,
                rightStickY = rightY,
                analogAsDpad = analogAsDpadEnabled,
                includeRightStick = !layoutProfile.showAnalogStick
            )

            if (controllerMapping.isDpadCustomized(consoleId)) {
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_DPAD_LEFT, mergedDpad.left, hatDirectionStateByPort)
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_DPAD_RIGHT, mergedDpad.right, hatDirectionStateByPort)
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_DPAD_UP, mergedDpad.up, hatDirectionStateByPort)
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_DPAD_DOWN, mergedDpad.down, hatDirectionStateByPort)
            } else {
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, mergedDpad.axisX, mergedDpad.axisY, port)
            }

            view.sendMotionEvent(
                GLRetroView.MOTION_SOURCE_ANALOG_LEFT,
                leftX,
                leftY,
                port
            )
            view.sendMotionEvent(
                GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
                rightX,
                rightY,
                port
            )

            // Gatillos analógicos L2/R2 en mandos Xbox/PlayStation/Android que no emiten botón digital
            val l2Value = maxOf(
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_BRAKE)
            )
            if ((port to KeyEvent.KEYCODE_BUTTON_L2) !in digitalTriggerSeenByPort) {
                val wasPressed = analogTriggerStateByPort[port to KeyEvent.KEYCODE_BUTTON_L2] == true
                val nowPressed = if (wasPressed) l2Value > 0.35f else l2Value >= 0.55f
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_BUTTON_L2, nowPressed, analogTriggerStateByPort)
            }
            val r2Value = maxOf(
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_GAS)
            )
            if ((port to KeyEvent.KEYCODE_BUTTON_R2) !in digitalTriggerSeenByPort) {
                val wasPressed = analogTriggerStateByPort[port to KeyEvent.KEYCODE_BUTTON_R2] == true
                val nowPressed = if (wasPressed) r2Value > 0.35f else r2Value >= 0.55f
                dispatchSynthesizedAxisKey(view, port, KeyEvent.KEYCODE_BUTTON_R2, nowPressed, analogTriggerStateByPort)
            }
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun resolvePlayerPort(device: InputDevice?): Int {
        if (device == null) return 0
        val pads = connectedGamepads
        if (pads.size <= 1) return 0
        val idx = pads.indexOfFirst { it.deviceId == device.id }
        if (idx >= 0) return idx.coerceIn(0, 3)
        return ((device.controllerNumber.takeIf { it > 0 } ?: 1) - 1).coerceIn(0, 3)
    }

    private fun dispatchSynthesizedAxisKey(
        view: GLRetroView,
        port: Int,
        physicalKeyCode: Int,
        pressed: Boolean,
        stateMap: MutableMap<Pair<Int, Int>, Boolean>
    ) {
        val stateKey = port to physicalKeyCode
        val previous = stateMap[stateKey] == true
        if (pressed == previous) return
        stateMap[stateKey] = pressed
        val resolved = controllerMapping.resolvePhysicalKey(consoleId, physicalKeyCode) ?: return
        val action = if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        dispatchResolvedRetroButton(view, resolved, action, port)
    }

    private fun dispatchResolvedRetroButton(
        view: GLRetroView,
        button: RetroButton,
        action: Int,
        port: Int
    ) {
        when (button) {
            RetroButton.MENU -> {
                if (action == KeyEvent.ACTION_UP) updateMenuState(!menuOpen)
            }
            RetroButton.FAST_FORWARD -> {
                if (action == KeyEvent.ACTION_DOWN) cycleEmulationSpeed()
            }
            else -> {
                if (button.libretroKeyCode != 0) {
                    view.sendKeyEvent(action, button.libretroKeyCode, port)
                }
            }
        }
    }

    private fun applyCapturedPhysicalKey(target: RetroButton, physicalKeyCode: Int) {
        val updated = controllerMapping.rebind(remapScopeId, target, physicalKeyCode)
        saveControllerMapping(updated)
        capturingButton = null
        val (btnTitle, _) = target.labelForConsole(remapScopeId)
        val keyLabel = ControllerMappingHelper.formatPhysicalKeyLabel(physicalKeyCode)
        remapStatusBanner = "$btnTitle → $keyLabel"
        analyticsClient()?.track(
            event = AnalyticsClient.EVENT_FEATURE_USED,
            consoleId = consoleId,
            detail = "gamepad_remap"
        )
    }

    private fun unbindControllerButton(target: RetroButton) {
        val updated = controllerMapping.unbind(remapScopeId, target)
        saveControllerMapping(updated)
        capturingButton = null
        val (btnTitle, _) = target.labelForConsole(remapScopeId)
        remapStatusBanner = "$btnTitle quedó sin asignar."
    }

    private fun applyControllerPreset(preset: ControllerPreset) {
        val updated = controllerMapping.applyPreset(remapScopeId, preset)
        saveControllerMapping(updated)
        remapStatusBanner = "Ajuste aplicado: ${preset.label}"
    }

    private fun resetControllerScope() {
        val updated = controllerMapping.resetScope(remapScopeId)
        saveControllerMapping(updated)
        remapStatusBanner = if (remapScopeId == null) {
            "Perfil Global restablecido a posición original."
        } else {
            "Consola restablecida para heredar el perfil Global."
        }
    }

    private fun saveControllerMapping(config: ControllerMappingConfig) {
        controllerMapping = config
        controllerMappingModified = true
        prefsStore()?.saveControllerMappingConfig(config)
    }

    private fun finishCleanly() {
        logSession("CLEAN_EXIT")
        val resultIntent = Intent().apply {
            putExtra(EXTRA_CLEAN_EXIT, true)
            if (controllerMappingModified) {
                putExtra(EXTRA_UPDATED_MAPPING_JSON, mappingJson.encodeToString(controllerMapping))
            }
            if (videoSettingsModified) {
                putExtra(EXTRA_UPDATED_VIDEO_SETTINGS_JSON, mappingJson.encodeToString(videoSettings))
            }
        }
        setResult(Activity.RESULT_OK, resultIntent)
        finish()
    }

    private fun prefsStore() = (application as? VickymianBoxApplication)?.prefsStore

    private fun releaseSynthesizedDpad(view: GLRetroView?) {
        if (view == null) return
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, 0)
        val activeKeys = hatDirectionStateByPort.filterValues { it }.keys.toList()
        for ((port, physicalKeyCode) in activeKeys) {
            dispatchSynthesizedAxisKey(view, port, physicalKeyCode, false, hatDirectionStateByPort)
        }
    }

    private fun updateMenuState(open: Boolean) {
        fpsMeter.reset()
        if (open) {
            releaseSynthesizedDpad(retroView)
            runCatching { LibretroDroid.onTouchEvent(-10f, 10f) }
            saveSlots = saveManager.listSlots()
            statusToast = ""
            activeSystemToast?.cancel()
            menuOpen = true
            retroView?.frameSpeed = 0
            retroView?.audioEnabled = false
        } else {
            capturingButton = null
            remapPanelOpen = false
            menuOpen = false
            retroView?.frameSpeed = emulationSpeed.multiplier
            retroView?.audioEnabled = audioEnabled
        }
    }

    private fun cycleEmulationSpeed() {
        selectEmulationSpeed(emulationSpeed.next())
    }

    private fun selectEmulationSpeed(speed: EmulationSpeed) {
        emulationSpeed = speed
        if (!menuOpen) {
            retroView?.frameSpeed = speed.multiplier
        }
        if (speed != EmulationSpeed.X1) {
            analyticsClient()?.track(
                event = AnalyticsClient.EVENT_FEATURE_USED,
                consoleId = consoleId,
                core = formatCoreDisplayName(coreLibrary),
                detail = "fast_forward_${speed.label}"
            )
        }
        showToast(if (speed == EmulationSpeed.X1) "Velocidad normal (1x)" else "Avance rápido ${speed.label}")
    }

    private fun toggleAudio() {
        audioEnabled = !audioEnabled
        if (!menuOpen) {
            retroView?.audioEnabled = audioEnabled
        }
    }

    private fun toggleFpsMonitor() {
        fpsMonitorEnabled = !fpsMonitorEnabled
        fpsMeter.reset()
        if (!fpsMonitorEnabled) {
            currentFps = 0f
        }
        saveVideoSettings(videoSettings.withFpsMonitor(fpsMonitorEnabled))
        showToast(if (fpsMonitorEnabled) "Monitor de FPS activado" else "Monitor de FPS desactivado")
    }

    private fun selectResolutionPreset(preset: ResolutionPreset) {
        val profile = resolutionProfile ?: return
        selectedResolutionPreset = preset
        saveVideoSettings(videoSettings.withConsoleResolution(consoleId, preset.id))
        val vars = preset.variables.map { (k, v) -> Variable(k, v) }.toTypedArray()
        if (vars.isNotEmpty()) {
            runCatching { retroView?.updateVariables(*vars) }
        }
        analyticsClient()?.track(
            event = AnalyticsClient.EVENT_FEATURE_USED,
            consoleId = consoleId,
            core = formatCoreDisplayName(coreLibrary),
            detail = "resolution_${preset.id}"
        )
        if (profile.requiresRestart) {
            resolutionRestartPending = preset.id != appliedStartupResolutionId
            showToast(
                if (resolutionRestartPending) {
                    "Resolución ${preset.detail} guardada · pulsa «Aplicar y reiniciar»"
                } else {
                    "Resolución ${preset.detail} activa"
                }
            )
        } else {
            resolutionRestartPending = false
            showToast("Resolución: ${preset.detail}")
        }
    }

    private fun saveVideoSettings(next: PlayerVideoSettings) {
        videoSettings = next
        videoSettingsModified = true
        prefsStore()?.savePlayerVideoSettings(next)
    }

    private fun selectAspectRatio(option: AspectRatioOption) {
        selectedAspectRatio = option
        saveVideoSettings(videoSettings.withConsoleAspectRatio(consoleId, option))
        retroView?.setAspectRatioOverride(option.nativeRatio)
        showToast("Relación de aspecto: ${option.label}")
    }

    private fun relaunchWithUpdatedResolution() {
        lifecycleScope.launch {
            val view = retroView
            if (view != null && framesRenderedCount > 0) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val srm = view.serializeSRAM()
                        if (srm.isNotEmpty()) saveManager.writeSrmBytes(srm)
                    }
                }
            }
            val relaunch = createIntent(
                context = applicationContext,
                romPath = romPath,
                consoleId = consoleId,
                gameTitle = gameTitle,
                coreLibrary = coreLibrary,
                fallbackCoreLibrary = fallbackCoreLibrary,
                biosDir = biosDirPath,
                savesDir = savesDirPath,
                statesDir = statesDirPath,
                logsDir = logsDirPath,
                controllerMappingJson = mappingJson.encodeToString(controllerMapping),
                videoSettingsJson = mappingJson.encodeToString(videoSettings)
            )
            pendingCoreSwitchIntent = relaunch
            finishCleanly()
        }
    }

    private fun selectVideoFilter(option: VideoFilterOption) {
        videoFilter = option
        retroView?.shader = when (option) {
            VideoFilterOption.SHARP -> ShaderConfig.Sharp
            VideoFilterOption.DEFAULT -> ShaderConfig.Default
            VideoFilterOption.CRT -> ShaderConfig.CRT
            VideoFilterOption.LCD -> ShaderConfig.LCD
        }
    }

    private fun selectNdsScreenLayout(layout: NdsScreenLayout) {
        ndsScreenLayout = layout
        saveVideoSettings(videoSettings.copy(ndsScreenLayout = layout.name))
        retroView?.updateVariables(
            Variable("melonds_screen_layout", layout.coreValue),
            Variable("melonds_touch_mode", "Touch")
        )
        showToast("Pantalla NDS: ${layout.label}")
    }

    private fun selectCitraScreenLayout(layout: CitraScreenLayout) {
        citraScreenLayout = layout
        saveVideoSettings(videoSettings.copy(citraScreenLayout = layout.name))
        retroView?.updateVariables(
            Variable("citra_layout_option", layout.coreValue),
            Variable("citra_touch_touchscreen", "enabled"),
            Variable("citra_mouse_touchscreen", "disabled")
        )
        showToast("Pantalla 3DS: ${layout.label}")
    }

    private fun selectWiiControllerMode(mode: WiiControllerMode) {
        wiiControllerMode = mode
        runCatching { retroView?.setControllerType(0, mode.deviceId) }
        showToast("Control Wii: ${mode.label}")
    }

    private fun resetGame() {
        val view = retroView ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { view.reset() }
            withContext(Dispatchers.Main) {
                updateMenuState(false)
                showToast("Juego reiniciado")
            }
        }
    }

    private fun saveStateSlot(slot: Int) {
        val view = retroView ?: return
        lifecycleScope.launch {
            try {
                val thumbPng = captureThumbnailPng(view)
                val bytes = withContext(Dispatchers.IO) { view.serializeState() }
                if (bytes.isEmpty()) {
                    showToast("El core no soporta save states en este momento.")
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    saveManager.writeStateSlot(slot, bytes, thumbPng)
                }
                saveSlots = saveManager.listSlots()
                slotRefreshVersion++
                logSession("Saved state slot $slot (${bytes.size} bytes)")
                analyticsClient()?.track(
                    event = AnalyticsClient.EVENT_FEATURE_USED,
                    consoleId = consoleId,
                    core = formatCoreDisplayName(coreLibrary),
                    detail = "save_state"
                )
                showToast("Estado guardado en Slot $slot")
            } catch (e: Exception) {
                logSession("Save state slot $slot failed: ${e.message}")
                showToast("No se pudo guardar en Slot $slot: ${e.message}")
            }
        }
    }

    private fun loadStateSlot(slot: Int) {
        val view = retroView ?: return
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { saveManager.readStateSlot(slot) }
                if (bytes == null) {
                    showToast("El Slot $slot está vacío.")
                    return@launch
                }
                val ok = withContext(Dispatchers.IO) { view.unserializeState(bytes) }
                if (ok) {
                    updateMenuState(false)
                    logSession("Loaded state slot $slot (${bytes.size} bytes)")
                    analyticsClient()?.track(
                        event = AnalyticsClient.EVENT_FEATURE_USED,
                        consoleId = consoleId,
                        core = formatCoreDisplayName(coreLibrary),
                        detail = "load_state"
                    )
                    showToast("Estado cargado desde Slot $slot")
                } else {
                    showToast("No se pudo restaurar el Slot $slot.")
                }
            } catch (e: Exception) {
                logSession("Load state slot $slot failed: ${e.message}")
                showToast("Error al cargar Slot $slot: ${e.message}")
            }
        }
    }

    private fun flushSrmAsync() {
        val view = retroView ?: return
        if (framesRenderedCount <= 0) return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val srm = view.serializeSRAM()
                if (srm.isNotEmpty()) {
                    saveManager.writeSrmBytes(srm)
                    logSession("Flushed SRAM (${srm.size} bytes)")
                }
            }
        }
    }

    private fun reportFatalError(description: String) {
        if (fatalErrorReported) return
        fatalErrorReported = true
        (application as? VickymianBoxApplication)?.bugReportClient?.reportAutomatic(
            console = consoleId, game = gameTitle, core = coreLibrary, description = description
        )
    }

    private fun analyticsClient(): AnalyticsClient? {
        return (application as? VickymianBoxApplication)?.analyticsClient
    }

    private fun trackPlayEndIfNeeded() {
        if (playEndTracked || sessionStartedAtMs <= 0L) return
        playEndTracked = true
        val elapsedSec = ((System.currentTimeMillis() - sessionStartedAtMs) / 1000L).toInt().coerceAtLeast(1)
        analyticsClient()?.track(
            event = AnalyticsClient.EVENT_GAME_PLAY_END,
            consoleId = consoleId,
            gameName = gameTitle,
            core = formatCoreDisplayName(coreLibrary),
            durationSec = elapsedSec
        )
    }

    private fun switchToFallbackCore() {
        val nextCore = fallbackCoreLibrary.takeIf { it.isNotBlank() && it != coreLibrary } ?: return
        val prevCore = coreLibrary
        analyticsClient()?.track(
            event = AnalyticsClient.EVENT_CORE_SWITCH,
            consoleId = consoleId,
            gameName = gameTitle,
            core = formatCoreDisplayName(nextCore),
            detail = "${formatCoreDisplayName(prevCore)}->${formatCoreDisplayName(nextCore)}"
        )
        lifecycleScope.launch {
            val view = retroView
            if (view != null && framesRenderedCount > 0) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val srm = view.serializeSRAM()
                        if (srm.isNotEmpty()) saveManager.writeSrmBytes(srm)
                    }
                }
            }
            val relaunch = createIntent(
                context = applicationContext,
                romPath = romPath,
                consoleId = consoleId,
                gameTitle = gameTitle,
                coreLibrary = nextCore,
                fallbackCoreLibrary = prevCore,
                biosDir = biosDirPath,
                savesDir = savesDirPath,
                statesDir = statesDirPath,
                logsDir = logsDirPath,
                controllerMappingJson = mappingJson.encodeToString(controllerMapping),
                videoSettingsJson = mappingJson.encodeToString(videoSettings)
            )
            pendingCoreSwitchIntent = relaunch
            finishCleanly()
        }
    }

    private fun saveSrmAndExit() {
        val view = retroView
        if (view == null || framesRenderedCount <= 0) {
            finishCleanly()
            return
        }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val srm = view.serializeSRAM()
                    if (srm.isNotEmpty()) {
                        saveManager.writeSrmBytes(srm)
                        logSession("Saved SRAM on exit (${srm.size} bytes)")
                    }
                }
            }
            finishCleanly()
        }
    }

    private suspend fun captureThumbnailPng(view: GLRetroView): ByteArray? {
        if (view.width <= 0 || view.height <= 0) return null
        val targetW = 320
        val targetH = ((view.height.toFloat() / view.width.toFloat()) * targetW).toInt().coerceIn(120, 320)
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val copied = suspendCancellableCoroutine<Boolean> { cont ->
            runCatching {
                PixelCopy.request(
                    view,
                    bitmap,
                    { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) },
                    Handler(Looper.getMainLooper())
                )
            }.onFailure {
                if (cont.isActive) cont.resume(false)
            }
        }
        if (!copied) {
            bitmap.recycle()
            return null
        }
        return withContext(Dispatchers.IO) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun showToast(message: String) {
        statusToast = message
        // Dentro del menú de pausa no lanzar popups Toast de Android: los botones activos y el
        // texto de estado dentro del menú ya reflejan cada cambio sin tapar la pantalla ni encolarse.
        if (menuOpen) return
        activeSystemToast?.cancel()
        activeSystemToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun logSession(line: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val formatted = "[$ts] $line"
        val file = sessionLogFile
        if (file != null) {
            runCatching { file.appendText("$formatted\n", Charsets.UTF_8) }
        }
        if (logsDirPath.isNotBlank()) {
            PlayerCrashDiagnostics.appendMilestone(File(logsDirPath), formatted)
        }
    }

    private fun describeRetroError(code: Int): String {
        return when (code) {
            GLRetroView.ERROR_LOAD_LIBRARY -> "No se pudo cargar la librería nativa del core ($coreLibrary)."
            GLRetroView.ERROR_LOAD_GAME -> {
                if (coreLibrary.contains("citra", ignoreCase = true)) {
                    val hasKeys = File(saveManager.savesDir, "Citra/sysdata/aes_keys.txt").exists()
                    if (!hasKeys) {
                        "Este ROM de 3DS está cifrado y faltan las claves (aes_keys.txt / boot9.bin). Descárgalas desde Ajustes → Gestor de BIOS."
                    } else {
                        "Citra no pudo abrir este ROM de 3DS. Si es un archivo .cia cifrado o dañado, prueba otra versión (.3ds/.7z) desde el catálogo."
                    }
                } else if (coreLibrary.contains("pcsx2", ignoreCase = true) ||
                    coreLibrary.contains("armsx2", ignoreCase = true)
                ) {
                    val systemDir = if (coreLibrary.contains("armsx2", ignoreCase = true)) {
                        CoreSystemAssetsExtractor.armsx2SystemDir(File(biosDirPath))
                    } else {
                        File(biosDirPath)
                    }
                    val biosDir = File(systemDir, "pcsx2/bios")
                    val hasPs2Bios = biosDir.listFiles().orEmpty().any { it.isFile && it.name.endsWith(".bin", ignoreCase = true) }
                    if (!hasPs2Bios) {
                        "Falta la BIOS de PlayStation 2 en pcsx2/bios/. Descárgala desde Ajustes → Gestor de BIOS."
                    } else {
                        "${formatCoreDisplayName(coreLibrary)} no pudo abrir este disco. Verifica que el archivo sea .iso o .chd válido."
                    }
                } else {
                    "El core no pudo abrir este ROM. Verifica extensión o BIOS requerida."
                }
            }
            GLRetroView.ERROR_GL_NOT_COMPATIBLE -> "Tu dispositivo no soporta la versión OpenGL ES requerida por este core."
            GLRetroView.ERROR_SERIALIZATION -> "Error al serializar o restaurar el estado del juego."
            else -> "Error del motor Libretro (código $code)."
        }
    }

    companion object {
        private const val TAG = "VickymianPlayer"
        @Volatile
        private var pendingCoreSwitchIntent: Intent? = null
        const val EXTRA_CLEAN_EXIT = "extra_clean_exit"
        const val EXTRA_UPDATED_MAPPING_JSON = "extra_updated_mapping_json"
        const val EXTRA_UPDATED_VIDEO_SETTINGS_JSON = "extra_updated_video_settings_json"
        private const val EXTRA_ROM_PATH = "extra_rom_path"
        private const val EXTRA_CONSOLE_ID = "extra_console_id"
        private const val EXTRA_GAME_TITLE = "extra_game_title"
        private const val EXTRA_CORE_LIBRARY = "extra_core_library"
        private const val EXTRA_FALLBACK_CORE_LIBRARY = "extra_fallback_core_library"
        private const val EXTRA_BIOS_DIR = "extra_bios_dir"
        private const val EXTRA_SAVES_DIR = "extra_saves_dir"
        private const val EXTRA_STATES_DIR = "extra_states_dir"
        private const val EXTRA_LOGS_DIR = "extra_logs_dir"
        private const val EXTRA_CONTROLLER_MAPPING_JSON = "extra_controller_mapping_json"
        private const val EXTRA_VIDEO_SETTINGS_JSON = "extra_video_settings_json"

        fun defaultCoreVariables(
            coreLibrary: String,
            preferredBiosFilename: String = "",
            resolutionPreset: ResolutionPreset? = null,
            videoSettings: PlayerVideoSettings = PlayerVideoSettings()
        ): Array<Variable> {
            val base: Array<Variable> = when {
                coreLibrary.contains("mame2003_plus", ignoreCase = true) -> arrayOf(
                    Variable("mame2003-plus_skip_disclaimer", "enabled"),
                    Variable("mame2003-plus_skip_warnings", "enabled")
                )
                coreLibrary.contains("melonds", ignoreCase = true) -> arrayOf(
                    Variable("melonds_touch_mode", "Touch"),
                    Variable("melonds_screen_layout", NdsScreenLayout.fromPreference(videoSettings.ndsScreenLayout).coreValue),
                    Variable("melonds_threaded_renderer", "enabled"),
                    Variable("melonds_boot_directly", "enabled"),
                    Variable("melonds_use_fw_settings", "disabled"),
                    Variable("melonds_language", "Spanish")
                )
                coreLibrary.contains("citra", ignoreCase = true) -> arrayOf(
                    Variable("citra_touch_touchscreen", "enabled"),
                    Variable("citra_mouse_touchscreen", "disabled"),
                    Variable("citra_layout_option", CitraScreenLayout.fromPreference(videoSettings.citraScreenLayout).coreValue),
                    Variable("citra_use_cpu_jit", "enabled"),
                    Variable("citra_use_hw_shaders", "enabled"),
                    Variable("citra_use_libretro_save_path", "LibRetro Default"),
                    Variable("citra_resolution_factor", "1x (Native)"),
                    Variable("citra_region_value", "Auto"),
                    Variable("citra_language", "Spanish")
                )
                coreLibrary.contains("ppsspp", ignoreCase = true) -> arrayOf(
                    Variable("ppsspp_language", "Spanish")
                )
                coreLibrary.contains("flycast", ignoreCase = true) -> arrayOf(
                    Variable("reicast_language", "Spanish"),
                    Variable("reicast_threaded_rendering", "disabled"),
                    Variable("reicast_alpha_sorting", "per-triangle (normal)"),
                    Variable("reicast_internal_resolution", "640x480"),
                    Variable("reicast_delay_frame_swapping", "disabled"),
                    Variable("reicast_enable_rttb", "disabled"),
                    Variable("reicast_cable_type", "TV (Composite)"),
                    Variable("reicast_digital_triggers", "enabled"),
                    Variable("reicast_device_port1_slot1", "VMU"),
                    Variable("reicast_device_port1_slot2", "Purupuru")
                )
                coreLibrary.contains("dolphin", ignoreCase = true) -> arrayOf(
                    Variable("dolphin_renderer", "Hardware"),
                    Variable("dolphin_efb_scale", "1"),
                    Variable("dolphin_cpu_core", "4"),
                    Variable("dolphin_fastmem", "disabled"),
                    Variable("dolphin_fastmem_arena", "disabled"),
                    Variable("dolphin_main_cpu_thread", "disabled"),
                    Variable("dolphin_shader_compilation_mode", "0"),
                    Variable("dolphin_dsp_hle", "enabled"),
                    Variable("dolphin_skip_gc_bios", "enabled"),
                    Variable("dolphin_cheats_enabled", "disabled"),
                    Variable("dolphin_ir_mode", "1"),
                    Variable("dolphin_language", "4")
                )
                coreLibrary.contains("armsx2", ignoreCase = true) -> arrayOf(
                    Variable("armsx2_renderer", "OpenGL"),
                    Variable("armsx2_bios", "auto"),
                    Variable("armsx2_fast_boot", "enabled")
                )
                coreLibrary.contains("pcsx2", ignoreCase = true) -> buildList {
                    add(Variable("pcsx2_renderer", "OpenGL"))
                    if (preferredBiosFilename.isNotBlank()) {
                        add(Variable("pcsx2_bios", preferredBiosFilename))
                    }
                    add(Variable("pcsx2_fastboot", "enabled"))
                    add(Variable("pcsx2_upscale_multiplier", "1x (Native)"))
                    add(Variable("pcsx2_blending_accuracy", "Basic"))
                    add(Variable("pcsx2_ee_cpu", "Recompiler"))
                    add(Variable("pcsx2_fastmem", "disabled"))
                    add(Variable("pcsx2_mtvu", "enabled"))
                    add(Variable("pcsx2_use_external_gameindex", "disabled"))
                    add(Variable("pcsx2_hint_language_unlock", "enabled"))
                    add(Variable("pcsx2_shared_memory_cards", "enabled"))
                }.toTypedArray()
                coreLibrary.contains("play", ignoreCase = true) -> arrayOf(
                    Variable("play_res_multi", "1x"),
                    Variable("play_presentation_mode", "Fit Screen"),
                    Variable("play_bilinear_filtering", "false")
                )
                coreLibrary.contains("yabasanshiro", ignoreCase = true) -> arrayOf(
                    Variable("yabasanshiro_force_hle_bios", "enabled"),
                    Variable("yabasanshiro_resolution_mode", "original"),
                    Variable("yabasanshiro_frameskip", "enabled"),
                    Variable("yabasanshiro_system_language", "spanish")
                )
                else -> emptyArray()
            }
            val effectivePreset = resolutionPreset ?: CoreResolutionRegistry.profileForCore(coreLibrary)?.resolvePreset(null)
            if (effectivePreset == null || effectivePreset.variables.isEmpty()) {
                return base
            }
            val merged = LinkedHashMap<String, String>()
            base.forEach { v ->
                val k = v.key ?: return@forEach
                merged[k] = v.value.orEmpty()
            }
            effectivePreset.variables.forEach { (k, v) ->
                merged[k] = v
            }
            return merged.entries.map { (k, v) -> Variable(k, v) }.toTypedArray()
        }

        fun usesLargeAudioBuffer(coreLibrary: String): Boolean {
            val core = coreLibrary.lowercase()
            return core.contains("pcsx2") ||
                core.contains("armsx2") ||
                core.contains("play_libretro") ||
                core.contains("dolphin") ||
                core.contains("flycast") ||
                core.contains("citra")
        }

        fun formatCoreDisplayName(coreLibrary: String): String {
            return coreLibrary
                .removePrefix("lib")
                .removeSuffix("_libretro_android.so")
                .replace("mame2003_plus", "MAME 2003+")
                .replace("fbneo", "FBNeo")
                .replace("snes9x", "Snes9x")
                .replace("melonds", "melonDS")
                .replace("citra", "Citra 3DS")
                .replace("dolphin", "Dolphin")
                .replace("armsx2", "ARMSX2 Libretro (PS2)")
                .replace("pcsx2", "LRPS2 (PS2)")
                .replace("play", "Play! PS2")
                .replace("yabasanshiro", "YabaSanshiro")
                .replace("picodrive", "PicoDrive")
                .replace("mgba", "mGBA")
                .replace("fceumm", "FCEUmm")
                .replace("flycast", "Flycast")
                .replace("ppsspp", "PPSSPP")
                .replace("stella", "Stella")
                .replace("pcsx_rearmed", "PCSX-ReARMed")
                .replace("genesis_plus_gx", "Genesis Plus GX")
                .replace("mupen64plus_next_gles3", "Mupen64Plus")
                .ifBlank { coreLibrary }
        }

        fun createIntent(
            context: Context,
            romPath: String,
            consoleId: String,
            gameTitle: String,
            coreLibrary: String,
            fallbackCoreLibrary: String = "",
            biosDir: String,
            savesDir: String,
            statesDir: String,
            logsDir: String,
            controllerMappingJson: String = "",
            videoSettingsJson: String = ""
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_ROM_PATH, romPath)
                putExtra(EXTRA_CONSOLE_ID, consoleId)
                putExtra(EXTRA_GAME_TITLE, gameTitle)
                putExtra(EXTRA_CORE_LIBRARY, coreLibrary)
                putExtra(EXTRA_FALLBACK_CORE_LIBRARY, fallbackCoreLibrary)
                putExtra(EXTRA_BIOS_DIR, biosDir)
                putExtra(EXTRA_SAVES_DIR, savesDir)
                putExtra(EXTRA_STATES_DIR, statesDir)
                putExtra(EXTRA_LOGS_DIR, logsDir)
                if (controllerMappingJson.isNotBlank()) {
                    putExtra(EXTRA_CONTROLLER_MAPPING_JSON, controllerMappingJson)
                }
                if (videoSettingsJson.isNotBlank()) {
                    putExtra(EXTRA_VIDEO_SETTINGS_JSON, videoSettingsJson)
                }
            }
        }
    }
}

@Composable
private fun PlayerOverlay(
    gameTitle: String,
    consoleId: String,
    activeCoreName: String,
    fallbackCoreName: String,
    profile: GamepadLayoutProfile,
    showTouchControls: Boolean,
    analogAsDpadEnabled: Boolean,
    physicalGamepadConnected: Boolean,
    connectedGamepads: List<ConnectedGamepadInfo>,
    controllerMapping: ControllerMappingConfig,
    remapPanelOpen: Boolean,
    remapScopeId: String?,
    capturingButton: RetroButton?,
    remapStatusBanner: String,
    menuOpen: Boolean,
    emulationSpeed: EmulationSpeed,
    audioEnabled: Boolean,
    hapticsEnabled: Boolean,
    fpsMonitorEnabled: Boolean,
    currentFps: Float,
    videoFilter: VideoFilterOption,
    resolutionProfile: CoreResolutionProfile?,
    selectedResolutionPreset: ResolutionPreset?,
    selectedAspectRatio: AspectRatioOption,
    showAspectRatioOption: Boolean,
    resolutionRestartPending: Boolean,
    showNdsLayoutOption: Boolean,
    ndsScreenLayout: NdsScreenLayout,
    showCitraLayoutOption: Boolean,
    citraScreenLayout: CitraScreenLayout,
    showWiiControllerOption: Boolean,
    wiiControllerMode: WiiControllerMode,
    hasFirstFrame: Boolean,
    fatalError: String,
    statusBanner: String,
    slots: List<SaveStateSlotInfo>,
    slotRefreshVersion: Int,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onOpenRemapPanel: () -> Unit,
    onCloseRemapPanel: () -> Unit,
    onSelectRemapScope: (String?) -> Unit,
    onStartCaptureButton: (RetroButton) -> Unit,
    onCancelCaptureButton: () -> Unit,
    onUnbindButton: (RetroButton) -> Unit,
    onApplyPreset: (ControllerPreset) -> Unit,
    onResetRemapScope: () -> Unit,
    onCycleSpeed: () -> Unit,
    onSelectSpeed: (EmulationSpeed) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleHaptics: () -> Unit,
    onToggleFpsMonitor: () -> Unit,
    onSelectVideoFilter: (VideoFilterOption) -> Unit,
    onSelectResolutionPreset: (ResolutionPreset) -> Unit,
    onSelectAspectRatio: (AspectRatioOption) -> Unit,
    onApplyResolutionRestart: () -> Unit,
    onSelectNdsScreenLayout: (NdsScreenLayout) -> Unit,
    onSelectCitraScreenLayout: (CitraScreenLayout) -> Unit,
    onSelectWiiControllerMode: (WiiControllerMode) -> Unit,
    onToggleTouchControls: () -> Unit,
    onToggleAnalogAsDpad: () -> Unit,
    onSwitchCore: () -> Unit,
    onViewportChange: (RectF) -> Unit,
    onResetGame: () -> Unit,
    onSaveSlot: (Int) -> Unit,
    onLoadSlot: (Int) -> Unit,
    onExitGame: () -> Unit,
    onKeyEvent: (Int, Int) -> Unit,
    onAnalogEvent: (Float, Float) -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val firstFrameReady = hasFirstFrame

    LaunchedEffect(isLandscape, showTouchControls, firstFrameReady) {
        if (!firstFrameReady) return@LaunchedEffect
        val targetViewport = when {
            !isLandscape && showTouchControls -> {
                // En vertical con controles táctiles: área limpia bajo la barra superior y sobre los botones
                val bottomFraction = if (profile.showAnalogStick) 0.51f else 0.56f
                RectF(0f, 0.08f, 1f, bottomFraction)
            }
            !isLandscape -> {
                // En vertical con mando físico (controles táctiles ocultos): aprovecha casi toda la pantalla bajo el título
                RectF(0f, 0.08f, 1f, 0.98f)
            }
            else -> RectF(0f, 0f, 1f, 1f)
        }
        onViewportChange(targetViewport)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (fatalError.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgDeep.copy(alpha = 0.94f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = BgCard,
                    border = BorderStroke(1.dp, ErrorCoral),
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("NO SE PUDO INICIAR EL EMULADOR", color = ErrorCoral, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(gameTitle, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(fatalError, color = TextSecondary, fontSize = 13.sp)
                        Button(
                            onClick = onExitGame,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                        ) {
                            Text("Volver", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            return
        }

        // Barra superior en vertical (con weight(1f) para que nombres largos nunca empujen el menú)
        // En horizontal se oculta el título y solo se muestran los botones compactos en los márgenes laterales
        if (!isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = activeCoreName.ifBlank { consoleId.uppercase() },
                            color = NeonCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = gameTitle,
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (hasFirstFrame) {
                            val isFast = emulationSpeed != EmulationSpeed.X1
                            val showFpsHere = fpsMonitorEnabled && !menuOpen
                            val fpsColor = fpsIndicatorColor(currentFps, isFast)
                            Text(
                                text = when {
                                    menuOpen -> "PAUSA"
                                    showFpsHere -> formatFpsBadge(currentFps)
                                    isFast -> emulationSpeed.label
                                    else -> "ON"
                                },
                                color = when {
                                    menuOpen -> NeonMagenta
                                    showFpsHere -> fpsColor
                                    isFast -> NeonAmber
                                    else -> NeonEmerald
                                },
                                fontSize = 10.sp,
                                fontFamily = if (showFpsHere) FontFamily.Monospace else FontFamily.Default,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val isFast = emulationSpeed != EmulationSpeed.X1
                    Surface(
                        shape = CircleShape,
                        color = if (isFast) NeonAmber.copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.48f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        IconButton(onClick = onCycleSpeed, modifier = Modifier.size(38.dp)) {
                            if (isFast) {
                                Text(
                                    text = emulationSpeed.label,
                                    color = Color.Black,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            } else {
                                Icon(
                                    Icons.Default.FastForward,
                                    contentDescription = "Avance rápido",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.48f),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f))
                    ) {
                        IconButton(onClick = onOpenMenu, modifier = Modifier.size(38.dp)) {
                            Icon(
                                Icons.Default.Menu,
                                contentDescription = "Menú rápido",
                                tint = NeonCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // En horizontal: botones discretos en los márgenes laterales (debajo de L y R) sin tapar nunca la pantalla del juego
            val sideTopPadding = if (showTouchControls && profile.showShoulders) 62.dp else 14.dp
            val isFast = emulationSpeed != EmulationSpeed.X1
            Surface(
                shape = CircleShape,
                color = if (isFast) NeonAmber.copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 20.dp, top = sideTopPadding)
            ) {
                IconButton(onClick = onCycleSpeed, modifier = Modifier.size(36.dp)) {
                    if (isFast) {
                        Text(
                            text = emulationSpeed.label,
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    } else {
                        Icon(
                            Icons.Default.FastForward,
                            contentDescription = "Avance rápido",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 20.dp, top = sideTopPadding)
            ) {
                IconButton(onClick = onOpenMenu, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = "Menú rápido",
                        tint = NeonCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (fpsMonitorEnabled && !menuOpen && hasFirstFrame) {
                val fpsColor = fpsIndicatorColor(currentFps, isFast)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, fpsColor.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = buildString {
                            append(formatFpsBadge(currentFps))
                            if (isFast) append(" · ${emulationSpeed.label}")
                        },
                        color = fpsColor,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // Controles táctiles virtuales (se ocultan automáticamente con mando físico)
        if (showTouchControls && !menuOpen) {
            VirtualGamepadOverlay(
                profile = profile,
                isLandscape = isLandscape,
                hapticsEnabled = hapticsEnabled,
                onKeyEvent = onKeyEvent,
                onAnalogEvent = onAnalogEvent
            )
        }

        if (menuOpen && !remapPanelOpen) {
            InGameQuickMenu(
                gameTitle = gameTitle,
                activeCoreName = activeCoreName,
                fallbackCoreName = fallbackCoreName,
                emulationSpeed = emulationSpeed,
                audioEnabled = audioEnabled,
                hapticsEnabled = hapticsEnabled,
                fpsMonitorEnabled = fpsMonitorEnabled,
                videoFilter = videoFilter,
                resolutionProfile = resolutionProfile,
                selectedResolutionPreset = selectedResolutionPreset,
                selectedAspectRatio = selectedAspectRatio,
                showAspectRatioOption = showAspectRatioOption,
                resolutionRestartPending = resolutionRestartPending,
                showNdsLayoutOption = showNdsLayoutOption,
                ndsScreenLayout = ndsScreenLayout,
                showCitraLayoutOption = showCitraLayoutOption,
                citraScreenLayout = citraScreenLayout,
                showWiiControllerOption = showWiiControllerOption,
                wiiControllerMode = wiiControllerMode,
                showTouchControls = showTouchControls,
                analogAsDpadEnabled = analogAsDpadEnabled,
                physicalGamepadConnected = physicalGamepadConnected,
                statusBanner = statusBanner,
                slots = slots,
                slotRefreshVersion = slotRefreshVersion,
                onResume = onCloseMenu,
                onSelectSpeed = onSelectSpeed,
                onToggleAudio = onToggleAudio,
                onToggleHaptics = onToggleHaptics,
                onToggleFpsMonitor = onToggleFpsMonitor,
                onSelectVideoFilter = onSelectVideoFilter,
                onSelectResolutionPreset = onSelectResolutionPreset,
                onSelectAspectRatio = onSelectAspectRatio,
                onApplyResolutionRestart = onApplyResolutionRestart,
                onSelectNdsScreenLayout = onSelectNdsScreenLayout,
                onSelectCitraScreenLayout = onSelectCitraScreenLayout,
                onSelectWiiControllerMode = onSelectWiiControllerMode,
                onToggleTouchControls = onToggleTouchControls,
                onToggleAnalogAsDpad = onToggleAnalogAsDpad,
                onOpenRemapPanel = onOpenRemapPanel,
                onSwitchCore = onSwitchCore,
                onResetGame = onResetGame,
                onSaveSlot = onSaveSlot,
                onLoadSlot = onLoadSlot,
                onExitGame = onExitGame
            )
        }

        if (menuOpen && remapPanelOpen) {
            val normalizedScope = normalizeConsoleScope(consoleId)
            val consoleLabel = ControllerMappingHelper.REMAP_SCOPES
                .firstOrNull { it.id == normalizedScope }
                ?.label
                ?: consoleId.uppercase()
            val scopes = buildList {
                if (normalizedScope != null) {
                    add(ConsoleRemapScope(normalizedScope, "Esta consola ($consoleLabel)"))
                }
                add(ConsoleRemapScope(null, "Global (todas)"))
            }
            ControllerRemapOverlay(
                config = controllerMapping,
                connectedGamepads = connectedGamepads,
                scopes = scopes,
                selectedScopeId = remapScopeId,
                capturingButton = capturingButton,
                statusMessage = remapStatusBanner,
                onSelectScope = onSelectRemapScope,
                onStartCapture = onStartCaptureButton,
                onCancelCapture = onCancelCaptureButton,
                onUnbindButton = onUnbindButton,
                onApplyPreset = onApplyPreset,
                onResetScope = onResetRemapScope,
                onClose = onCloseRemapPanel
            )
        }
    }
}

@Composable
private fun VirtualGamepadOverlay(
    profile: GamepadLayoutProfile,
    isLandscape: Boolean,
    hapticsEnabled: Boolean,
    onKeyEvent: (Int, Int) -> Unit,
    onAnalogEvent: (Float, Float) -> Unit
) {
    val hostView = LocalView.current
    val triggerHaptic = {
        if (hapticsEnabled) {
            hostView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
    val baseAlpha = if (isLandscape) 0.28f else 0.38f
    val l2Label = if (profile.consoleId.equals("n64", ignoreCase = true)) "Z" else "L2"

    if (!isLandscape) {
        // Layout vertical estructurado en 3 filas (gatillos -> controles principales -> SELECT/START):
        // impide cualquier superposición incluso en consolas con D-Pad + stick analógico (N64, PS1, PSP, Dreamcast)
        val dpadSize = if (profile.showAnalogStick) 118.dp else 144.dp
        val analogSize = 78.dp
        val faceButtonSize = 54.dp
        val faceClusterSize = 162.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (profile.showShoulders) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShoulderTouchButton("L", KeyEvent.KEYCODE_BUTTON_L1, baseAlpha, triggerHaptic, onKeyEvent)
                            if (profile.showL2R2) {
                                ShoulderTouchButton(l2Label, KeyEvent.KEYCODE_BUTTON_L2, baseAlpha, triggerHaptic, onKeyEvent)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (profile.showL2R2) {
                                ShoulderTouchButton("R2", KeyEvent.KEYCODE_BUTTON_R2, baseAlpha, triggerHaptic, onKeyEvent)
                            }
                            ShoulderTouchButton("R", KeyEvent.KEYCODE_BUTTON_R1, baseAlpha, triggerHaptic, onKeyEvent)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TouchDPad(sizeDp = dpadSize, baseAlpha = baseAlpha, onHaptic = triggerHaptic, onKeyEvent = onKeyEvent)
                        if (profile.showAnalogStick) {
                            TouchAnalogPad(sizeDp = analogSize, onAnalogEvent = onAnalogEvent)
                        }
                    }

                    Box(modifier = Modifier.size(faceClusterSize)) {
                        if (profile.showXYButtons) {
                            ActionTouchButton(
                                label = profile.topButton.label,
                                keyCode = profile.topButton.keyCode,
                                accent = NeonCyan,
                                sizeDp = faceButtonSize,
                                baseAlpha = baseAlpha,
                                modifier = Modifier.align(Alignment.TopCenter),
                                onHaptic = triggerHaptic,
                                onKeyEvent = onKeyEvent
                            )
                            ActionTouchButton(
                                label = profile.leftButton.label,
                                keyCode = profile.leftButton.keyCode,
                                accent = NeonEmerald,
                                sizeDp = faceButtonSize,
                                baseAlpha = baseAlpha,
                                modifier = Modifier.align(Alignment.CenterStart),
                                onHaptic = triggerHaptic,
                                onKeyEvent = onKeyEvent
                            )
                        }
                        ActionTouchButton(
                            label = profile.bottomButton.label,
                            keyCode = profile.bottomButton.keyCode,
                            accent = NeonAmber,
                            sizeDp = faceButtonSize,
                            baseAlpha = baseAlpha,
                            modifier = Modifier.align(if (profile.showXYButtons) Alignment.BottomCenter else Alignment.CenterStart),
                            onHaptic = triggerHaptic,
                            onKeyEvent = onKeyEvent
                        )
                        ActionTouchButton(
                            label = profile.rightButton.label,
                            keyCode = profile.rightButton.keyCode,
                            accent = NeonMagenta,
                            sizeDp = faceButtonSize,
                            baseAlpha = baseAlpha,
                            modifier = Modifier.align(Alignment.CenterEnd),
                            onHaptic = triggerHaptic,
                            onKeyEvent = onKeyEvent
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
                ) {
                    if (profile.showSelect) {
                        PillTouchButton("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, baseAlpha, triggerHaptic, onKeyEvent)
                    }
                    PillTouchButton("START", KeyEvent.KEYCODE_BUTTON_START, baseAlpha, triggerHaptic, onKeyEvent)
                }
            }
        }
        return
    }

    // Modo horizontal (landscape): esquinas superiores para L/R y laterales inferiores para D-Pad/Stick y ABXY
    val dpadSize = if (profile.showAnalogStick) 114.dp else 132.dp
    val faceButtonSize = 50.dp
    val faceClusterSize = 152.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (profile.showShoulders) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShoulderTouchButton("L", KeyEvent.KEYCODE_BUTTON_L1, baseAlpha, triggerHaptic, onKeyEvent)
                    if (profile.showL2R2) {
                        ShoulderTouchButton(l2Label, KeyEvent.KEYCODE_BUTTON_L2, baseAlpha, triggerHaptic, onKeyEvent)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (profile.showL2R2) {
                        ShoulderTouchButton("R2", KeyEvent.KEYCODE_BUTTON_R2, baseAlpha, triggerHaptic, onKeyEvent)
                    }
                    ShoulderTouchButton("R", KeyEvent.KEYCODE_BUTTON_R1, baseAlpha, triggerHaptic, onKeyEvent)
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            TouchDPad(sizeDp = dpadSize, baseAlpha = baseAlpha, onHaptic = triggerHaptic, onKeyEvent = onKeyEvent)
            if (profile.showAnalogStick) {
                TouchAnalogPad(sizeDp = 82.dp, onAnalogEvent = onAnalogEvent)
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (profile.showSelect) {
                PillTouchButton("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, baseAlpha, triggerHaptic, onKeyEvent)
            }
            PillTouchButton("START", KeyEvent.KEYCODE_BUTTON_START, baseAlpha, triggerHaptic, onKeyEvent)
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 14.dp)
                .size(faceClusterSize)
        ) {
            if (profile.showXYButtons) {
                ActionTouchButton(
                    label = profile.topButton.label,
                    keyCode = profile.topButton.keyCode,
                    accent = NeonCyan,
                    sizeDp = faceButtonSize,
                    baseAlpha = baseAlpha,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onHaptic = triggerHaptic,
                    onKeyEvent = onKeyEvent
                )
                ActionTouchButton(
                    label = profile.leftButton.label,
                    keyCode = profile.leftButton.keyCode,
                    accent = NeonEmerald,
                    sizeDp = faceButtonSize,
                    baseAlpha = baseAlpha,
                    modifier = Modifier.align(Alignment.CenterStart),
                    onHaptic = triggerHaptic,
                    onKeyEvent = onKeyEvent
                )
            }
            ActionTouchButton(
                label = profile.bottomButton.label,
                keyCode = profile.bottomButton.keyCode,
                accent = NeonAmber,
                sizeDp = faceButtonSize,
                baseAlpha = baseAlpha,
                modifier = Modifier.align(if (profile.showXYButtons) Alignment.BottomCenter else Alignment.CenterStart),
                onHaptic = triggerHaptic,
                onKeyEvent = onKeyEvent
            )
            ActionTouchButton(
                label = profile.rightButton.label,
                keyCode = profile.rightButton.keyCode,
                accent = NeonMagenta,
                sizeDp = faceButtonSize,
                baseAlpha = baseAlpha,
                modifier = Modifier.align(Alignment.CenterEnd),
                onHaptic = triggerHaptic,
                onKeyEvent = onKeyEvent
            )
        }
    }
}

@Composable
private fun TouchDPad(
    sizeDp: Dp,
    baseAlpha: Float,
    onHaptic: () -> Unit,
    onKeyEvent: (Int, Int) -> Unit
) {
    var pressedKeys by remember { mutableStateOf(emptySet<Int>()) }

    fun updateDirections(next: Set<Int>) {
        val released = pressedKeys - next
        val added = next - pressedKeys
        if (added.isNotEmpty()) onHaptic()
        released.forEach { onKeyEvent(KeyEvent.ACTION_UP, it) }
        added.forEach { onKeyEvent(KeyEvent.ACTION_DOWN, it) }
        pressedKeys = next
    }

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = baseAlpha))
            .border(1.5.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val deadZone = size.width * 0.14f

                    fun computeDirs(x: Float, y: Float): Set<Int> {
                        val dx = x - cx
                        val dy = y - cy
                        if (hypot(dx.toDouble(), dy.toDouble()) < deadZone) return emptySet()
                        val dirs = mutableSetOf<Int>()
                        if (dx < -deadZone) dirs.add(KeyEvent.KEYCODE_DPAD_LEFT)
                        if (dx > deadZone) dirs.add(KeyEvent.KEYCODE_DPAD_RIGHT)
                        if (dy < -deadZone) dirs.add(KeyEvent.KEYCODE_DPAD_UP)
                        if (dy > deadZone) dirs.add(KeyEvent.KEYCODE_DPAD_DOWN)
                        return dirs
                    }

                    updateDirections(computeDirs(down.position.x, down.position.y))
                    while (true) {
                        val event = awaitPointerEvent()
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active == null) {
                            updateDirections(emptySet())
                            break
                        }
                        active.consume()
                        updateDirections(computeDirs(active.position.x, active.position.y))
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text("▲", color = if (KeyEvent.KEYCODE_DPAD_UP in pressedKeys) NeonCyan else Color.White.copy(alpha = 0.65f), modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp), fontSize = 18.sp)
        Text("▼", color = if (KeyEvent.KEYCODE_DPAD_DOWN in pressedKeys) NeonCyan else Color.White.copy(alpha = 0.65f), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), fontSize = 18.sp)
        Text("◀", color = if (KeyEvent.KEYCODE_DPAD_LEFT in pressedKeys) NeonCyan else Color.White.copy(alpha = 0.65f), modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp), fontSize = 18.sp)
        Text("▶", color = if (KeyEvent.KEYCODE_DPAD_RIGHT in pressedKeys) NeonCyan else Color.White.copy(alpha = 0.65f), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), fontSize = 18.sp)
    }
}

@Composable
private fun TouchAnalogPad(
    sizeDp: Dp = 84.dp,
    onAnalogEvent: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.34f))
            .border(1.dp, NeonCyan.copy(alpha = 0.35f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = (size.width / 2f).coerceAtLeast(1f)

                    fun emit(x: Float, y: Float) {
                        val nx = ((x - cx) / radius).coerceIn(-1f, 1f)
                        val ny = ((y - cy) / radius).coerceIn(-1f, 1f)
                        onAnalogEvent(nx, ny)
                    }

                    emit(down.position.x, down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active == null) {
                            onAnalogEvent(0f, 0f)
                            break
                        }
                        active.consume()
                        emit(active.position.x, active.position.y)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(NeonCyan.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun ActionTouchButton(
    label: String,
    keyCode: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 54.dp,
    baseAlpha: Float = 0.38f,
    onHaptic: () -> Unit,
    onKeyEvent: (Int, Int) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(if (pressed) accent.copy(alpha = 0.65f) else Color.Black.copy(alpha = baseAlpha))
            .border(1.5.dp, if (pressed) accent else accent.copy(alpha = 0.65f), CircleShape)
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onHaptic()
                    onKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) {
                            pressed = false
                            onKeyEvent(KeyEvent.ACTION_UP, keyCode)
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (pressed) Color.Black else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
    }
}

@Composable
private fun ShoulderTouchButton(
    label: String,
    keyCode: Int,
    baseAlpha: Float,
    onHaptic: () -> Unit,
    onKeyEvent: (Int, Int) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(68.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) NeonCyan.copy(alpha = 0.65f) else Color.Black.copy(alpha = baseAlpha))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onHaptic()
                    onKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) {
                            pressed = false
                            onKeyEvent(KeyEvent.ACTION_UP, keyCode)
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun PillTouchButton(
    label: String,
    keyCode: Int,
    baseAlpha: Float,
    onHaptic: () -> Unit,
    onKeyEvent: (Int, Int) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) NeonMagenta.copy(alpha = 0.7f) else Color.Black.copy(alpha = baseAlpha + 0.04f))
            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .pointerInput(keyCode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onHaptic()
                    onKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) {
                            pressed = false
                            onKeyEvent(KeyEvent.ACTION_UP, keyCode)
                            break
                        }
                    }
                }
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    }
}

private fun fpsIndicatorColor(fps: Float, isFastForward: Boolean): Color {
    return when {
        fps <= 0.1f -> TextSecondary
        isFastForward && fps >= 65f -> NeonCyan
        fps >= 54f -> NeonEmerald
        fps >= 28f -> NeonAmber
        else -> ErrorCoral
    }
}

private fun formatFpsBadge(fps: Float): String {
    return if (fps <= 0.1f) "-- FPS" else String.format(Locale.US, "%.1f FPS", fps)
}

@Composable
private fun InGameQuickMenu(
    gameTitle: String,
    activeCoreName: String,
    fallbackCoreName: String,
    emulationSpeed: EmulationSpeed,
    audioEnabled: Boolean,
    hapticsEnabled: Boolean,
    fpsMonitorEnabled: Boolean,
    videoFilter: VideoFilterOption,
    resolutionProfile: CoreResolutionProfile?,
    selectedResolutionPreset: ResolutionPreset?,
    selectedAspectRatio: AspectRatioOption,
    showAspectRatioOption: Boolean,
    resolutionRestartPending: Boolean,
    showNdsLayoutOption: Boolean,
    ndsScreenLayout: NdsScreenLayout,
    showCitraLayoutOption: Boolean,
    citraScreenLayout: CitraScreenLayout,
    showWiiControllerOption: Boolean,
    wiiControllerMode: WiiControllerMode,
    showTouchControls: Boolean,
    analogAsDpadEnabled: Boolean,
    physicalGamepadConnected: Boolean,
    statusBanner: String,
    slots: List<SaveStateSlotInfo>,
    slotRefreshVersion: Int,
    onResume: () -> Unit,
    onSelectSpeed: (EmulationSpeed) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleHaptics: () -> Unit,
    onToggleFpsMonitor: () -> Unit,
    onSelectVideoFilter: (VideoFilterOption) -> Unit,
    onSelectResolutionPreset: (ResolutionPreset) -> Unit,
    onSelectAspectRatio: (AspectRatioOption) -> Unit,
    onApplyResolutionRestart: () -> Unit,
    onSelectNdsScreenLayout: (NdsScreenLayout) -> Unit,
    onSelectCitraScreenLayout: (CitraScreenLayout) -> Unit,
    onSelectWiiControllerMode: (WiiControllerMode) -> Unit,
    onToggleTouchControls: () -> Unit,
    onToggleAnalogAsDpad: () -> Unit,
    onOpenRemapPanel: () -> Unit,
    onSwitchCore: () -> Unit,
    onResetGame: () -> Unit,
    onSaveSlot: (Int) -> Unit,
    onLoadSlot: (Int) -> Unit,
    onExitGame: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable(onClick = onResume),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(18.dp),
            color = BgCard,
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("MENÚ EN PARTIDA · $activeCoreName", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(gameTitle, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onResume) {
                        Icon(Icons.Default.Close, contentDescription = "Continuar", tint = TextSecondary)
                    }
                }

                if (statusBanner.isNotBlank()) {
                    Text(statusBanner, color = NeonEmerald, fontSize = 12.sp)
                }

                // Acciones rápidas principales arriba (Continuar · Reiniciar · Guardar y salir)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Continuar", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onResetGame,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reiniciar", tint = TextPrimary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Reiniciar", color = TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onExitGame,
                        modifier = Modifier.weight(1.18f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorCoral, contentColor = Color.White)
                    ) {
                        Text("Guardar y salir", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Selector de velocidad (1x / 2x / 3x / 4x / 8x)
                Text("VELOCIDAD (AVANCE RÁPIDO)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EmulationSpeed.entries.forEach { speed ->
                        val selected = emulationSpeed == speed
                        val activeColor = if (speed == EmulationSpeed.X1) NeonCyan else NeonAmber
                        OutlinedButton(
                            onClick = { onSelectSpeed(speed) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, if (selected) activeColor else BorderSubtle)
                        ) {
                            Text(
                                text = speed.label,
                                color = if (selected) activeColor else TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                // Save States (4 slots con miniatura)
                Text("ESTADOS RÁPIDOS (SAVE STATES)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    slots.forEach { slotInfo ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BgCardElevated,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 68.dp, height = 46.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(BgDeep),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (slotInfo.exists && slotInfo.thumbnailFile.exists()) {
                                        val ctx = LocalContext.current
                                        AsyncImage(
                                            model = ImageRequest.Builder(ctx)
                                                .data(slotInfo.thumbnailFile)
                                                .memoryCacheKey("${slotInfo.thumbnailFile.absolutePath}:$slotRefreshVersion")
                                                .diskCacheKey("${slotInfo.thumbnailFile.absolutePath}:$slotRefreshVersion")
                                                .build(),
                                            contentDescription = "Slot ${slotInfo.slot}",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Text("Slot ${slotInfo.slot}", color = TextSecondary, fontSize = 10.sp)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Slot ${slotInfo.slot}", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (slotInfo.exists) {
                                            SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(slotInfo.updatedAtMs))
                                        } else {
                                            "Vacío"
                                        },
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Button(
                                    onClick = { onSaveSlot(slotInfo.slot) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Guardar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { onLoadSlot(slotInfo.slot) },
                                    enabled = slotInfo.exists,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    border = BorderStroke(1.dp, if (slotInfo.exists) NeonEmerald else BorderSubtle)
                                ) {
                                    Text("Cargar", color = if (slotInfo.exists) NeonEmerald else TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                // Opciones básicas (grilla 2x2: Audio · Monitor FPS · Táctil · Háptica)
                Text("OPCIONES", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleAudio,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (audioEnabled) NeonCyan.copy(alpha = 0.55f) else BorderSubtle)
                    ) {
                        Icon(
                            if (audioEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = null,
                            tint = if (audioEnabled) NeonCyan else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (audioEnabled) "Audio ON" else "Silencio", color = TextPrimary, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onToggleFpsMonitor,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (fpsMonitorEnabled) NeonEmerald.copy(alpha = 0.75f) else BorderSubtle)
                    ) {
                        Text(
                            if (fpsMonitorEnabled) "Monitor FPS: ON" else "Monitor FPS: OFF",
                            color = if (fpsMonitorEnabled) NeonEmerald else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (fpsMonitorEnabled) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleTouchControls,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Icon(Icons.Default.Gamepad, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (showTouchControls) "Táctil ON" else "Táctil OFF",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onToggleHaptics,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text(
                            if (hapticsEnabled) "Háptica ON" else "Háptica OFF",
                            color = if (hapticsEnabled) NeonCyan else TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                if (resolutionProfile != null && selectedResolutionPreset != null) {
                    Text(
                        text = "RESOLUCIÓN INTERNA · ${selectedResolutionPreset.detail.uppercase(Locale.getDefault())}",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val resolutionRows = if (resolutionProfile.presets.size > 4) {
                        resolutionProfile.presets.chunked(3)
                    } else {
                        listOf(resolutionProfile.presets)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        resolutionRows.forEach { rowPresets ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowPresets.forEach { preset ->
                                    val selected = selectedResolutionPreset.id == preset.id
                                    OutlinedButton(
                                        onClick = { onSelectResolutionPreset(preset) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                        border = BorderStroke(1.dp, if (selected) NeonEmerald else BorderSubtle)
                                    ) {
                                        Text(
                                            text = preset.label,
                                            color = if (selected) NeonEmerald else TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (resolutionRestartPending) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF2B200E),
                            border = BorderStroke(1.dp, NeonAmber.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${resolutionProfile.displayName} requiere reiniciar el core para aplicar ${selectedResolutionPreset.detail}.",
                                    color = NeonAmber,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = onApplyResolutionRestart,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color(0xFF1A1202))
                                ) {
                                    Text("Aplicar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Text(
                            text = if (resolutionProfile.requiresRestart) {
                                "Se guarda automáticamente para ${resolutionProfile.displayName} (se aplica al reiniciar)."
                            } else {
                                "Se aplica en vivo y se recuerda para ${resolutionProfile.displayName}."
                            },
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    if (showAspectRatioOption) {
                        Text(
                            text = "RELACIÓN DE ASPECTO",
                            color = NeonCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AspectRatioOption.entries.forEach { option ->
                                val selected = selectedAspectRatio == option
                                OutlinedButton(
                                    onClick = { onSelectAspectRatio(option) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                    border = BorderStroke(1.dp, if (selected) NeonEmerald else BorderSubtle)
                                ) {
                                    Text(
                                        text = option.label,
                                        color = if (selected) NeonEmerald else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Se aplica en vivo. Las opciones forzadas estiran la imagen; no amplían la vista del juego.",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
                if (physicalGamepadConnected) {
                    Text(
                        "Mando físico detectado: controles táctiles ocultos automáticamente (puedes reactivarlos con Táctil ON).",
                        color = NeonEmerald,
                        fontSize = 11.sp
                    )
                }

                OutlinedButton(
                    onClick = onToggleAnalogAsDpad,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, if (analogAsDpadEnabled) NeonEmerald.copy(alpha = 0.65f) else BorderSubtle)
                ) {
                    Text(
                        if (analogAsDpadEnabled) "Análogos como cruceta: ON" else "Análogos como cruceta: OFF",
                        color = if (analogAsDpadEnabled) NeonEmerald else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onOpenRemapPanel,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Default.Gamepad, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Remapear botones de mando físico",
                        color = NeonCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoFilterOption.entries.forEach { opt ->
                        val selected = videoFilter == opt
                        OutlinedButton(
                            onClick = { onSelectVideoFilter(opt) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, if (selected) NeonCyan else BorderSubtle)
                        ) {
                            Text(opt.label, color = if (selected) NeonCyan else TextSecondary, fontSize = 11.sp)
                        }
                    }
                }

                if (showNdsLayoutOption) {
                    Text("PANTALLA NINTENDO DS (TÁCTIL ACTIVO)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NdsScreenLayout.entries.forEach { layout ->
                            val selected = ndsScreenLayout == layout
                            OutlinedButton(
                                onClick = { onSelectNdsScreenLayout(layout) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, if (selected) NeonEmerald else BorderSubtle)
                            ) {
                                Text(
                                    text = layout.label,
                                    color = if (selected) NeonEmerald else TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showCitraLayoutOption) {
                    Text("PANTALLA NINTENDO 3DS (TÁCTIL ACTIVO)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CitraScreenLayout.entries.forEach { layout ->
                            val selected = citraScreenLayout == layout
                            OutlinedButton(
                                onClick = { onSelectCitraScreenLayout(layout) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, if (selected) NeonEmerald else BorderSubtle)
                            ) {
                                Text(
                                    text = layout.label,
                                    color = if (selected) NeonEmerald else TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showWiiControllerOption) {
                    Text("CONTROL NINTENDO WII (PUERTO 1)", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WiiControllerMode.entries.forEach { mode ->
                            val selected = wiiControllerMode == mode
                            OutlinedButton(
                                onClick = { onSelectWiiControllerMode(mode) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp),
                                border = BorderStroke(1.dp, if (selected) NeonEmerald else BorderSubtle)
                            ) {
                                Text(
                                    text = mode.label,
                                    color = if (selected) NeonEmerald else TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (fallbackCoreName.isNotBlank()) {
                    OutlinedButton(
                        onClick = onSwitchCore,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, NeonAmber.copy(alpha = 0.75f))
                    ) {
                        Text(
                            "Cambiar core alternativo → $fallbackCoreName",
                            color = NeonAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
