package com.vickymianbox.rommanager.player

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.ViewportAlignment
import com.vickymianbox.rommanager.VickymianBoxApplication
import com.vickymianbox.rommanager.analytics.AnalyticsClient
import com.vickymianbox.rommanager.emulator.GamepadLayoutFactory
import com.vickymianbox.rommanager.emulator.GamepadLayoutProfile
import com.vickymianbox.rommanager.emulator.SaveStateManager
import com.vickymianbox.rommanager.emulator.SaveStateSlotInfo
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
    private var physicalGamepadDetected by mutableStateOf(false)
    private var showTouchControls by mutableStateOf(true)
    private var framesRendered by mutableIntStateOf(0)
    private var firstFrameLogged = false
    private var sessionStartedAtMs = 0L
    private var playEndTracked = false
    private var fatalError by mutableStateOf("")
    private var statusToast by mutableStateOf("")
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

        layoutProfile = GamepadLayoutFactory.forConsole(consoleId)
        saveManager = SaveStateManager(
            savesDir = File(savesDirPath),
            statesDir = File(statesDirPath),
            logsDir = File(logsDirPath),
            romFilename = File(romPath).name.ifBlank { gameTitle }
        )
        sessionLogFile = saveManager.createSessionLogFile(consoleId)
        saveSlots = saveManager.listSlots()

        inputManager = getSystemService(Context.INPUT_SERVICE) as? InputManager
        physicalGamepadDetected = GamepadLayoutFactory.hasPhysicalGamepadConnected()
        inputManager?.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))

        logSession("Starting session: console=$consoleId title='$gameTitle' core=$coreLibrary rom=$romPath")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fatalError.isNotEmpty()) {
                    finish()
                } else {
                    updateMenuState(!menuOpen)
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
            logSession("ERROR: ROM not found at $romPath")
        } else if (coreLibrary.isBlank() || !coreFile.exists()) {
            fatalError = "No se encontró el core nativo '$coreLibrary' en este APK (${applicationInfo.nativeLibraryDir}).\nEjecuta 'npm run fetch:cores' y recompila la APK."
            logSession("ERROR: Core library not found: ${coreFile.absolutePath}")
        } else {
            val existingSrm = saveManager.readSrmBytes()
            if (existingSrm != null) {
                logSession("Loaded SRAM (${existingSrm.size} bytes) from ${saveManager.srmFile().absolutePath}")
            }

            val data = GLRetroViewData(this).apply {
                coreFilePath = coreFile.absolutePath
                gameFilePath = romFile.absolutePath
                systemDirectory = File(biosDirPath).apply { mkdirs() }.absolutePath
                savesDirectory = saveManager.savesDir.absolutePath
                saveRAMState = existingSrm
                variables = defaultCoreVariables(coreLibrary)
                shader = ShaderConfig.Sharp
                viewportAlignment = ViewportAlignment.CENTER
                preferLowLatencyAudio = true
                rumbleEventsEnabled = true
            }

            val view = GLRetroView(this, data).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            }
            retroView = view
            lifecycle.addObserver(view)
            root.addView(view)

            lifecycleScope.launch {
                view.getGLRetroEvents().collect { event ->
                    when (event) {
                        GLRetroView.GLRetroEvents.SurfaceCreated -> {
                            logSession("GLRetroView surface created")
                        }
                        GLRetroView.GLRetroEvents.FrameRendered -> {
                            framesRendered++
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
                        physicalGamepadConnected = physicalGamepadDetected,
                        menuOpen = menuOpen,
                        emulationSpeed = emulationSpeed,
                        audioEnabled = audioEnabled,
                        hapticsEnabled = hapticsEnabled,
                        videoFilter = videoFilter,
                        framesRendered = framesRendered,
                        fatalError = fatalError,
                        statusBanner = statusToast,
                        slots = saveSlots,
                        slotRefreshVersion = slotRefreshVersion,
                        onOpenMenu = { updateMenuState(true) },
                        onCloseMenu = { updateMenuState(false) },
                        onCycleSpeed = ::cycleEmulationSpeed,
                        onSelectSpeed = ::selectEmulationSpeed,
                        onToggleAudio = ::toggleAudio,
                        onToggleHaptics = { hapticsEnabled = !hapticsEnabled },
                        onSelectVideoFilter = ::selectVideoFilter,
                        onToggleTouchControls = { showTouchControls = !showTouchControls },
                        onSwitchCore = ::switchToFallbackCore,
                        onViewportChange = { rect ->
                            if (framesRendered > 0) {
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
        physicalGamepadDetected = GamepadLayoutFactory.hasPhysicalGamepadConnected()
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        physicalGamepadDetected = GamepadLayoutFactory.hasPhysicalGamepadConnected()
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        physicalGamepadDetected = GamepadLayoutFactory.hasPhysicalGamepadConnected()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val view = retroView
        if (view != null && !menuOpen && fatalError.isEmpty()) {
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
                if (event.action == KeyEvent.ACTION_UP) updateMenuState(true)
                return true
            }
            val mapped = mapPhysicalOrKeyboardKey(event.keyCode)
            if (mapped != null) {
                if (event.repeatCount == 0) {
                    val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
                    view.sendKeyEvent(event.action, mapped, port)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val view = retroView
        if (view != null && !menuOpen && fatalError.isEmpty()) {
            if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
                val port = ((event.device?.controllerNumber ?: 1) - 1).coerceAtLeast(0)
                view.sendMotionEvent(
                    GLRetroView.MOTION_SOURCE_DPAD,
                    event.getAxisValue(MotionEvent.AXIS_HAT_X),
                    event.getAxisValue(MotionEvent.AXIS_HAT_Y),
                    port
                )
                view.sendMotionEvent(
                    GLRetroView.MOTION_SOURCE_ANALOG_LEFT,
                    event.getAxisValue(MotionEvent.AXIS_X),
                    event.getAxisValue(MotionEvent.AXIS_Y),
                    port
                )
                view.sendMotionEvent(
                    GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
                    event.getAxisValue(MotionEvent.AXIS_Z),
                    event.getAxisValue(MotionEvent.AXIS_RZ),
                    port
                )
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun mapPhysicalOrKeyboardKey(keyCode: Int): Int? {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR -> keyCode
            // Teclado físico / emulador para pruebas rápidas
            KeyEvent.KEYCODE_Z -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_X -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_A -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_S -> KeyEvent.KEYCODE_BUTTON_X
            KeyEvent.KEYCODE_Q -> KeyEvent.KEYCODE_BUTTON_L1
            KeyEvent.KEYCODE_W -> KeyEvent.KEYCODE_BUTTON_R1
            KeyEvent.KEYCODE_ENTER -> KeyEvent.KEYCODE_BUTTON_START
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyEvent.KEYCODE_BUTTON_SELECT
            else -> null
        }
    }

    private fun updateMenuState(open: Boolean) {
        if (open) {
            saveSlots = saveManager.listSlots()
            menuOpen = true
            retroView?.frameSpeed = 0
            retroView?.audioEnabled = false
        } else {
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

    private fun selectVideoFilter(option: VideoFilterOption) {
        videoFilter = option
        retroView?.shader = when (option) {
            VideoFilterOption.SHARP -> ShaderConfig.Sharp
            VideoFilterOption.DEFAULT -> ShaderConfig.Default
            VideoFilterOption.CRT -> ShaderConfig.CRT
            VideoFilterOption.LCD -> ShaderConfig.LCD
        }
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
        if (framesRendered <= 0) return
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
            if (view != null && framesRendered > 0) {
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
                logsDir = logsDirPath
            )
            pendingCoreSwitchIntent = relaunch
            finish()
        }
    }

    private fun saveSrmAndExit() {
        val view = retroView
        if (view == null || framesRendered <= 0) {
            finish()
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
            finish()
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
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun logSession(line: String) {
        val file = sessionLogFile ?: return
        runCatching {
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            file.appendText("[$ts] $line\n", Charsets.UTF_8)
        }
    }

    private fun describeRetroError(code: Int): String {
        return when (code) {
            GLRetroView.ERROR_LOAD_LIBRARY -> "No se pudo cargar la librería nativa del core ($coreLibrary)."
            GLRetroView.ERROR_LOAD_GAME -> "El core no pudo abrir este ROM. Verifica extensión o BIOS requerida."
            GLRetroView.ERROR_GL_NOT_COMPATIBLE -> "Tu dispositivo no soporta la versión OpenGL ES requerida por este core."
            GLRetroView.ERROR_SERIALIZATION -> "Error al serializar o restaurar el estado del juego."
            else -> "Error del motor Libretro (código $code)."
        }
    }

    companion object {
        private const val TAG = "VickymianPlayer"
        @Volatile
        private var pendingCoreSwitchIntent: Intent? = null
        private const val EXTRA_ROM_PATH = "extra_rom_path"
        private const val EXTRA_CONSOLE_ID = "extra_console_id"
        private const val EXTRA_GAME_TITLE = "extra_game_title"
        private const val EXTRA_CORE_LIBRARY = "extra_core_library"
        private const val EXTRA_FALLBACK_CORE_LIBRARY = "extra_fallback_core_library"
        private const val EXTRA_BIOS_DIR = "extra_bios_dir"
        private const val EXTRA_SAVES_DIR = "extra_saves_dir"
        private const val EXTRA_STATES_DIR = "extra_states_dir"
        private const val EXTRA_LOGS_DIR = "extra_logs_dir"

        fun defaultCoreVariables(coreLibrary: String): Array<Variable> {
            return when {
                coreLibrary.contains("mame2003_plus", ignoreCase = true) -> arrayOf(
                    Variable("mame2003-plus_skip_disclaimer", "enabled"),
                    Variable("mame2003-plus_skip_warnings", "enabled")
                )
                else -> emptyArray()
            }
        }

        fun formatCoreDisplayName(coreLibrary: String): String {
            return coreLibrary
                .removePrefix("lib")
                .removeSuffix("_libretro_android.so")
                .replace("mame2003_plus", "MAME 2003+")
                .replace("fbneo", "FBNeo")
                .replace("snes9x", "Snes9x")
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
            logsDir: String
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
    physicalGamepadConnected: Boolean,
    menuOpen: Boolean,
    emulationSpeed: EmulationSpeed,
    audioEnabled: Boolean,
    hapticsEnabled: Boolean,
    videoFilter: VideoFilterOption,
    framesRendered: Int,
    fatalError: String,
    statusBanner: String,
    slots: List<SaveStateSlotInfo>,
    slotRefreshVersion: Int,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onCycleSpeed: () -> Unit,
    onSelectSpeed: (EmulationSpeed) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleHaptics: () -> Unit,
    onSelectVideoFilter: (VideoFilterOption) -> Unit,
    onToggleTouchControls: () -> Unit,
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
    val firstFrameReady = framesRendered > 0

    LaunchedEffect(isLandscape, showTouchControls, firstFrameReady) {
        if (!firstFrameReady) return@LaunchedEffect
        val targetViewport = if (!isLandscape && showTouchControls) {
            // En vertical: área limpia bajo la barra superior y por encima del bloque completo de controles
            val bottomFraction = if (profile.showAnalogStick) 0.51f else 0.56f
            RectF(0f, 0.08f, 1f, bottomFraction)
        } else {
            RectF(0f, 0f, 1f, 1f)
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
                        if (framesRendered > 0) {
                            val isFast = emulationSpeed != EmulationSpeed.X1
                            Text(
                                text = when {
                                    menuOpen -> "PAUSA"
                                    isFast -> emulationSpeed.label
                                    else -> "ON"
                                },
                                color = when {
                                    menuOpen -> NeonMagenta
                                    isFast -> NeonAmber
                                    else -> NeonEmerald
                                },
                                fontSize = 10.sp,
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

        if (menuOpen) {
            InGameQuickMenu(
                gameTitle = gameTitle,
                activeCoreName = activeCoreName,
                fallbackCoreName = fallbackCoreName,
                emulationSpeed = emulationSpeed,
                audioEnabled = audioEnabled,
                hapticsEnabled = hapticsEnabled,
                videoFilter = videoFilter,
                showTouchControls = showTouchControls,
                physicalGamepadConnected = physicalGamepadConnected,
                statusBanner = statusBanner,
                slots = slots,
                slotRefreshVersion = slotRefreshVersion,
                onResume = onCloseMenu,
                onSelectSpeed = onSelectSpeed,
                onToggleAudio = onToggleAudio,
                onToggleHaptics = onToggleHaptics,
                onSelectVideoFilter = onSelectVideoFilter,
                onToggleTouchControls = onToggleTouchControls,
                onSwitchCore = onSwitchCore,
                onResetGame = onResetGame,
                onSaveSlot = onSaveSlot,
                onLoadSlot = onLoadSlot,
                onExitGame = onExitGame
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

@Composable
private fun InGameQuickMenu(
    gameTitle: String,
    activeCoreName: String,
    fallbackCoreName: String,
    emulationSpeed: EmulationSpeed,
    audioEnabled: Boolean,
    hapticsEnabled: Boolean,
    videoFilter: VideoFilterOption,
    showTouchControls: Boolean,
    physicalGamepadConnected: Boolean,
    statusBanner: String,
    slots: List<SaveStateSlotInfo>,
    slotRefreshVersion: Int,
    onResume: () -> Unit,
    onSelectSpeed: (EmulationSpeed) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleHaptics: () -> Unit,
    onSelectVideoFilter: (VideoFilterOption) -> Unit,
    onToggleTouchControls: () -> Unit,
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

                // Acciones rápidas
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("Continuar", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onResetGame,
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reiniciar", tint = TextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reiniciar", color = TextPrimary, fontSize = 12.sp)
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

                // Opciones básicas
                Text("OPCIONES", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleAudio,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle)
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
                if (physicalGamepadConnected) {
                    Text(
                        "Mando físico detectado (puedes ocultar los botones táctiles con el botón Táctil OFF).",
                        color = NeonEmerald,
                        fontSize = 11.sp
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

                Button(
                    onClick = onExitGame,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorCoral, contentColor = Color.White)
                ) {
                    Text("Guardar partida (.srm) y salir", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
