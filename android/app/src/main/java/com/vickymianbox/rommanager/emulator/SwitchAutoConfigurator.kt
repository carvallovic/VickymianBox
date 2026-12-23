package com.vickymianbox.rommanager.emulator

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

data class SwitchSetupProgress(
    val stepTitle: String,
    val detail: String = "",
    val progressFraction: Float? = null
)

data class SwitchSetupSummary(
    val keysInstalled: Int,
    val firmwareFilesInstalled: Int,
    val firmwareFilesSkipped: Int,
    val turnipDriverInstalled: Boolean,
    val turnipDriverName: String,
    val gameDirConfigured: Boolean,
    val positionalGamepadName: String,
    val spanishConfigured: Boolean
)

data class EdenGamepadSpec(
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val hasHatAxes: Boolean,
    val hasLTriggerAxis: Boolean,
    val hasRTriggerAxis: Boolean,
    val hasRxRyAxes: Boolean,
    val hasZRzAxes: Boolean
) {
    val guid: String
        get() = formatEdenGuid(productId = productId, vendorId = vendorId)

    companion object {
        fun formatEdenGuid(productId: Int, vendorId: Int): String =
            String.format(Locale.US, "%016x%016x", productId, vendorId)
    }
}

data class AdrenoDeviceInfo(
    val socManufacturer: String,
    val socModel: String,
    val hardware: String,
    val gpuModel: String,
    val supportsTurnipAdreno6xx7xx: Boolean
)

/**
 * Configurador automático de Nintendo Switch (Eden / Citron / Sudachi / Yuzu) usando el
 * `DocumentsProvider` oficial (`<paquete>.user`) que el propio emulador expone en Android SAF.
 *
 * El usuario únicamente autoriza una vez la carpeta del emulador ("USAR ESTA CARPETA" → "PERMITIR")
 * y VickymianBox descarga desde Cloudflare R2 e instala automáticamente:
 * 1. `keys/prod.keys` y `keys/title.keys`
 * 2. Todos los `.nca` de `Firmware 22.5.0.zip` en `nand/system/Contents/registered/`
 * 3. Driver GPU **Mesa Turnip v26.0.0 - R8** en `gpu_drivers/` (solo en dispositivos Qualcomm Adreno 6xx/7xx)
 *    limpiando cachés de shaders viejos del driver stock Qualcomm
 * 4. `config/config.ini`: idioma Español (`language_index=5`), región USA, `first_launch=false`,
 *    `[GpuDriver] driver_path=...` y carpeta de ROMs por defecto `[UI] Paths\gamedirs\...`
 */
object SwitchAutoConfigurator {
    /**
     * Versión del esquema de auto-configuración de Switch. Al subirla (p. ej. al añadir Turnip,
     * carpeta de ROMs o correcciones de `config.ini`), VickymianBox re-aplica la configuración
     * automáticamente al siguiente ▶ Jugar sin pedir volver a autorizar la carpeta.
     */
    const val CONFIG_SCHEMA_VERSION = 4
    private const val ROOT_ID = "root"
    private const val NINTENDO_VENDOR_ID = 0x057E
    private const val BUFFER_SIZE = 128 * 1024
    private const val MIN_FIRMWARE_NCA_COUNT = 50
    const val TURNIP_DRIVER_FILENAME = "Turnip_v26.0.0_R8.zip"
    const val TURNIP_DRIVER_DISPLAY_NAME = "Mesa Turnip v26.0.0-R8"
    private const val DEFAULT_PROD_KEYS_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/prod.keys"
    private const val DEFAULT_TITLE_KEYS_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/title.keys"
    private const val DEFAULT_FIRMWARE_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/firmware.zip"
    private const val DEFAULT_TURNIP_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/turnip_driver.zip"
    private const val DEFAULT_TURNIP_SHA256 = "e634db0f929e2205e95511c769071817d0390180ec72c8e690bc76375e813715"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun documentProviderAuthority(packageName: String): String = "${packageName.trim()}.user"

    fun buildInitialTreeUri(packageName: String): Uri {
        return DocumentsContract.buildRootUri(documentProviderAuthority(packageName), ROOT_ID)
    }

    fun isMatchingEmulatorTreeUri(treeUri: Uri, installedPackage: String): Boolean {
        val auth = treeUri.authority.orEmpty().lowercase()
        val expected = documentProviderAuthority(installedPackage).lowercase()
        if (auth == expected) return true
        return auth.endsWith(".user") && StandaloneEmulatorLauncher.isYuzuFamilyPackage(auth.removeSuffix(".user"))
    }

    internal fun isRootDocumentId(treeDocId: String?): Boolean {
        if (treeDocId.isNullOrBlank()) return false
        return treeDocId.trim().trimEnd('/').equals(ROOT_ID, ignoreCase = true)
    }

    fun isRootEmulatorTreeUri(treeUri: Uri): Boolean {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        return isRootDocumentId(docId)
    }

    fun extractTreeSubfolder(treeUri: Uri): String? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()?.trim() ?: return null
        if (isRootDocumentId(docId)) return null
        return docId.removePrefix("root/").removePrefix("root").trim('/').ifBlank { docId }
    }

    fun supportsAutomaticProvisioning(packageName: String): Boolean {
        return StandaloneEmulatorLauncher.isYuzuFamilyPackage(packageName)
    }

    fun detectDeviceGpuInfo(): AdrenoDeviceInfo {
        val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.orEmpty() else ""
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        val hw = Build.HARDWARE.orEmpty()
        val gpuModel = runCatching {
            val f = File("/sys/class/kgsl/kgsl-3d0/gpu_model")
            if (f.exists() && f.canRead()) f.readText(Charsets.UTF_8).trim() else ""
        }.getOrDefault("")
        val compatible = isTurnipAdreno6xxOr7xx(
            socManufacturer = socMfg,
            socModel = socModel,
            hardware = hw,
            gpuModel = gpuModel
        )
        return AdrenoDeviceInfo(
            socManufacturer = socMfg,
            socModel = socModel,
            hardware = hw,
            gpuModel = gpuModel,
            supportsTurnipAdreno6xx7xx = compatible
        )
    }

    internal fun isTurnipAdreno6xxOr7xx(
        socManufacturer: String,
        socModel: String,
        hardware: String,
        gpuModel: String
    ): Boolean {
        val mfg = socManufacturer.trim().lowercase()
        val model = socModel.trim().lowercase()
        val hw = hardware.trim().lowercase()
        val gpu = gpuModel.trim().lowercase()

        // Adreno 8xx (Snapdragon 8 Elite / SM8750 / Adreno 830) requiere build experimental aparte
        if (model.contains("sm8750") ||
            model.contains("qcs8750") ||
            gpu.contains("adreno8") ||
            gpu.contains("adreno 8") ||
            gpu.contains("adreno(tm) 8")
        ) {
            return false
        }

        if (gpu.contains("adreno")) return true
        if (mfg.contains("qti") || mfg.contains("qualcomm")) return true
        if (hw.contains("qcom") || hw.contains("qualcomm") || hw == "kalama" || hw == "taro" || hw == "lahaina" || hw == "kona" || hw == "pineapple") {
            return true
        }
        if (model.startsWith("qcs") || model.startsWith("sm8") || model.startsWith("sm7") || model.startsWith("sm6") || model.startsWith("sdm") || model.startsWith("msm")) {
            return true
        }
        return false
    }

    fun detectPrimaryPhysicalGamepad(): EdenGamepadSpec? {
        val controllerButtons = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT
        )
        val controllerAxes = intArrayOf(
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RX,
            MotionEvent.AXIS_RY,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_HAT_X,
            MotionEvent.AXIS_HAT_Y,
            MotionEvent.AXIS_LTRIGGER,
            MotionEvent.AXIS_RTRIGGER
        )
        for (deviceId in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(deviceId) ?: continue
            if (device.isVirtual) continue
            val sources = device.sources
            val isController =
                (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isController) continue

            val axes = device.motionRanges.map { it.axis }.toSet()
            val hasButtons = runCatching { device.hasKeys(*controllerButtons).any { it } }.getOrDefault(false)
            val hasAxes = axes.any { it in controllerAxes }
            if (!hasButtons && !hasAxes) continue

            return EdenGamepadSpec(
                name = device.name.orEmpty().ifBlank { "Gamepad" },
                vendorId = device.vendorId,
                productId = device.productId,
                hasHatAxes = MotionEvent.AXIS_HAT_X in axes && MotionEvent.AXIS_HAT_Y in axes,
                hasLTriggerAxis = MotionEvent.AXIS_LTRIGGER in axes,
                hasRTriggerAxis = MotionEvent.AXIS_RTRIGGER in axes,
                hasRxRyAxes = MotionEvent.AXIS_RX in axes && MotionEvent.AXIS_RY in axes,
                hasZRzAxes = MotionEvent.AXIS_Z in axes && MotionEvent.AXIS_RZ in axes
            )
        }
        return null
    }

    /**
     * Genera las claves `[Controls]` de Eden para `player_0` mapeando los botones faciales por
     * **posición física original de Nintendo Switch** (Derecha = A, Abajo = B, Arriba = X, Izquierda = Y),
     * en lugar del mapeo por nombre que Eden aplica por defecto en mandos Xbox/Android/Odin 2.
     */
    internal fun buildPositionalSwitchControlsEntries(pad: EdenGamepadSpec): LinkedHashMap<String, String> {
        val safeDisplay = pad.name.replace(Regex("[,:\"]"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { "Gamepad" }
        val guid = pad.guid

        fun btnParam(keyCode: Int): String =
            "\"button:$keyCode,display:$safeDisplay,engine:android,guid:$guid,port:0\""

        fun axisBtnParam(axis: Int, invertMinus: Boolean): String {
            val inv = if (invertMinus) "-" else "+"
            return "\"axis:$axis,display:$safeDisplay,engine:android,guid:$guid,invert:$inv,port:0,threshold:0.5\""
        }

        fun stickParam(axisX: Int, axisY: Int): String =
            "\"axis_x:$axisX,axis_y:$axisY,display:$safeDisplay,engine:android,guid:$guid,invert_x:+,invert_y:-,offset_x:0,offset_y:0,port:0\""

        val isNativeNintendo = pad.vendorId == NINTENDO_VENDOR_ID
        val codeA = if (isNativeNintendo) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        val codeB = if (isNativeNintendo) KeyEvent.KEYCODE_BUTTON_B else KeyEvent.KEYCODE_BUTTON_A
        val codeX = if (isNativeNintendo) KeyEvent.KEYCODE_BUTTON_X else KeyEvent.KEYCODE_BUTTON_Y
        val codeY = if (isNativeNintendo) KeyEvent.KEYCODE_BUTTON_Y else KeyEvent.KEYCODE_BUTTON_X

        val out = linkedMapOf<String, String>()
        fun putSetting(key: String, value: String) {
            out[key] = value
            out["$key\\default"] = "false"
        }

        putSetting("player_0_connected", "true")
        putSetting("player_0_type", "0")
        putSetting("player_0_button_a", btnParam(codeA))
        putSetting("player_0_button_b", btnParam(codeB))
        putSetting("player_0_button_x", btnParam(codeX))
        putSetting("player_0_button_y", btnParam(codeY))
        putSetting("player_0_button_lstick", btnParam(KeyEvent.KEYCODE_BUTTON_THUMBL))
        putSetting("player_0_button_rstick", btnParam(KeyEvent.KEYCODE_BUTTON_THUMBR))
        putSetting("player_0_button_l", btnParam(KeyEvent.KEYCODE_BUTTON_L1))
        putSetting("player_0_button_r", btnParam(KeyEvent.KEYCODE_BUTTON_R1))
        putSetting(
            "player_0_button_zl",
            if (pad.hasLTriggerAxis) axisBtnParam(MotionEvent.AXIS_LTRIGGER, false)
            else btnParam(KeyEvent.KEYCODE_BUTTON_L2)
        )
        putSetting(
            "player_0_button_zr",
            if (pad.hasRTriggerAxis) axisBtnParam(MotionEvent.AXIS_RTRIGGER, false)
            else btnParam(KeyEvent.KEYCODE_BUTTON_R2)
        )
        putSetting("player_0_button_plus", btnParam(KeyEvent.KEYCODE_BUTTON_START))
        putSetting("player_0_button_minus", btnParam(KeyEvent.KEYCODE_BUTTON_SELECT))

        if (pad.hasHatAxes) {
            putSetting("player_0_button_dleft", axisBtnParam(MotionEvent.AXIS_HAT_X, true))
            putSetting("player_0_button_dup", axisBtnParam(MotionEvent.AXIS_HAT_Y, true))
            putSetting("player_0_button_dright", axisBtnParam(MotionEvent.AXIS_HAT_X, false))
            putSetting("player_0_button_ddown", axisBtnParam(MotionEvent.AXIS_HAT_Y, false))
        } else {
            putSetting("player_0_button_dleft", btnParam(KeyEvent.KEYCODE_DPAD_LEFT))
            putSetting("player_0_button_dup", btnParam(KeyEvent.KEYCODE_DPAD_UP))
            putSetting("player_0_button_dright", btnParam(KeyEvent.KEYCODE_DPAD_RIGHT))
            putSetting("player_0_button_ddown", btnParam(KeyEvent.KEYCODE_DPAD_DOWN))
        }

        putSetting("player_0_lstick", stickParam(MotionEvent.AXIS_X, MotionEvent.AXIS_Y))
        when {
            pad.hasRxRyAxes -> putSetting("player_0_rstick", stickParam(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY))
            pad.hasZRzAxes -> putSetting("player_0_rstick", stickParam(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ))
        }
        return out
    }

    internal fun buildEmulatorDriverFilePath(installedPackage: String, driverFilename: String = TURNIP_DRIVER_FILENAME): String {
        val base = runCatching { Environment.getExternalStorageDirectory().absolutePath }
            .getOrDefault("/storage/emulated/0")
            .trimEnd('/')
        return "$base/Android/data/${installedPackage.trim()}/files/gpu_drivers/$driverFilename"
    }

    suspend fun verifyAlreadyProvisioned(context: Context, treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!isRootEmulatorTreeUri(treeUri)) return@withContext false
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
            if (!root.exists() || !root.canRead()) return@withContext false

            val keysDir = root.findFile("keys") ?: return@withContext false
            val prodKeys = keysDir.findFile("prod.keys") ?: return@withContext false
            if (!prodKeys.exists() || prodKeys.length() < 1024L) return@withContext false

            val registered = root.findFile("nand")
                ?.findFile("system")
                ?.findFile("Contents")
                ?.findFile("registered")
                ?: return@withContext false
            val ncaCount = registered.listFiles().count { f ->
                f.isFile && f.name.orEmpty().endsWith(".nca", ignoreCase = true)
            }
            if (ncaCount < MIN_FIRMWARE_NCA_COUNT) return@withContext false

            if (detectDeviceGpuInfo().supportsTurnipAdreno6xx7xx) {
                val turnipDoc = root.findFile("gpu_drivers")?.findFile(TURNIP_DRIVER_FILENAME)
                if (turnipDoc == null || !turnipDoc.isFile || turnipDoc.length() < 100_000L) {
                    return@withContext false
                }
                val configIni = root.findFile("config")?.findFile("config.ini") ?: return@withContext false
                val iniText = context.contentResolver.openInputStream(configIni.uri)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) }
                    .orEmpty()
                if (!iniText.contains(TURNIP_DRIVER_FILENAME, ignoreCase = true)) {
                    return@withContext false
                }
            }
            true
        }.getOrDefault(false)
    }

    suspend fun collectEdenDiagnostic(
        context: Context,
        treeUri: Uri?,
        installedPackage: String
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val displayName = StandaloneEmulatorLauncher.friendlyEmulatorName(installedPackage, "Eden")
        val appVersion = runCatching {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(installedPackage, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(installedPackage, 0)
            }
            pi.versionName.orEmpty().ifBlank { "?" }
        }.getOrDefault("?")

        val gpuInfo = detectDeviceGpuInfo()
        sb.appendLine("=== Diagnóstico Nintendo Switch ($displayName) ===")
        sb.appendLine("Paquete: $installedPackage (v$appVersion)")
        sb.appendLine(
            "SoC/GPU: mfg=${gpuInfo.socManufacturer.ifBlank { "?" }} model=${gpuInfo.socModel.ifBlank { "?" }} hw=${gpuInfo.hardware.ifBlank { "?" }} gpu=${gpuInfo.gpuModel.ifBlank { "?" }} -> Turnip Adreno: ${if (gpuInfo.supportsTurnipAdreno6xx7xx) "SÍ" else "NO"}"
        )

        if (treeUri == null) {
            sb.appendLine("Carpeta autorizada: NO autorizada todavía.")
            sb.appendLine("Acción: pulsa «Configurar automáticamente» en Ajustes → Nintendo Switch y selecciona la carpeta raíz de $displayName.")
            return@withContext sb.toString().trimEnd()
        }

        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val isRoot = isRootDocumentId(docId)
        sb.appendLine("Tree URI: $treeUri")
        sb.appendLine("DocumentId: '${docId.ifBlank { "?" }}' -> ${if (isRoot) "RAÍZ OK" else "ADVERTENCIA: SUBCARPETA (debe ser raíz 'root/')"}")

        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null || !root.exists() || !root.canRead()) {
            sb.appendLine("Estado SAF: SIN PERMISO DE LECTURA (vuelve a autorizar la carpeta de $displayName).")
            return@withContext sb.toString().trimEnd()
        }

        val rootEntries = runCatching {
            root.listFiles().mapNotNull { f ->
                val n = f.name ?: return@mapNotNull null
                if (f.isDirectory) "$n/" else n
            }.sorted()
        }.getOrDefault(emptyList())
        sb.appendLine("Raíz (${rootEntries.size}): ${rootEntries.take(15).joinToString(", ").ifBlank { "(vacía)" }}")

        val keysDir = root.findFile("keys")
        val prodDoc = keysDir?.findFile("prod.keys")
        val titleDoc = keysDir?.findFile("title.keys")
        sb.appendLine(
            "keys/prod.keys: " + when {
                prodDoc == null || !prodDoc.exists() -> "FALTA"
                prodDoc.length() <= 0L -> "VACÍO (0 B)"
                else -> "OK (${prodDoc.length()} B)"
            }
        )
        sb.appendLine(
            "keys/title.keys: " + when {
                titleDoc == null || !titleDoc.exists() -> "FALTA"
                titleDoc.length() <= 0L -> "VACÍO (0 B)"
                else -> "OK (${titleDoc.length()} B)"
            }
        )

        val registeredDir = root.findFile("nand")?.findFile("system")?.findFile("Contents")?.findFile("registered")
        val ncaCount = runCatching {
            registeredDir?.listFiles()?.count { it.isFile && it.name.orEmpty().endsWith(".nca", ignoreCase = true) } ?: 0
        }.getOrDefault(0)
        sb.appendLine("Firmware (nand/system/Contents/registered): $ncaCount archivos .nca" + if (ncaCount >= MIN_FIRMWARE_NCA_COUNT) " (OK)" else " (INCOMPLETO)")

        val driversDir = root.findFile("gpu_drivers")
        val driverFiles = runCatching {
            driversDir?.listFiles()?.filter { it.isFile }?.map { "${it.name} (${it.length()} B)" }.orEmpty()
        }.getOrDefault(emptyList())
        sb.appendLine("gpu_drivers/: ${if (driverFiles.isEmpty()) "(ninguno)" else driverFiles.joinToString(", ")}")

        val configIni = root.findFile("config")?.findFile("config.ini")
        if (configIni != null && configIni.exists()) {
            sb.appendLine("config/config.ini: OK (${configIni.length()} B)")
            val iniSnippet = runCatching {
                context.contentResolver.openInputStream(configIni.uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readLines()
                        .filter { line ->
                            val t = line.trim()
                            t.startsWith("language_index") ||
                                t.startsWith("region_index") ||
                                t.startsWith("driver_path") ||
                                t.startsWith("first_launch") ||
                                t.startsWith("Paths\\gamedirs") ||
                                t.startsWith("player_0_button_a=") ||
                                t.startsWith("player_0_button_b=") ||
                                t.startsWith("player_0_button_x=") ||
                                t.startsWith("player_0_button_y=")
                        }
                        .take(20)
                }.orEmpty()
            }.getOrDefault(emptyList())
            if (iniSnippet.isNotEmpty()) {
                sb.appendLine("  Ajustes clave:")
                iniSnippet.forEach { sb.appendLine("    $it") }
            }
        } else {
            sb.appendLine("config/config.ini: NO EXISTE")
        }
        val customInis = runCatching {
            root.findFile("config")?.findFile("custom")?.listFiles()?.mapNotNull { it.name }.orEmpty()
        }.getOrDefault(emptyList())
        if (customInis.isNotEmpty()) {
            sb.appendLine("config/custom/: ${customInis.joinToString(", ")}")
        }

        val logDir = root.findFile("log")
        val logFile = logDir?.findFile("eden_log.txt")
            ?: logDir?.findFile("yuzu_log.txt")
            ?: logDir?.listFiles()?.firstOrNull { it.isFile && it.name.orEmpty().endsWith(".txt", ignoreCase = true) }

        if (logFile == null || !logFile.exists()) {
            sb.appendLine()
            sb.appendLine("Log de $displayName: aún no existe log/eden_log.txt (abre un juego una vez para generarlo).")
        } else {
            val allLines = readTailLinesFromDocument(context, logFile.uri, maxBytes = 96 * 1024)
            sb.appendLine()
            sb.appendLine("--- ${logFile.name} (${logFile.length()} B) ---")
            val highlights = allLines.filter { line ->
                line.contains("<Error>", ignoreCase = true) ||
                    line.contains("<Critical>", ignoreCase = true) ||
                    line.contains("FileUtil", ignoreCase = true) ||
                    line.contains("Failed", ignoreCase = true) ||
                    line.contains("Driver:", ignoreCase = true) ||
                    line.contains("Installed firmware", ignoreCase = true) ||
                    line.contains("Loading ", ignoreCase = true) ||
                    line.contains("prod.keys", ignoreCase = true)
            }.takeLast(18)
            if (highlights.isNotEmpty()) {
                sb.appendLine("[Líneas relevantes / errores]")
                highlights.forEach { sb.appendLine(it.take(220)) }
                sb.appendLine()
            }
            sb.appendLine("[Últimas líneas del log]")
            allLines.takeLast(25).forEach { sb.appendLine(it.take(220)) }
        }

        sb.toString().trimEnd()
    }

    private fun readTailLinesFromDocument(context: Context, uri: Uri, maxBytes: Int): List<String> {
        return runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val all = input.readBytes()
                if (all.size <= maxBytes) all else all.copyOfRange(all.size - maxBytes, all.size)
            } ?: return@runCatching emptyList()
            rawBytes.toString(Charsets.UTF_8)
                .replace("\r\n", "\n")
                .split("\n")
                .filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    suspend fun configureEmulatorFromR2(
        context: Context,
        treeUri: Uri,
        installedPackage: String,
        switchRomsTreeUri: String?,
        biosRepository: BiosRepository,
        tempCacheDir: File,
        onProgress: (SwitchSetupProgress) -> Unit
    ): SwitchSetupSummary = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("No se pudo abrir la carpeta autorizada del emulador.")
        if (!root.exists() || !root.canWrite()) {
            throw IllegalStateException("No hay permisos de escritura sobre la carpeta de Eden. Vuelve a autorizarla.")
        }

        onProgress(SwitchSetupProgress("Consultando archivos de Switch en R2…", progressFraction = 0.02f))
        val manifest = runCatching { biosRepository.fetchManifest(forceRefresh = true) }.getOrNull()

        val prodItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "prod.keys") }
        val titleItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "title.keys") }
        val fwItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "firmware.zip") }
        val turnipItem = manifest?.let { BiosRepository.findManifestItem(it, "switch", "turnip_driver.zip") }

        val prodUrl = prodItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_PROD_KEYS_URL
        val titleUrl = titleItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE_KEYS_URL
        val fwUrl = fwItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_FIRMWARE_URL
        val turnipUrl = turnipItem?.url?.takeIf { it.isNotBlank() } ?: DEFAULT_TURNIP_URL
        val turnipSha = turnipItem?.sha256?.takeIf { it.isNotBlank() } ?: DEFAULT_TURNIP_SHA256

        // 1. Instalar keys/prod.keys y keys/title.keys
        onProgress(SwitchSetupProgress("Instalando claves de descifrado (prod.keys)…", progressFraction = 0.05f))
        val keysDir = ensureDirectory(root, "keys")
        val prodBytes = downloadSmallBytes(prodUrl, prodItem?.sha256.orEmpty())
        writeDocumentBytes(context, keysDir, "prod.keys", "application/octet-stream", prodBytes)
        var keysInstalled = 1

        runCatching {
            val titleBytes = downloadSmallBytes(titleUrl, titleItem?.sha256.orEmpty())
            if (titleBytes.isNotEmpty()) {
                writeDocumentBytes(context, keysDir, "title.keys", "application/octet-stream", titleBytes)
                keysInstalled++
            }
        }

        // 2 & 3. Instalar Firmware 22.5.0 en nand/system/Contents/registered/ (omitir descarga de 325 MB si ya está completo)
        val nandDir = ensureDirectory(root, "nand")
        val systemDir = ensureDirectory(nandDir, "system")
        val contentsDir = ensureDirectory(systemDir, "Contents")
        val registeredDir = ensureDirectory(contentsDir, "registered")
        val existingFiles = registeredDir.listFiles()
            .mapNotNull { doc -> doc.name?.let { it to doc } }
            .toMap()
            .toMutableMap()
        val existingValidNcaCount = existingFiles.values.count { doc ->
            doc.isFile && doc.name.orEmpty().endsWith(".nca", ignoreCase = true) && doc.length() > 0L
        }

        tempCacheDir.mkdirs()
        val tempFwZip = File(tempCacheDir, "switch_firmware_setup.zip")
        try {
            var installedCount = 0
            var skippedCount = 0

            if (existingValidNcaCount >= 230) {
                skippedCount = existingValidNcaCount
                onProgress(
                    SwitchSetupProgress(
                        stepTitle = "Firmware Switch 22.5.0 ya instalado ($existingValidNcaCount archivos)",
                        detail = "Saltando re-descarga de 325 MB…",
                        progressFraction = 0.85f
                    )
                )
            } else {
                downloadFileWithProgress(
                    url = fwUrl,
                    expectedSha256 = fwItem?.sha256.orEmpty(),
                    targetFile = tempFwZip
                ) { downloaded, total ->
                    val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                    val overall = if (pct != null) 0.07f + (pct * 0.38f) else null
                    val mbDone = downloaded / (1024.0 * 1024.0)
                    val mbTotal = if (total > 0L) total / (1024.0 * 1024.0) else 0.0
                    val detail = if (mbTotal > 0.0) {
                        String.format("%.1f MB / %.1f MB", mbDone, mbTotal)
                    } else {
                        String.format("%.1f MB descargados", mbDone)
                    }
                    onProgress(
                        SwitchSetupProgress(
                            stepTitle = "Descargando Firmware Switch 22.5.0…",
                            detail = detail,
                            progressFraction = overall
                        )
                    )
                }

                onProgress(
                    SwitchSetupProgress(
                        stepTitle = "Preparando NAND de Eden…",
                        detail = "nand/system/Contents/registered/",
                        progressFraction = 0.47f
                    )
                )

                ZipFile(tempFwZip).use { zip ->
                    val ncaEntries = zip.entries().toList().filter { entry ->
                        !entry.isDirectory &&
                            entry.name.substringAfterLast('/').substringAfterLast('\\')
                                .endsWith(".nca", ignoreCase = true)
                    }
                    if (ncaEntries.isEmpty()) {
                        throw IllegalStateException("El archivo firmware.zip no contiene archivos .nca válidos.")
                    }

                    val totalEntries = ncaEntries.size
                    val buffer = ByteArray(BUFFER_SIZE)

                    ncaEntries.forEachIndexed { idx, entry ->
                        coroutineContext.ensureActive()
                        val filename = entry.name.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (filename.isEmpty() || filename.contains("..")) return@forEachIndexed

                        val fraction = 0.47f + ((idx + 1).toFloat() / totalEntries.toFloat()) * 0.39f
                        onProgress(
                            SwitchSetupProgress(
                                stepTitle = "Instalando Firmware 22.5.0 en Eden…",
                                detail = "${idx + 1} / $totalEntries archivos del sistema",
                                progressFraction = fraction
                            )
                        )

                        val existing = existingFiles[filename]
                        if (existing != null && existing.isFile && entry.size > 0L && existing.length() == entry.size) {
                            skippedCount++
                            return@forEachIndexed
                        }
                        existing?.delete()

                        val targetDoc = registeredDir.createFile("application/octet-stream", filename)
                            ?: throw IOException("No se pudo crear $filename dentro de Eden.")
                        val outStream = context.contentResolver.openOutputStream(targetDoc.uri, "w")
                            ?: throw IOException("No se pudo escribir $filename dentro de Eden.")

                        outStream.buffered(BUFFER_SIZE).use { out ->
                            BufferedInputStream(zip.getInputStream(entry), BUFFER_SIZE).use { input ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                            }
                        }
                        existingFiles[filename] = targetDoc
                        installedCount++
                    }
                }
            }

            // 4. Instalar Driver GPU Mesa Turnip v26.0.0-R8 en Qualcomm Adreno 6xx/7xx (Odin 2 / Snapdragon)
            val gpuInfo = detectDeviceGpuInfo()
            var turnipInstalled = false
            var driverPathForIni: String? = null
            if (gpuInfo.supportsTurnipAdreno6xx7xx) {
                onProgress(
                    SwitchSetupProgress(
                        stepTitle = "Instalando driver GPU $TURNIP_DRIVER_DISPLAY_NAME…",
                        detail = "Optimización Adreno/Snapdragon (gpu_drivers/$TURNIP_DRIVER_FILENAME)",
                        progressFraction = 0.89f
                    )
                )
                runCatching {
                    val driversDir = ensureDirectory(root, "gpu_drivers")
                    val existingDriver = driversDir.findFile(TURNIP_DRIVER_FILENAME)
                    val expectedTurnipSize = turnipItem?.size ?: 0L
                    val alreadyHasDriver = existingDriver != null &&
                        existingDriver.isFile &&
                        existingDriver.length() > 100_000L &&
                        (expectedTurnipSize <= 0L || existingDriver.length() == expectedTurnipSize)

                    if (!alreadyHasDriver) {
                        val turnipBytes = downloadSmallBytes(turnipUrl, turnipSha)
                        writeDocumentBytes(
                            context = context,
                            parentDir = driversDir,
                            filename = TURNIP_DRIVER_FILENAME,
                            mimeType = "application/zip",
                            bytes = turnipBytes
                        )
                    }

                    // Limpiar cachés de pipelines Vulkan antiguos (compilados con el driver stock Qualcomm)
                    // para evitar cierres al estrenar Turnip en juegos como Cuphead.
                    clearStaleVulkanPipelineCaches(root)

                    driverPathForIni = buildEmulatorDriverFilePath(installedPackage, TURNIP_DRIVER_FILENAME)
                    turnipInstalled = true
                }
            }

            // 5. Configurar config/config.ini: Español, driver Turnip, mapeo posicional Switch, carpeta de ROMs y saltar asistente
            onProgress(
                SwitchSetupProgress(
                    stepTitle = "Configurando driver, botones posicionales y ROMs en Eden…",
                    detail = "config/config.ini",
                    progressFraction = 0.94f
                )
            )
            val cleanedGameDir = switchRomsTreeUri?.trim()?.takeIf { it.isNotBlank() }
            if (cleanedGameDir != null) {
                RomStreamProvider.grantSwitchTreeAccess(context, installedPackage)
            }
            val detectedGamepad = detectPrimaryPhysicalGamepad()

            val configDir = ensureDirectory(root, "config")
            val existingIniDoc = configDir.findFile("config.ini")
            val existingText = existingIniDoc?.let { doc ->
                runCatching {
                    context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
            }
            val patched = patchConfigIni(
                existingContent = existingText,
                driverPath = driverPathForIni,
                defaultGameDirUri = cleanedGameDir,
                positionalGamepad = detectedGamepad
            )
            writeDocumentBytes(
                context = context,
                parentDir = configDir,
                filename = "config.ini",
                mimeType = "text/plain",
                bytes = patched.toByteArray(Charsets.UTF_8)
            )
            if (turnipInstalled) {
                clearPerGameDriverOverrides(configDir)
            }

            // 6. Intentar limpiar proceso en caché de Eden + re-otorgar permisos de árbol Switch
            onProgress(
                SwitchSetupProgress(
                    stepTitle = "Verificando archivos escritos en Eden…",
                    detail = "config/config.ini · gpu_drivers/",
                    progressFraction = 0.99f
                )
            )
            restartEmulatorBackgroundProcess(context, installedPackage)
            delay(450L)
            if (cleanedGameDir != null) {
                RomStreamProvider.grantSwitchTreeAccess(context, installedPackage)
            }

            onProgress(
                SwitchSetupProgress(
                    stepTitle = "¡Configuración guardada en Eden!",
                    detail = buildString {
                        append("Claves, Firmware 22.5.0")
                        if (turnipInstalled) append(", $TURNIP_DRIVER_DISPLAY_NAME")
                        if (detectedGamepad != null) append(", botones posicionales")
                        if (cleanedGameDir != null) append(", carpeta de ROMs")
                        append(" y Español.")
                    },
                    progressFraction = 1f
                )
            )

            SwitchSetupSummary(
                keysInstalled = keysInstalled,
                firmwareFilesInstalled = installedCount,
                firmwareFilesSkipped = skippedCount,
                turnipDriverInstalled = turnipInstalled,
                turnipDriverName = if (turnipInstalled) TURNIP_DRIVER_DISPLAY_NAME else "",
                gameDirConfigured = cleanedGameDir != null,
                positionalGamepadName = detectedGamepad?.name.orEmpty(),
                spanishConfigured = true
            )
        } finally {
            runCatching { tempFwZip.delete() }
        }
    }

    private fun restartEmulatorBackgroundProcess(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.killBackgroundProcesses(packageName)
        }
    }

    /**
     * Elimina perfiles per-game viejos dentro de `config/custom/` (p. ej. Cuphead creado antes de
     * instalar Mesa Turnip) para que `EmulationFragment` siempre ejecute `reloadGlobalConfig()` y
     * herede el driver Mesa Turnip + mapeo posicional globales.
     */
    private fun clearPerGameDriverOverrides(configDir: DocumentFile) {
        runCatching {
            val customDir = configDir.findFile("custom") ?: return
            if (!customDir.isDirectory) return
            customDir.listFiles().forEach { iniDoc ->
                if (iniDoc.isFile && iniDoc.name.orEmpty().endsWith(".ini", ignoreCase = true)) {
                    iniDoc.delete()
                }
            }
        }
    }

    private fun clearStaleVulkanPipelineCaches(root: DocumentFile) {
        runCatching {
            val shaderDir = root.findFile("shader") ?: return
            if (!shaderDir.isDirectory) return
            shaderDir.listFiles().forEach { gameDir ->
                if (gameDir.isDirectory) {
                    gameDir.findFile("vulkan_pipelines.bin")?.delete()
                }
            }
        }
    }

    private fun ensureDirectory(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) return existing
        if (existing != null && existing.isFile) existing.delete()
        return parent.createDirectory(name)
            ?: throw IOException("No se pudo crear la carpeta '$name' dentro de Eden.")
    }

    private fun writeDocumentBytes(
        context: Context,
        parentDir: DocumentFile,
        filename: String,
        mimeType: String,
        bytes: ByteArray
    ) {
        val existing = parentDir.findFile(filename)
        if (existing != null) {
            existing.delete()
        }
        val target = parentDir.createFile(mimeType, filename)
            ?: parentDir.findFile(filename)
            ?: throw IOException("No se pudo crear $filename dentro de Eden.")

        val out = context.contentResolver.openOutputStream(target.uri, "w")
            ?: context.contentResolver.openOutputStream(target.uri, "wt")
            ?: throw IOException("No se pudo escribir $filename dentro de Eden.")
        out.use {
            it.write(bytes)
            it.flush()
        }
        if (bytes.isNotEmpty() && target.length() <= 0L) {
            throw IOException("El archivo $filename quedó vacío (0 B) al escribir en Eden.")
        }
    }

    private fun downloadSmallBytes(url: String, expectedSha256: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", "VickymianBox-Android").build()
        val bytes = httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Error descargando recurso desde R2 (HTTP ${resp.code}).")
            resp.body?.bytes() ?: throw IOException("Respuesta vacía desde R2.")
        }
        val expected = expectedSha256.trim().lowercase()
        if (expected.isNotEmpty()) {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (actual != expected) {
                throw IOException("Verificación SHA-256 falló para el archivo descargado.")
            }
        }
        return bytes
    }

    private suspend fun downloadFileWithProgress(
        url: String,
        expectedSha256: String,
        targetFile: File,
        onBytes: (Long, Long) -> Unit
    ) {
        val req = Request.Builder().url(url).header("User-Agent", "VickymianBox-Android").build()
        val sha256 = MessageDigest.getInstance("SHA-256")
        val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
        var lastEmitMs = 0L

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("No se pudo descargar el Firmware desde R2 (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IOException("Firmware vacío desde R2.")
                val totalBytes = body.contentLength()
                var downloaded = 0L

                tmp.outputStream().buffered(BUFFER_SIZE).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            sha256.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 180L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                onBytes(downloaded, totalBytes)
                            }
                        }
                    }
                }
            }

            val expected = expectedSha256.trim().lowercase()
            if (expected.isNotEmpty()) {
                val actual = sha256.digest().joinToString("") { "%02x".format(it) }
                if (actual != expected) {
                    throw IOException("La verificación SHA-256 del Firmware falló.")
                }
            }

            if (!tmp.renameTo(targetFile)) {
                tmp.copyTo(targetFile, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    /**
     * Compatibilidad con tests existentes: parchea solo `[System]` para Español.
     */
    internal fun patchConfigIniForSpanish(existingContent: String?): String {
        return patchConfigIni(
            existingContent = existingContent,
            driverPath = null,
            defaultGameDirUri = null
        )
    }

    /**
     * Actualiza o crea secciones clave de `config/config.ini` en Eden preservando las demás:
     * - `[System]`: idioma Español (`language_index=5`) y región USA (`region_index=1`)
     * - `[Miscellaneous]`: `first_launch=false` (evita volver a mostrar el asistente inicial)
     * - `[GpuDriver]`: `driver_path=...` cuando se instaló Mesa Turnip en Adreno 6xx/7xx
     * - `[UI]`: añade `Paths\gamedirs\<n>\path=<defaultGameDirUri>` + `deep_scan=true` sin borrar otras carpetas del usuario
     */
    internal fun patchConfigIni(
        existingContent: String?,
        driverPath: String?,
        defaultGameDirUri: String?,
        positionalGamepad: EdenGamepadSpec? = null
    ): String {
        var text = existingContent.orEmpty()

        text = upsertIniSection(
            content = text,
            sectionHeader = "[System]",
            updates = linkedMapOf(
                "language_index" to "5",
                "language_index\\default" to "false",
                "region_index" to "1",
                "region_index\\default" to "false"
            )
        )

        text = upsertIniSection(
            content = text,
            sectionHeader = "[Miscellaneous]",
            updates = linkedMapOf(
                "first_launch" to "false",
                "first_launch\\default" to "false"
            )
        )

        val cleanedDriver = driverPath?.trim().orEmpty()
        if (cleanedDriver.isNotEmpty()) {
            text = upsertIniSection(
                content = text,
                sectionHeader = "[GpuDriver]",
                updates = linkedMapOf(
                    "driver_path" to cleanedDriver,
                    "driver_path\\default" to "false"
                )
            )
        }

        val cleanedGameDir = defaultGameDirUri?.trim().orEmpty()
        if (cleanedGameDir.isNotEmpty()) {
            text = upsertEdenGameDirInUiSection(text, cleanedGameDir)
        }

        if (positionalGamepad != null) {
            text = upsertIniSection(
                content = text,
                sectionHeader = "[Controls]",
                updates = buildPositionalSwitchControlsEntries(positionalGamepad)
            )
        }

        return text.trimEnd() + "\n"
    }

    private fun upsertIniSection(
        content: String,
        sectionHeader: String,
        updates: LinkedHashMap<String, String>
    ): String {
        if (content.isBlank()) {
            return buildString {
                appendLine(sectionHeader)
                updates.forEach { (k, v) -> appendLine("$k=$v") }
            }
        }

        val lines = content.replace("\r\n", "\n").split("\n").toMutableList()
        val headerIdx = lines.indexOfFirst { it.trim().equals(sectionHeader, ignoreCase = true) }

        if (headerIdx < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add(sectionHeader)
            updates.forEach { (k, v) -> lines.add("$k=$v") }
            return lines.joinToString("\n").trimEnd() + "\n"
        }

        val nextSectionIdx = ((headerIdx + 1) until lines.size)
            .firstOrNull { lines[it].trim().startsWith("[") && lines[it].trim().endsWith("]") }
            ?: lines.size

        val seenKeys = mutableSetOf<String>()
        for (i in (headerIdx + 1) until nextSectionIdx) {
            val raw = lines[i]
            val eqIdx = raw.indexOf('=')
            if (eqIdx <= 0) continue
            val key = raw.substring(0, eqIdx).trim()
            val replacement = updates[key]
            if (replacement != null) {
                lines[i] = "$key=$replacement"
                seenKeys.add(key)
            }
        }

        var insertAt = nextSectionIdx
        while (insertAt > headerIdx + 1 && lines[insertAt - 1].isBlank()) {
            insertAt--
        }
        for ((k, v) in updates) {
            if (k !in seenKeys) {
                lines.add(insertAt, "$k=$v")
                insertAt++
            }
        }
        return lines.joinToString("\n").trimEnd() + "\n"
    }

    private fun upsertEdenGameDirInUiSection(content: String, targetUri: String): String {
        val lines = if (content.isBlank()) {
            mutableListOf()
        } else {
            content.replace("\r\n", "\n").split("\n").toMutableList()
        }
        val uiIdx = lines.indexOfFirst { it.trim().equals("[UI]", ignoreCase = true) }
        if (uiIdx < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add("[UI]")
            lines.add("Paths\\gamedirs\\1\\deep_scan=true")
            lines.add("Paths\\gamedirs\\1\\deep_scan\\default=false")
            lines.add("Paths\\gamedirs\\1\\path=$targetUri")
            lines.add("Paths\\gamedirs\\size=1")
            return lines.joinToString("\n").trimEnd() + "\n"
        }

        val nextSectionIdx = ((uiIdx + 1) until lines.size)
            .firstOrNull { lines[it].trim().startsWith("[") && lines[it].trim().endsWith("]") }
            ?: lines.size

        val pathRegex = Regex("""^Paths\\gamedirs\\(\d+)\\path=(.*)$""")
        var maxIdx = 0
        var declaredSize = 0
        var alreadyPresent = false
        for (i in (uiIdx + 1) until nextSectionIdx) {
            val line = lines[i].trim()
            if (line.startsWith("Paths\\gamedirs\\size=")) {
                declaredSize = line.substringAfter('=').trim().toIntOrNull() ?: declaredSize
            } else {
                val m = pathRegex.matchEntire(line)
                if (m != null) {
                    val idx = m.groupValues[1].toIntOrNull() ?: 0
                    if (idx > maxIdx) maxIdx = idx
                    if (m.groupValues[2].trim() == targetUri) {
                        alreadyPresent = true
                    }
                }
            }
        }
        if (alreadyPresent) {
            return lines.joinToString("\n").trimEnd() + "\n"
        }

        val newIndex = maxOf(maxIdx, declaredSize) + 1
        val updates = linkedMapOf(
            "Paths\\gamedirs\\$newIndex\\deep_scan" to "true",
            "Paths\\gamedirs\\$newIndex\\deep_scan\\default" to "false",
            "Paths\\gamedirs\\$newIndex\\path" to targetUri,
            "Paths\\gamedirs\\size" to newIndex.toString()
        )
        return upsertIniSection(lines.joinToString("\n"), "[UI]", updates)
    }
}
