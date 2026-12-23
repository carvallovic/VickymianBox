package com.vickymianbox.rommanager.emulator

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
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

data class WiiUSetupProgress(
    val stepTitle: String,
    val detail: String = "",
    val progressFraction: Float? = null
)

data class WiiUSetupSummary(
    val keysInstalled: Boolean,
    val otpInstalled: Boolean,
    val seepromInstalled: Boolean,
    val sharedDataInstalled: Boolean,
    val turnipDriverInstalled: Boolean,
    val turnipDriverName: String,
    val positionalGamepadName: String,
    val spanishConfigured: Boolean
)

data class CemuGamepadSpec(
    val name: String,
    val descriptor: String,
    val vendorId: Int,
    val productId: Int,
    val hasHatAxes: Boolean,
    val hasLTriggerAxis: Boolean,
    val hasRTriggerAxis: Boolean
)

/**
 * Configurador automático de Nintendo Wii U (Cemu Android) usando el `DocumentsProvider` oficial
 * (`<paquete>.provider`) que Cemu expone en Android SAF sobre su carpeta de usuario (`internalFolder()`).
 *
 * El usuario únicamente autoriza una vez la carpeta raíz de Cemu ("USAR ESTA CARPETA" → "PERMITIR")
 * y VickymianBox descarga desde Cloudflare R2 e instala automáticamente:
 * 1. `keys.txt`, `otp.bin`, `seeprom.bin` y `shareddata.bin` en la raíz de datos de Cemu
 * 2. Driver GPU **Mesa Turnip v26.0.0 - R8** descomprimido en `customDrivers/Turnip_v26.0.0_R8/`
 *    (solo en dispositivos Qualcomm Adreno 6xx/7xx)
 * 3. `settings.xml`: idioma de consola Español (`<console_language>5</console_language>`),
 *    Vulkan (`<api>1</api>`), compilación asíncrona y `<custom_driver_path>`
 * 4. `controllerProfiles/controller0.xml`: perfil **Wii U GamePad** mapeado por posición física
 *    original Nintendo (Derecha = A, Abajo = B, Arriba = X, Izquierda = Y) para el mando físico conectado
 */
object WiiUAutoConfigurator {
    /** v2: habilita salida de audio TV (`TVDevice=Default`) que antes quedaba vacía y silenciaba Cemu. */
    const val CONFIG_SCHEMA_VERSION = 2
    private const val ROOT_ID = "root"
    private const val NINTENDO_VENDOR_ID = 0x057E
    private const val BUFFER_SIZE = 128 * 1024

    const val TURNIP_DRIVER_DIR_NAME = "Turnip_v26.0.0_R8"
    const val TURNIP_DRIVER_DISPLAY_NAME = "Mesa Turnip v26.0.0-R8"

    private const val DEFAULT_KEYS_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/keys.txt"
    private const val DEFAULT_OTP_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/otp.bin"
    private const val DEFAULT_SEEPROM_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/seeprom.bin"
    private const val DEFAULT_SHAREDDATA_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/shareddata.bin"
    private const val DEFAULT_TURNIP_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/turnip_driver.zip"
    private const val DEFAULT_TURNIP_SHA256 = "e634db0f929e2205e95511c769071817d0390180ec72c8e690bc76375e813715"
    private const val EXPECTED_SHAREDDATA_SIZE = 33_554_432L

    // Constantes exactas de Cemu `Controller.h` (enum Buttons2)
    private const val CEMU_BTN_UP = 34
    private const val CEMU_BTN_DOWN = 35
    private const val CEMU_BTN_LEFT = 36
    private const val CEMU_BTN_RIGHT = 37
    private const val CEMU_AXIS_XP = 38
    private const val CEMU_AXIS_YP = 39
    private const val CEMU_ROT_XP = 40
    private const val CEMU_ROT_YP = 41
    private const val CEMU_TRIG_XP = 42
    private const val CEMU_TRIG_YP = 43
    private const val CEMU_AXIS_XN = 44
    private const val CEMU_AXIS_YN = 45
    private const val CEMU_ROT_XN = 46
    private const val CEMU_ROT_YN = 47

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun documentProviderAuthority(packageName: String): String = "${packageName.trim()}.provider"

    fun buildInitialTreeUri(packageName: String): Uri {
        return DocumentsContract.buildRootUri(documentProviderAuthority(packageName), ROOT_ID)
    }

    fun isMatchingEmulatorTreeUri(treeUri: Uri, installedPackage: String): Boolean {
        val auth = treeUri.authority.orEmpty().lowercase()
        val expected = documentProviderAuthority(installedPackage).lowercase()
        if (auth == expected) return true
        return auth.endsWith(".provider") && StandaloneEmulatorLauncher.isCemuPackage(auth.removeSuffix(".provider"))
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
        return StandaloneEmulatorLauncher.isCemuPackage(packageName)
    }

    fun detectPrimaryPhysicalGamepad(): CemuGamepadSpec? {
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

            val descriptor = device.descriptor.orEmpty().trim()
            if (descriptor.isBlank()) continue

            return CemuGamepadSpec(
                name = device.name.orEmpty().ifBlank { "Gamepad" },
                descriptor = descriptor,
                vendorId = device.vendorId,
                productId = device.productId,
                hasHatAxes = MotionEvent.AXIS_HAT_X in axes && MotionEvent.AXIS_HAT_Y in axes,
                hasLTriggerAxis = MotionEvent.AXIS_LTRIGGER in axes,
                hasRTriggerAxis = MotionEvent.AXIS_RTRIGGER in axes
            )
        }
        return null
    }

    /**
     * Construye el XML de perfil `controllerProfiles/controller0.xml` para **Wii U GamePad**
     * usando las constantes exactas de `VPADController::ButtonId`, `Controller::Buttons2` y
     * `KeyEvent` de Android, con mapeo **posicional Nintendo** (A=Derecha, B=Abajo, X=Arriba, Y=Izquierda).
     */
    internal fun buildPositionalVpadProfileXml(gamepad: CemuGamepadSpec): String {
        val isNintendoPad = gamepad.vendorId == NINTENDO_VENDOR_ID
        val btnRight = if (isNintendoPad) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        val btnBottom = if (isNintendoPad) KeyEvent.KEYCODE_BUTTON_B else KeyEvent.KEYCODE_BUTTON_A
        val btnTop = if (isNintendoPad) KeyEvent.KEYCODE_BUTTON_X else KeyEvent.KEYCODE_BUTTON_Y
        val btnLeft = if (isNintendoPad) KeyEvent.KEYCODE_BUTTON_Y else KeyEvent.KEYCODE_BUTTON_X

        val dpadUp = if (gamepad.hasHatAxes) CEMU_BTN_UP else KeyEvent.KEYCODE_DPAD_UP
        val dpadDown = if (gamepad.hasHatAxes) CEMU_BTN_DOWN else KeyEvent.KEYCODE_DPAD_DOWN
        val dpadLeft = if (gamepad.hasHatAxes) CEMU_BTN_LEFT else KeyEvent.KEYCODE_DPAD_LEFT
        val dpadRight = if (gamepad.hasHatAxes) CEMU_BTN_RIGHT else KeyEvent.KEYCODE_DPAD_RIGHT

        val zlCode = if (gamepad.hasLTriggerAxis) CEMU_TRIG_XP else KeyEvent.KEYCODE_BUTTON_L2
        val zrCode = if (gamepad.hasRTriggerAxis) CEMU_TRIG_YP else KeyEvent.KEYCODE_BUTTON_R2

        val entries = listOf(
            1 to btnRight,                    // VPAD A (Derecha)
            2 to btnBottom,                   // VPAD B (Abajo)
            3 to btnTop,                      // VPAD X (Arriba)
            4 to btnLeft,                     // VPAD Y (Izquierda)
            5 to KeyEvent.KEYCODE_BUTTON_L1,  // VPAD L
            6 to KeyEvent.KEYCODE_BUTTON_R1,  // VPAD R
            7 to zlCode,                      // VPAD ZL
            8 to zrCode,                      // VPAD ZR
            9 to KeyEvent.KEYCODE_BUTTON_START,  // VPAD Plus
            10 to KeyEvent.KEYCODE_BUTTON_SELECT, // VPAD Minus
            11 to dpadUp,                     // VPAD Up
            12 to dpadDown,                   // VPAD Down
            13 to dpadLeft,                   // VPAD Left
            14 to dpadRight,                  // VPAD Right
            15 to KeyEvent.KEYCODE_BUTTON_THUMBL, // VPAD StickL click
            16 to KeyEvent.KEYCODE_BUTTON_THUMBR, // VPAD StickR click
            17 to CEMU_AXIS_YN,               // VPAD StickL Up (Android AXIS_Y negativo)
            18 to CEMU_AXIS_YP,               // VPAD StickL Down (Android AXIS_Y positivo)
            19 to CEMU_AXIS_XN,               // VPAD StickL Left
            20 to CEMU_AXIS_XP,               // VPAD StickL Right
            21 to CEMU_ROT_YN,                // VPAD StickR Up
            22 to CEMU_ROT_YP,                // VPAD StickR Down
            23 to CEMU_ROT_XN,                // VPAD StickR Left
            24 to CEMU_ROT_XP                 // VPAD StickR Right
        )

        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<emulated_controller>\n")
        sb.append("    <type>Wii U GamePad</type>\n")
        sb.append("    <controller>\n")
        sb.append("        <api>Android</api>\n")
        sb.append("        <uuid>").append(escapeXml(gamepad.descriptor)).append("</uuid>\n")
        sb.append("        <display_name>").append(escapeXml(gamepad.name)).append("</display_name>\n")
        sb.append("        <rumble>0</rumble>\n")
        sb.append("        <axis>\n")
        sb.append("            <deadzone>0.25</deadzone>\n")
        sb.append("            <range>1</range>\n")
        sb.append("        </axis>\n")
        sb.append("        <rotation>\n")
        sb.append("            <deadzone>0.25</deadzone>\n")
        sb.append("            <range>1</range>\n")
        sb.append("        </rotation>\n")
        sb.append("        <trigger>\n")
        sb.append("            <deadzone>0.25</deadzone>\n")
        sb.append("            <range>1</range>\n")
        sb.append("        </trigger>\n")
        sb.append("        <mappings>\n")
        for ((mappingId, buttonId) in entries) {
            sb.append("            <entry>\n")
            sb.append("                <mapping>").append(mappingId).append("</mapping>\n")
            sb.append("                <button>").append(buttonId).append("</button>\n")
            sb.append("            </entry>\n")
        }
        sb.append("        </mappings>\n")
        sb.append("    </controller>\n")
        sb.append("</emulated_controller>\n")
        return sb.toString()
    }

    /**
     * Parchea `settings.xml` de Cemu preservando cualquier configuración existente del usuario:
     * - `<console_language>5</console_language>` (`CafeConsoleLanguage::ES = 5`, Español)
     * - `<Graphic><api>1</api><AsyncCompile>true</AsyncCompile></Graphic>` (Vulkan + Async shader compile)
     * - `<custom_driver_path>...</custom_driver_path>` cuando se instaló Mesa Turnip en Adreno 6xx/7xx
     */
    internal fun patchCemuSettingsXml(
        existingXml: String?,
        customDriverPath: String? = null
    ): String {
        val base = existingXml?.trim().orEmpty()
        var xml = if (base.isBlank() || !base.contains("<content")) {
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <content>
                <console_language>5</console_language>
                <Graphic>
                    <api>1</api>
                    <AsyncCompile>true</AsyncCompile>
                </Graphic>
            </content>
            """.trimIndent()
        } else {
            base
        }

        xml = upsertXmlChildTag(xml, "content", "console_language", "5")

        if (xml.contains("<Graphic>")) {
            xml = upsertXmlChildTag(xml, "Graphic", "api", "1")
            xml = upsertXmlChildTag(xml, "Graphic", "AsyncCompile", "true")
        } else {
            xml = insertBeforeClosingTag(
                xml,
                "content",
                "    <Graphic>\n        <api>1</api>\n        <AsyncCompile>true</AsyncCompile>\n    </Graphic>\n"
            )
        }

        if (!customDriverPath.isNullOrBlank()) {
            xml = upsertXmlChildTag(xml, "content", "custom_driver_path", escapeXml(customDriverPath))
        }

        val emptyAudio = Regex("<Audio\\s*/>")
        if (emptyAudio.containsMatchIn(xml)) {
            xml = emptyAudio.replaceFirst(xml, "<Audio></Audio>")
        }
        if (!Regex("<Audio>.*?</Audio>", RegexOption.DOT_MATCHES_ALL).containsMatchIn(xml)) {
            xml = insertBeforeClosingTag(
                xml,
                "content",
                "    <Audio>\n        <TVDevice>Default</TVDevice>\n        <TVVolume>80</TVVolume>\n        <TVChannels>1</TVChannels>\n    </Audio>\n"
            )
        } else {
            val audioBlock = Regex("<Audio>(.*?)</Audio>", RegexOption.DOT_MATCHES_ALL).find(xml)!!.groupValues[1]
            val device = Regex("<TVDevice>\\s*(.*?)\\s*</TVDevice>", RegexOption.DOT_MATCHES_ALL)
                .find(audioBlock)?.groupValues?.get(1)
            if (device.isNullOrBlank()) {
                xml = upsertXmlChildTag(xml, "Audio", "TVDevice", "Default")
            }
            val volMatch = Regex("<TVVolume>\\s*(\\d+)\\s*</TVVolume>").find(audioBlock)
            val currentVol = volMatch?.groupValues?.get(1)?.toIntOrNull()
            if (currentVol == null || currentVol <= 0) {
                xml = upsertXmlChildTag(xml, "Audio", "TVVolume", "80")
            }
        }

        return if (xml.endsWith("\n")) xml else "$xml\n"
    }

    /** Inserta o reemplaza `<tagName>` SOLO dentro del bloque `<parentTag>` (evita mezclar `<api>` de Graphic y Audio). */
    private fun upsertXmlChildTag(xml: String, parentTag: String, tagName: String, value: String): String {
        val replacement = "<$tagName>$value</$tagName>"
        val indent = if (parentTag == "content") "    " else "        "
        val blockRegex = Regex("<$parentTag>(.*?)</$parentTag>", RegexOption.DOT_MATCHES_ALL)
        val block = if (parentTag == "content") null else blockRegex.find(xml)
        val scope = block?.groups?.get(1)
        val haystack = scope?.value ?: xml

        val existingRegex = Regex("<$tagName>.*?</$tagName>", RegexOption.DOT_MATCHES_ALL)
        val selfClosingRegex = Regex("<$tagName\\s*/>")
        val updatedScope = when {
            existingRegex.containsMatchIn(haystack) ->
                existingRegex.replaceFirst(haystack, Regex.escapeReplacement(replacement))
            selfClosingRegex.containsMatchIn(haystack) ->
                selfClosingRegex.replaceFirst(haystack, Regex.escapeReplacement(replacement))
            else -> null
        }

        if (scope == null) {
            return updatedScope ?: insertBeforeClosingTag(xml, parentTag, "$indent$replacement\n")
        }
        val newInner = updatedScope ?: run {
            val sep = if (haystack.endsWith("\n")) "" else "\n"
            "$haystack$sep$indent$replacement\n    "
        }
        return xml.substring(0, scope.range.first) + newInner + xml.substring(scope.range.last + 1)
    }

    private fun insertBeforeClosingTag(xml: String, parentTag: String, snippet: String): String {
        val closing = "</$parentTag>"
        val idx = xml.lastIndexOf(closing)
        if (idx < 0) return "$xml\n$snippet"
        val prefix = xml.substring(0, idx)
        val suffix = xml.substring(idx)
        val separator = if (prefix.endsWith("\n")) "" else "\n"
        return prefix + separator + snippet + suffix
    }

    private fun escapeXml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    suspend fun verifyAlreadyProvisioned(context: Context, treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (!isRootEmulatorTreeUri(treeUri)) return@withContext false
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext false
        if (!root.exists() || !root.canRead()) return@withContext false
        val keysDoc = findChild(root, "keys.txt")
        keysDoc != null && keysDoc.isFile && keysDoc.length() > 0L
    }

    suspend fun collectCemuDiagnostic(
        context: Context,
        treeUri: Uri?,
        installedPackage: String
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.appendLine("=== Diagnóstico Wii U / Cemu ===")
        sb.appendLine("Paquete: $installedPackage")
        val gpuInfo = SwitchAutoConfigurator.detectDeviceGpuInfo()
        sb.appendLine("SoC: ${gpuInfo.socManufacturer.ifBlank { "?" }} / ${gpuInfo.socModel.ifBlank { "?" }} (hw=${gpuInfo.hardware.ifBlank { "?" }})")
        sb.appendLine("GPU: ${gpuInfo.gpuModel.ifBlank { "?" }} · Turnip Adreno6xx/7xx=${gpuInfo.supportsTurnipAdreno6xx7xx}")
        val pad = detectPrimaryPhysicalGamepad()
        sb.appendLine("Mando físico: ${pad?.let { "${it.name} (vid=0x${it.vendorId.toString(16)}, pid=0x${it.productId.toString(16)})" } ?: "ninguno"}")
        sb.appendLine("Tree URI: ${treeUri ?: "(sin autorizar)"}")

        if (treeUri == null) {
            sb.appendLine("Estado: falta autorizar la carpeta raíz de Cemu.")
            return@withContext sb.toString()
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        sb.appendLine("Tree docId: $docId (raíz válida=${isRootDocumentId(docId)})")

        val root = DocumentFile.fromTreeUri(context, treeUri)
        if (root == null || !root.exists()) {
            sb.appendLine("ERROR: DocumentFile no existe o perdió permisos.")
            return@withContext sb.toString()
        }

        val rootChildren = root.listFiles()
        sb.appendLine("Raíz (${rootChildren.size} entradas): ${rootChildren.mapNotNull { it.name }.sorted().joinToString(", ")}")

        for (fname in listOf("keys.txt", "otp.bin", "seeprom.bin", "shareddata.bin")) {
            val f = rootChildren.firstOrNull { it.name.equals(fname, ignoreCase = true) }
            sb.appendLine("Archivo $fname: ${if (f != null && f.isFile) "${f.length()} B" else "NO ENCONTRADO"}")
        }

        val driversDir = rootChildren.firstOrNull { it.isDirectory && it.name.equals("customDrivers", ignoreCase = true) }
        val drivers = driversDir?.listFiles()?.filter { it.isDirectory }?.mapNotNull { dir ->
            val count = dir.listFiles().size
            "${dir.name} ($count archivos)"
        }.orEmpty()
        sb.appendLine("customDrivers/: ${if (drivers.isEmpty()) "(ninguno)" else drivers.joinToString(", ")}")

        val profilesDir = rootChildren.firstOrNull { it.isDirectory && it.name.equals("controllerProfiles", ignoreCase = true) }
        val ctrl0 = profilesDir?.let { findChild(it, "controller0.xml") }
        sb.appendLine("controllerProfiles/controller0.xml: ${if (ctrl0 != null && ctrl0.isFile) "${ctrl0.length()} B" else "NO ENCONTRADO"}")

        val settingsDoc = rootChildren.firstOrNull { it.isFile && it.name.equals("settings.xml", ignoreCase = true) }
        if (settingsDoc != null) {
            val xml = runCatching {
                context.contentResolver.openInputStream(settingsDoc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull().orEmpty()
            val important = xml.lines().filter { line ->
                val l = line.lowercase()
                l.contains("console_language") ||
                    l.contains("custom_driver_path") ||
                    l.contains("<api>") ||
                    l.contains("asynccompile") ||
                    l.contains("mlc_path")
            }
            sb.appendLine("settings.xml (${settingsDoc.length()} B):")
            important.forEach { sb.appendLine("  ${it.trim()}") }
        } else {
            sb.appendLine("settings.xml: NO ENCONTRADO")
        }

        val logDoc = rootChildren.firstOrNull { it.isFile && it.name.equals("log.txt", ignoreCase = true) }
        if (logDoc != null && logDoc.length() > 0L) {
            val text = runCatching {
                context.contentResolver.openInputStream(logDoc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull().orEmpty()
            val tail = text.lines().takeLast(30)
            sb.appendLine("--- Últimas líneas de log.txt (${logDoc.length()} B) ---")
            tail.forEach { sb.appendLine(it) }
        } else {
            sb.appendLine("log.txt: (vacío o aún no generado)")
        }

        sb.toString()
    }

    suspend fun configureEmulatorFromR2(
        context: Context,
        treeUri: Uri,
        installedPackage: String,
        biosRepository: BiosRepository,
        tempCacheDir: File,
        onProgress: (WiiUSetupProgress) -> Unit
    ): WiiUSetupSummary = withContext(Dispatchers.IO) {
        if (!isRootEmulatorTreeUri(treeUri)) {
            val sub = extractTreeSubfolder(treeUri).orEmpty()
            throw IllegalStateException(
                "La carpeta autorizada apunta a una subcarpeta (${sub.ifBlank { "interna" }}) en vez de la raíz de Cemu. " +
                    "Retrocede a la carpeta raíz «Cemu» y pulsa «USAR ESTA CARPETA»."
            )
        }
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("No se pudo acceder a la carpeta autorizada de Cemu.")
        if (!root.exists() || !root.canWrite()) {
            throw IOException("Permiso de escritura revocado sobre la carpeta de Cemu. Vuelve a autorizarla.")
        }

        onProgress(
            WiiUSetupProgress(
                stepTitle = "Consultando manifiesto R2 de Nintendo Wii U…",
                progressFraction = 0.03f
            )
        )

        val manifest = runCatching { biosRepository.fetchManifest(forceRefresh = true) }.getOrNull()
        val wiiuItems = manifest?.items?.filter { it.consoleId.equals("wiiu", ignoreCase = true) }.orEmpty()

        val keysItem = wiiuItems.firstOrNull { it.filename.equals("keys.txt", ignoreCase = true) }
        val otpItem = wiiuItems.firstOrNull { it.filename.equals("otp.bin", ignoreCase = true) }
        val seepromItem = wiiuItems.firstOrNull { it.filename.equals("seeprom.bin", ignoreCase = true) }
        val sharedDataItem = wiiuItems.firstOrNull { it.filename.equals("shareddata.bin", ignoreCase = true) }

        val keysUrl = keysItem?.url?.takeIf { it.startsWith("https://") } ?: DEFAULT_KEYS_URL
        val otpUrl = otpItem?.url?.takeIf { it.startsWith("https://") } ?: DEFAULT_OTP_URL
        val seepromUrl = seepromItem?.url?.takeIf { it.startsWith("https://") } ?: DEFAULT_SEEPROM_URL
        val sharedDataUrl = sharedDataItem?.url?.takeIf { it.startsWith("https://") } ?: DEFAULT_SHAREDDATA_URL

        // 1. Instalar keys.txt (obligatorio para juegos Wii U cifrados)
        onProgress(
            WiiUSetupProgress(
                stepTitle = "Instalando claves de Wii U (keys.txt)…",
                detail = "keys.txt",
                progressFraction = 0.08f
            )
        )
        val keysBytes = downloadBytes(keysUrl, keysItem?.sha256.orEmpty())
        writeBytesToDocument(context, root, "keys.txt", "text/plain", keysBytes)

        // 2. Instalar otp.bin y seeprom.bin
        onProgress(
            WiiUSetupProgress(
                stepTitle = "Instalando otp.bin y seeprom.bin…",
                detail = "otp.bin · seeprom.bin",
                progressFraction = 0.16f
            )
        )
        var otpInstalled = false
        runCatching {
            val otpBytes = downloadBytes(otpUrl, otpItem?.sha256.orEmpty())
            writeBytesToDocument(context, root, "otp.bin", "application/octet-stream", otpBytes)
            otpInstalled = true
        }
        var seepromInstalled = false
        runCatching {
            val seepromBytes = downloadBytes(seepromUrl, seepromItem?.sha256.orEmpty())
            writeBytesToDocument(context, root, "seeprom.bin", "application/octet-stream", seepromBytes)
            seepromInstalled = true
        }

        // 3. Instalar shareddata.bin (32 MB, omitiendo si ya está completo)
        tempCacheDir.mkdirs()
        val tempSharedData = File(tempCacheDir, "wiiu_shareddata_setup.bin")
        val existingSharedData = findChild(root, "shareddata.bin")
        val expectedSharedSize = sharedDataItem?.size?.takeIf { it > 0L } ?: EXPECTED_SHAREDDATA_SIZE
        var sharedDataInstalled = false
        try {
            if (existingSharedData != null && existingSharedData.isFile && existingSharedData.length() == expectedSharedSize) {
                sharedDataInstalled = true
                onProgress(
                    WiiUSetupProgress(
                        stepTitle = "shareddata.bin ya instalado (32 MB)",
                        detail = "Saltando re-descarga…",
                        progressFraction = 0.65f
                    )
                )
            } else {
                downloadFileWithProgress(
                    url = sharedDataUrl,
                    expectedSha256 = sharedDataItem?.sha256.orEmpty(),
                    targetFile = tempSharedData
                ) { downloaded, total ->
                    val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                    val overall = if (pct != null) 0.18f + (pct * 0.42f) else null
                    val mbDone = downloaded / (1024.0 * 1024.0)
                    val mbTotal = if (total > 0L) total / (1024.0 * 1024.0) else 32.0
                    onProgress(
                        WiiUSetupProgress(
                            stepTitle = "Descargando shareddata.bin de Wii U…",
                            detail = String.format(Locale.US, "%.1f MB / %.1f MB", mbDone, mbTotal),
                            progressFraction = overall
                        )
                    )
                }
                onProgress(
                    WiiUSetupProgress(
                        stepTitle = "Copiando shareddata.bin en Cemu…",
                        detail = "32,0 MB",
                        progressFraction = 0.65f
                    )
                )
                copyFileToDocument(context, root, "shareddata.bin", "application/octet-stream", tempSharedData)
                sharedDataInstalled = true
            }
        } catch (_: Exception) {
            // shareddata.bin es complementario; keys.txt ya quedó instalado
        } finally {
            runCatching { tempSharedData.delete() }
        }

        // 4. Instalar Mesa Turnip v26.0.0-R8 descomprimido en customDrivers/Turnip_v26.0.0_R8/ (Adreno 6xx/7xx)
        val gpuInfo = SwitchAutoConfigurator.detectDeviceGpuInfo()
        var turnipInstalled = false
        var customDriverPathForXml: String? = null
        if (gpuInfo.supportsTurnipAdreno6xx7xx) {
            onProgress(
                WiiUSetupProgress(
                    stepTitle = "Instalando driver GPU $TURNIP_DRIVER_DISPLAY_NAME…",
                    detail = "customDrivers/$TURNIP_DRIVER_DIR_NAME/",
                    progressFraction = 0.74f
                )
            )
            val tempTurnipZip = File(tempCacheDir, "cemu_turnip_setup.zip")
            try {
                val customDriversDir = ensureDirectory(root, "customDrivers")
                val turnipDir = ensureDirectory(customDriversDir, TURNIP_DRIVER_DIR_NAME)
                val existingMeta = findChild(turnipDir, "meta.json")
                val existingSo = turnipDir.listFiles().firstOrNull {
                    it.isFile && it.name.orEmpty().endsWith(".so", ignoreCase = true) && it.length() > 100_000L
                }
                if (existingMeta == null || existingMeta.length() <= 0L || existingSo == null) {
                    downloadFileWithProgress(
                        url = DEFAULT_TURNIP_URL,
                        expectedSha256 = DEFAULT_TURNIP_SHA256,
                        targetFile = tempTurnipZip
                    ) { downloaded, total ->
                        val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                        val overall = if (pct != null) 0.74f + (pct * 0.12f) else null
                        onProgress(
                            WiiUSetupProgress(
                                stepTitle = "Descargando driver GPU $TURNIP_DRIVER_DISPLAY_NAME…",
                                detail = String.format(Locale.US, "%.1f MB", downloaded / (1024.0 * 1024.0)),
                                progressFraction = overall
                            )
                        )
                    }
                    ZipFile(tempTurnipZip).use { zip ->
                        val entries = zip.entries().toList().filter { !it.isDirectory }
                        for (entry in entries) {
                            coroutineContext.ensureActive()
                            val filename = entry.name.substringAfterLast('/').substringAfterLast('\\').trim()
                            if (filename.isEmpty() || filename.contains("..")) continue
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            val mime = if (filename.endsWith(".json", ignoreCase = true)) {
                                "application/json"
                            } else {
                                "application/octet-stream"
                            }
                            writeBytesToDocument(context, turnipDir, filename, mime, bytes)
                        }
                    }
                }
                val verifiedMeta = findChild(turnipDir, "meta.json")
                val verifiedSo = turnipDir.listFiles().firstOrNull {
                    it.isFile && it.name.orEmpty().endsWith(".so", ignoreCase = true) && it.length() > 100_000L
                }
                if (verifiedMeta != null && verifiedMeta.length() > 0L && verifiedSo != null) {
                    turnipInstalled = true
                    customDriverPathForXml = File(
                        Environment.getExternalStorageDirectory(),
                        "Android/data/$installedPackage/files/customDrivers/$TURNIP_DRIVER_DIR_NAME"
                    ).absolutePath
                }
            } catch (_: Exception) {
                // Si falla Turnip en algún dispositivo, Cemu funciona con driver del sistema
            } finally {
                runCatching { tempTurnipZip.delete() }
            }
        }

        // 5. Configurar perfil posicional de Wii U GamePad si hay mando físico conectado
        val detectedGamepad = detectPrimaryPhysicalGamepad()
        var positionalGamepadName = ""
        if (detectedGamepad != null) {
            onProgress(
                WiiUSetupProgress(
                    stepTitle = "Configurando controles posicionales de Wii U GamePad…",
                    detail = "${detectedGamepad.name} (A=Der, B=Abajo, X=Arriba, Y=Izq)",
                    progressFraction = 0.90f
                )
            )
            runCatching {
                val profilesDir = ensureDirectory(root, "controllerProfiles")
                val profileXml = buildPositionalVpadProfileXml(detectedGamepad)
                writeBytesToDocument(
                    context = context,
                    parentDir = profilesDir,
                    filename = "controller0.xml",
                    mimeType = "application/xml",
                    data = profileXml.toByteArray(Charsets.UTF_8)
                )
                positionalGamepadName = detectedGamepad.name
            }
        }

        // 6. Escribir settings.xml (Español, Vulkan, AsyncCompile y driver Turnip)
        onProgress(
            WiiUSetupProgress(
                stepTitle = "Aplicando idioma Español y gráficos Vulkan en Cemu…",
                detail = "settings.xml",
                progressFraction = 0.96f
            )
        )
        val existingSettingsDoc = findChild(root, "settings.xml")
        val existingSettingsXml = existingSettingsDoc?.let { doc ->
            runCatching {
                context.contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
        }
        val patchedXml = patchCemuSettingsXml(
            existingXml = existingSettingsXml,
            customDriverPath = customDriverPathForXml
        )
        writeBytesToDocument(
            context = context,
            parentDir = root,
            filename = "settings.xml",
            mimeType = "application/xml",
            data = patchedXml.toByteArray(Charsets.UTF_8)
        )

        // Intentar cerrar proceso en segundo plano de Cemu para que recargue settings.xml en frío
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.killBackgroundProcesses(installedPackage)
        }
        delay(250L)

        // Verificación final
        val verifiedKeys = findChild(root, "keys.txt")
        if (verifiedKeys == null || !verifiedKeys.isFile || verifiedKeys.length() <= 0L) {
            throw IOException("keys.txt no apareció en la carpeta raíz de Cemu después de escribirlo.")
        }

        onProgress(
            WiiUSetupProgress(
                stepTitle = "¡Cemu configurado correctamente!",
                detail = "keys.txt, idioma Español" +
                    (if (turnipInstalled) ", $TURNIP_DRIVER_DISPLAY_NAME" else "") +
                    (if (positionalGamepadName.isNotBlank()) " y mando posicional listos" else " listos"),
                progressFraction = 1.0f
            )
        )

        WiiUSetupSummary(
            keysInstalled = true,
            otpInstalled = otpInstalled,
            seepromInstalled = seepromInstalled,
            sharedDataInstalled = sharedDataInstalled,
            turnipDriverInstalled = turnipInstalled,
            turnipDriverName = if (turnipInstalled) TURNIP_DRIVER_DISPLAY_NAME else "",
            positionalGamepadName = positionalGamepadName,
            spanishConfigured = true
        )
    }

    private fun ensureDirectory(parent: DocumentFile, name: String): DocumentFile {
        findChild(parent, name)?.let { existing ->
            if (existing.isDirectory) return existing
            existing.delete()
        }
        return parent.createDirectory(name)
            ?: throw IOException("No se pudo crear la subcarpeta '$name' dentro de Cemu.")
    }

    private fun findChild(parent: DocumentFile, name: String): DocumentFile? {
        return parent.listFiles().firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    private fun writeBytesToDocument(
        context: Context,
        parentDir: DocumentFile,
        filename: String,
        mimeType: String,
        data: ByteArray
    ) {
        findChild(parentDir, filename)?.delete()
        val target = parentDir.createFile(mimeType, filename)
            ?: throw IOException("No se pudo crear $filename dentro de Cemu.")
        val out = context.contentResolver.openOutputStream(target.uri, "wt")
            ?: context.contentResolver.openOutputStream(target.uri, "w")
            ?: throw IOException("No se pudo abrir $filename para escritura.")
        out.use { stream ->
            stream.write(data)
            stream.flush()
        }
    }

    private suspend fun copyFileToDocument(
        context: Context,
        parentDir: DocumentFile,
        filename: String,
        mimeType: String,
        sourceFile: File
    ) {
        findChild(parentDir, filename)?.delete()
        val target = parentDir.createFile(mimeType, filename)
            ?: throw IOException("No se pudo crear $filename dentro de Cemu.")
        val out = context.contentResolver.openOutputStream(target.uri, "w")
            ?: throw IOException("No se pudo escribir $filename dentro de Cemu.")
        val buffer = ByteArray(BUFFER_SIZE)
        out.buffered(BUFFER_SIZE).use { dest ->
            BufferedInputStream(sourceFile.inputStream(), BUFFER_SIZE).use { src ->
                while (true) {
                    coroutineContext.ensureActive()
                    val read = src.read(buffer)
                    if (read <= 0) break
                    dest.write(buffer, 0, read)
                }
            }
            dest.flush()
        }
    }

    private fun downloadBytes(url: String, expectedSha256: String): ByteArray {
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Error HTTP ${resp.code} al descargar $url")
            }
            val bytes = resp.body?.bytes() ?: throw IOException("Respuesta vacía desde $url")
            if (expectedSha256.isNotBlank()) {
                val actual = sha256Hex(bytes)
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw IOException("SHA-256 inválido al descargar $url")
                }
            }
            return bytes
        }
    }

    private suspend fun downloadFileWithProgress(
        url: String,
        expectedSha256: String,
        targetFile: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Error HTTP ${resp.code} al descargar $url")
            }
            val body = resp.body ?: throw IOException("Respuesta vacía desde $url")
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER_SIZE)
            var downloaded = 0L
            var lastEmit = 0L

            targetFile.parentFile?.mkdirs()
            targetFile.outputStream().buffered(BUFFER_SIZE).use { out ->
                body.byteStream().use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 180L || (total > 0L && downloaded >= total)) {
                            lastEmit = now
                            onBytes(downloaded, total)
                        }
                    }
                }
            }

            if (expectedSha256.isNotBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    targetFile.delete()
                    throw IOException("SHA-256 inválido en archivo descargado desde $url")
                }
            }
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
