package com.vickymianbox.rommanager.emulator

import android.view.InputDevice
import android.view.KeyEvent
import kotlinx.serialization.Serializable

/**
 * Botones lógicos de la consola / RetroPad expresados por su POSICIÓN física original,
 * no por el nombre impreso en un mando Xbox o PlayStation.
 *
 * Referencia LibretroDroid (input.cpp):
 * - KEYCODE_BUTTON_B -> RETRO_DEVICE_ID_JOYPAD_B (Sur / Inferior)
 * - KEYCODE_BUTTON_A -> RETRO_DEVICE_ID_JOYPAD_A (Este / Derecho)
 * - KEYCODE_BUTTON_Y -> RETRO_DEVICE_ID_JOYPAD_Y (Oeste / Izquierdo)
 * - KEYCODE_BUTTON_X -> RETRO_DEVICE_ID_JOYPAD_X (Norte / Superior)
 */
enum class RetroButton(
    val libretroKeyCode: Int,
    val defaultTitle: String,
    val defaultPositionHint: String,
    val isSpecialAction: Boolean = false
) {
    SOUTH(KeyEvent.KEYCODE_BUTTON_B, "Botón Inferior (Sur)", "SNES B · PS ✕ · NES/GBA B · N64/DC A · MD B"),
    EAST(KeyEvent.KEYCODE_BUTTON_A, "Botón Derecho (Este)", "SNES A · PS ○ · NES/GBA A · DC B · MD C"),
    WEST(KeyEvent.KEYCODE_BUTTON_Y, "Botón Izquierdo (Oeste)", "SNES Y · PS □ · N64 B · DC X · MD A"),
    NORTH(KeyEvent.KEYCODE_BUTTON_X, "Botón Superior (Norte)", "SNES X · PS △ · DC Y · MD Y"),
    L1(KeyEvent.KEYCODE_BUTTON_L1, "Gatillo L / L1", "Hombro izquierdo"),
    R1(KeyEvent.KEYCODE_BUTTON_R1, "Gatillo R / R1", "Hombro derecho"),
    L2(KeyEvent.KEYCODE_BUTTON_L2, "Gatillo L2 / Z", "Gatillo trasero izq. · Z en N64"),
    R2(KeyEvent.KEYCODE_BUTTON_R2, "Gatillo R2", "Gatillo trasero der."),
    L3(KeyEvent.KEYCODE_BUTTON_THUMBL, "Stick Izq. (L3)", "Click palanca izquierda"),
    R3(KeyEvent.KEYCODE_BUTTON_THUMBR, "Stick Der. (R3)", "Click palanca derecha"),
    SELECT(KeyEvent.KEYCODE_BUTTON_SELECT, "Select / Coin", "Botón secundario central"),
    START(KeyEvent.KEYCODE_BUTTON_START, "Start", "Botón de pausa / inicio"),
    UP(KeyEvent.KEYCODE_DPAD_UP, "Cruceta Arriba", "Dirección ↑"),
    DOWN(KeyEvent.KEYCODE_DPAD_DOWN, "Cruceta Abajo", "Dirección ↓"),
    LEFT(KeyEvent.KEYCODE_DPAD_LEFT, "Cruceta Izquierda", "Dirección ←"),
    RIGHT(KeyEvent.KEYCODE_DPAD_RIGHT, "Cruceta Derecha", "Dirección →"),
    MENU(0, "Menú en partida", "Abre/cierra pausa y guardado rápido", isSpecialAction = true),
    FAST_FORWARD(0, "Avance rápido", "Alterna velocidad 1x / 2x / 3x / 4x / 8x", isSpecialAction = true);

    fun labelForConsole(consoleId: String?): Pair<String, String> {
        val id = normalizeConsoleScope(consoleId) ?: return defaultTitle to defaultPositionHint
        return when (id) {
            "snes", "nds", "3ds" -> when (this) {
                SOUTH -> "B (Inferior)" to "Posición sur original"
                EAST -> "A (Derecho)" to "Posición este original"
                WEST -> "Y (Izquierdo)" to "Posición oeste original"
                NORTH -> "X (Superior)" to "Posición norte original"
                L1 -> "L" to "Hombro izquierdo"
                R1 -> "R" to "Hombro derecho"
                else -> defaultTitle to defaultPositionHint
            }
            "nes", "fds", "gb", "gbc", "gba", "mastersystem", "gamegear", "sg1000" -> when (this) {
                SOUTH -> "B (Inferior / Izq.)" to "Botón principal izquierdo original"
                EAST -> "A (Derecho)" to "Botón principal derecho original"
                WEST -> "Turbo B / Alt. Izq." to "Posición oeste (opcional)"
                NORTH -> "Turbo A / Alt. Sup." to "Posición norte (opcional)"
                L1 -> "L" to "Hombro izquierdo (GBA)"
                R1 -> "R" to "Hombro derecho (GBA)"
                else -> defaultTitle to defaultPositionHint
            }
            "psx", "ps1", "ps2", "psp" -> when (this) {
                SOUTH -> "✕ Cruz (Inferior)" to "Posición sur PlayStation"
                EAST -> "○ Círculo (Derecho)" to "Posición este PlayStation"
                WEST -> "□ Cuadrado (Izquierdo)" to "Posición oeste PlayStation"
                NORTH -> "△ Triángulo (Superior)" to "Posición norte PlayStation"
                L1 -> "L1" to "Hombro izquierdo"
                R1 -> "R1" to "Hombro derecho"
                L2 -> "L2" to "Gatillo trasero izq."
                R2 -> "R2" to "Gatillo trasero der."
                else -> defaultTitle to defaultPositionHint
            }
            "gamecube" -> when (this) {
                EAST -> "A (Botón verde central)" to "Botón principal A de GameCube"
                SOUTH -> "B (Botón rojo)" to "Botón secundario B de GameCube"
                NORTH -> "X (Botón derecho)" to "Botón lateral X de GameCube"
                WEST -> "Y (Botón superior)" to "Botón superior Y de GameCube"
                L2 -> "L (Gatillo izq.)" to "Gatillo izquierdo completo (L2)"
                R2 -> "R (Gatillo der.)" to "Gatillo derecho completo (R2)"
                R1 -> "Z (Botón superior der.)" to "Botón Z (R1)"
                L3 -> "L suave (L-Analog)" to "Presión media del gatillo L"
                R3 -> "R suave (R-Analog)" to "Presión media del gatillo R"
                else -> defaultTitle to defaultPositionHint
            }
            "megadrive", "megacd", "sega32x", "saturn" -> when (this) {
                WEST -> "A (Izquierdo)" to "Fila inferior izquierda Sega"
                SOUTH -> "B (Inferior)" to "Fila inferior central Sega"
                EAST -> "C (Derecho)" to "Fila inferior derecha Sega"
                NORTH -> "Y (Superior)" to "Mando 6 botones (centro superior)"
                L1 -> "X (L1)" to "Mando 6 botones (izq. superior)"
                R1 -> "Z (R1)" to "Mando 6 botones (der. superior)"
                else -> defaultTitle to defaultPositionHint
            }
            "n64" -> when (this) {
                SOUTH -> "A (Inferior)" to "Botón azul A original"
                WEST -> "B (Izquierdo)" to "Botón verde B original"
                L2 -> "Z (Gatillo L2)" to "Gatillo trasero Z original"
                L1 -> "L" to "Hombro izquierdo"
                R1 -> "R" to "Hombro derecho"
                EAST -> "C-Abajo / Aux." to "Botón este (o stick derecho para botones C)"
                NORTH -> "C-Izq. / Aux." to "Botón norte (o stick derecho para botones C)"
                else -> defaultTitle to defaultPositionHint
            }
            "dreamcast", "naomi" -> when (this) {
                SOUTH -> "A (Inferior)" to "Posición sur Dreamcast"
                EAST -> "B (Derecho)" to "Posición este Dreamcast"
                WEST -> "X (Izquierdo)" to "Posición oeste Dreamcast"
                NORTH -> "Y (Superior)" to "Posición norte Dreamcast"
                L1 -> "L (Hombro Izq.)" to "Gatillo izquierdo"
                R1 -> "R (Hombro Der.)" to "Gatillo derecho"
                L2 -> "L (Gatillo Izq.)" to "Gatillo analógico izquierdo"
                R2 -> "R (Gatillo Der.)" to "Gatillo analógico derecho"
                else -> defaultTitle to defaultPositionHint
            }
            "pcengine", "pcenginecd" -> when (this) {
                SOUTH -> "II (Inferior / Izq.)" to "Botón II original"
                EAST -> "I (Derecho)" to "Botón I original"
                SELECT -> "Select" to "Botón Select"
                START -> "Run (Start)" to "Botón Run"
                else -> defaultTitle to defaultPositionHint
            }
            "atari2600" -> when (this) {
                SOUTH -> "Disparo (Fire)" to "Botón principal Atari"
                SELECT -> "Game Select" to "Selector de modo"
                START -> "Game Reset" to "Reinicio de partida"
                else -> defaultTitle to defaultPositionHint
            }
            "arcade", "fbneo", "mame", "neogeo", "cps1", "cps2", "cps3" -> when (this) {
                SOUTH -> "Botón 1 (Inferior)" to "Acción principal / A Neo Geo"
                EAST -> "Botón 2 (Derecho)" to "Acción 2 / B Neo Geo"
                WEST -> "Botón 3 (Izquierdo)" to "Acción 3 / C Neo Geo"
                NORTH -> "Botón 4 (Superior)" to "Acción 4 / D Neo Geo"
                L1 -> "Botón 5 (L1)" to "Puño/Patada fuerte (6 botones)"
                R1 -> "Botón 6 (R1)" to "Puño/Patada fuerte (6 botones)"
                SELECT -> "Insertar moneda (Coin)" to "Crédito Arcade"
                START -> "Start 1P" to "Iniciar partida"
                else -> defaultTitle to defaultPositionHint
            }
            else -> defaultTitle to defaultPositionHint
        }
    }

    companion object {
        val DPAD_BUTTONS = setOf(UP, DOWN, LEFT, RIGHT)
    }
}

enum class ControllerPreset(val label: String, val description: String) {
    POSITIONAL_STANDARD(
        label = "Posicional original (Xbox / PS / Android)",
        description = "Mapea cada botón por su posición física real en la consola original (Sur→Sur, Este→Este, Oeste→Oeste, Norte→Norte)."
    ),
    NINTENDO_SWAPPED(
        label = "Invertir A↔B / X↔Y (Mandos tipo Nintendo)",
        description = "Útil solo si tu mando Bluetooth ya intercambia A/B y X/Y a nivel de hardware."
    );

    fun buildBindings(): Map<RetroButton, Int> {
        val base = linkedMapOf(
            // En Android (Xbox/PlayStation/Generic HID):
            // KEYCODE_BUTTON_A = Sur (abajo), KEYCODE_BUTTON_B = Este (derecha),
            // KEYCODE_BUTTON_X = Oeste (izquierda), KEYCODE_BUTTON_Y = Norte (arriba).
            RetroButton.SOUTH to KeyEvent.KEYCODE_BUTTON_A,
            RetroButton.EAST to KeyEvent.KEYCODE_BUTTON_B,
            RetroButton.WEST to KeyEvent.KEYCODE_BUTTON_X,
            RetroButton.NORTH to KeyEvent.KEYCODE_BUTTON_Y,
            RetroButton.L1 to KeyEvent.KEYCODE_BUTTON_L1,
            RetroButton.R1 to KeyEvent.KEYCODE_BUTTON_R1,
            RetroButton.L2 to KeyEvent.KEYCODE_BUTTON_L2,
            RetroButton.R2 to KeyEvent.KEYCODE_BUTTON_R2,
            RetroButton.L3 to KeyEvent.KEYCODE_BUTTON_THUMBL,
            RetroButton.R3 to KeyEvent.KEYCODE_BUTTON_THUMBR,
            RetroButton.SELECT to KeyEvent.KEYCODE_BUTTON_SELECT,
            RetroButton.START to KeyEvent.KEYCODE_BUTTON_START,
            RetroButton.UP to KeyEvent.KEYCODE_DPAD_UP,
            RetroButton.DOWN to KeyEvent.KEYCODE_DPAD_DOWN,
            RetroButton.LEFT to KeyEvent.KEYCODE_DPAD_LEFT,
            RetroButton.RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT,
            RetroButton.MENU to KeyEvent.KEYCODE_BUTTON_MODE,
            RetroButton.FAST_FORWARD to UNBOUND_KEYCODE
        )
        if (this == NINTENDO_SWAPPED) {
            base[RetroButton.SOUTH] = KeyEvent.KEYCODE_BUTTON_B
            base[RetroButton.EAST] = KeyEvent.KEYCODE_BUTTON_A
            base[RetroButton.WEST] = KeyEvent.KEYCODE_BUTTON_Y
            base[RetroButton.NORTH] = KeyEvent.KEYCODE_BUTTON_X
        }
        return base
    }
}

data class ConnectedGamepadInfo(
    val deviceId: Int,
    val name: String,
    val controllerNumber: Int
)

data class DpadDirectionState(
    val up: Boolean = false,
    val down: Boolean = false,
    val left: Boolean = false,
    val right: Boolean = false
) {
    val axisX: Float
        get() = (if (right) 1f else 0f) + (if (left) -1f else 0f)

    val axisY: Float
        get() = (if (down) 1f else 0f) + (if (up) -1f else 0f)
}

data class ConsoleRemapScope(
    val id: String?,
    val label: String
)

const val UNBOUND_KEYCODE = 0

@Serializable
data class ControllerMappingConfig(
    val globalBindings: Map<String, Int> = emptyMap(),
    val consoleOverrides: Map<String, Map<String, Int>> = emptyMap()
) {
    fun effectiveBindings(consoleId: String? = null): Map<RetroButton, Int> {
        val result = ControllerPreset.POSITIONAL_STANDARD.buildBindings().toMutableMap()
        val scope = normalizeConsoleScope(consoleId)
        if (scope == "gamecube") {
            // Dolphin Libretro asigna RetroPad A/B/X/Y literalmente a los botones A/B/X/Y de GameCube,
            // R1 a Z y L2/R2 a los gatillos L/R. Ajustamos la base posicional para que un mando físico
            // Xbox/PS/Android coincida con el mando real de GameCube (Sur=A, Oeste=B, Este=X, Norte=Y).
            result[RetroButton.EAST] = KeyEvent.KEYCODE_BUTTON_A    // Sur -> GC A
            result[RetroButton.SOUTH] = KeyEvent.KEYCODE_BUTTON_X   // Oeste -> GC B
            result[RetroButton.NORTH] = KeyEvent.KEYCODE_BUTTON_B   // Este -> GC X
            result[RetroButton.WEST] = KeyEvent.KEYCODE_BUTTON_Y    // Norte -> GC Y
            result[RetroButton.R1] = KeyEvent.KEYCODE_BUTTON_R1     // R1 -> GC Z
            result[RetroButton.L2] = KeyEvent.KEYCODE_BUTTON_L2     // L2 -> GC L
            result[RetroButton.R2] = KeyEvent.KEYCODE_BUTTON_R2     // R2 -> GC R
            result[RetroButton.L3] = KeyEvent.KEYCODE_BUTTON_L1     // L1 -> GC L suave
            result[RetroButton.L1] = KeyEvent.KEYCODE_BUTTON_THUMBL // Stick izq -> Aux
        }
        applyRawOverrides(result, globalBindings)
        if (scope != null) {
            consoleOverrides[scope]?.let { applyRawOverrides(result, it) }
        }
        return result
    }

    fun hasConsoleOverride(consoleId: String?): Boolean {
        val scope = normalizeConsoleScope(consoleId) ?: return false
        return consoleOverrides[scope]?.isNotEmpty() == true
    }

    fun isDpadCustomized(consoleId: String?): Boolean {
        val eff = effectiveBindings(consoleId)
        return eff[RetroButton.UP] != KeyEvent.KEYCODE_DPAD_UP ||
            eff[RetroButton.DOWN] != KeyEvent.KEYCODE_DPAD_DOWN ||
            eff[RetroButton.LEFT] != KeyEvent.KEYCODE_DPAD_LEFT ||
            eff[RetroButton.RIGHT] != KeyEvent.KEYCODE_DPAD_RIGHT
    }

    fun resolvePhysicalKey(consoleId: String?, physicalKeyCode: Int): RetroButton? {
        if (physicalKeyCode == UNBOUND_KEYCODE) return null
        val eff = effectiveBindings(consoleId)
        eff.entries.firstOrNull { it.value == physicalKeyCode }?.key?.let { return it }

        // Atajos de teclado físico para pruebas rápidas (si no fueron remapeados por el usuario)
        return when (physicalKeyCode) {
            KeyEvent.KEYCODE_Z -> RetroButton.SOUTH
            KeyEvent.KEYCODE_X -> RetroButton.EAST
            KeyEvent.KEYCODE_A -> RetroButton.WEST
            KeyEvent.KEYCODE_S -> RetroButton.NORTH
            KeyEvent.KEYCODE_Q -> RetroButton.L1
            KeyEvent.KEYCODE_W -> RetroButton.R1
            KeyEvent.KEYCODE_ENTER -> RetroButton.START
            KeyEvent.KEYCODE_SHIFT_RIGHT -> RetroButton.SELECT
            else -> null
        }
    }

    fun rebind(consoleId: String?, target: RetroButton, physicalKeyCode: Int): ControllerMappingConfig {
        val scope = normalizeConsoleScope(consoleId)
        val currentEffective = effectiveBindings(scope)
        val previousKeyForTarget = currentEffective[target] ?: UNBOUND_KEYCODE
        val conflictingButton = if (physicalKeyCode != UNBOUND_KEYCODE) {
            currentEffective.entries.firstOrNull { it.key != target && it.value == physicalKeyCode }?.key
        } else {
            null
        }

        if (scope == null) {
            val nextGlobal = globalBindings.toMutableMap()
            nextGlobal[target.name] = physicalKeyCode
            if (conflictingButton != null) {
                nextGlobal[conflictingButton.name] = previousKeyForTarget
            }
            return copy(globalBindings = nextGlobal)
        }

        val nextOverrides = consoleOverrides.toMutableMap()
        val scopeMap = (nextOverrides[scope] ?: emptyMap()).toMutableMap()
        scopeMap[target.name] = physicalKeyCode
        if (conflictingButton != null) {
            scopeMap[conflictingButton.name] = previousKeyForTarget
        }
        nextOverrides[scope] = scopeMap
        return copy(consoleOverrides = nextOverrides)
    }

    fun unbind(consoleId: String?, target: RetroButton): ControllerMappingConfig {
        return rebind(consoleId, target, UNBOUND_KEYCODE)
    }

    fun applyPreset(consoleId: String?, preset: ControllerPreset): ControllerMappingConfig {
        val scope = normalizeConsoleScope(consoleId)
        val presetRaw = preset.buildBindings().mapKeys { it.key.name }
        return if (scope == null) {
            if (preset == ControllerPreset.POSITIONAL_STANDARD) {
                copy(globalBindings = emptyMap())
            } else {
                copy(globalBindings = presetRaw)
            }
        } else {
            val nextOverrides = consoleOverrides.toMutableMap()
            nextOverrides[scope] = presetRaw
            copy(consoleOverrides = nextOverrides)
        }
    }

    fun resetScope(consoleId: String?): ControllerMappingConfig {
        val scope = normalizeConsoleScope(consoleId)
        return if (scope == null) {
            copy(globalBindings = emptyMap())
        } else {
            val nextOverrides = consoleOverrides.toMutableMap()
            nextOverrides.remove(scope)
            copy(consoleOverrides = nextOverrides)
        }
    }

    fun resetAll(): ControllerMappingConfig = ControllerMappingConfig()

    private fun applyRawOverrides(target: MutableMap<RetroButton, Int>, raw: Map<String, Int>) {
        raw.forEach { (name, keyCode) ->
            val button = runCatching { RetroButton.valueOf(name) }.getOrNull() ?: return@forEach
            target[button] = keyCode
        }
    }
}

fun normalizeConsoleScope(consoleId: String?): String? {
    val clean = consoleId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return when (clean) {
        "sfc", "snes-msu1", "sufami", "satellaview" -> "snes"
        "famicom", "nes3d" -> "nes"
        "gameboy" -> "gb"
        "n64dd" -> "n64"
        "ds", "dsi" -> "nds"
        "n3ds" -> "3ds"
        "gc" -> "gamecube"
        "ps1" -> "psx"
        "genesis", "md", "megadrive-msu" -> "megadrive"
        "segacd" -> "megacd"
        "32x" -> "sega32x"
        "sms" -> "mastersystem"
        "gg" -> "gamegear"
        "dc" -> "dreamcast"
        "naomigd", "naomi2" -> "naomi"
        "fbneo", "mame", "cps1", "cps2", "cps3", "neogeo" -> "arcade"
        else -> clean
    }
}

object ControllerMappingHelper {
    const val HAT_DPAD_THRESHOLD = 0.5f
    const val ANALOG_DPAD_THRESHOLD = 0.38f

    /**
     * Combina la cruceta física (HAT) con los sticks analógicos para juegos/consolas de solo cruceta.
     * - En consolas sin stick analógico original (`includeRightStick = true`), tanto el stick izquierdo
     *   como el derecho actúan como cruceta (incluyendo diagonales) sin interferir con el HAT.
     * - En consolas con stick analógico nativo donde el usuario active el modo manualmente,
     *   solo el stick izquierdo espeja hacia la cruceta para dejar libre el stick derecho.
     */
    fun resolveMergedDpadState(
        hatX: Float,
        hatY: Float,
        leftStickX: Float,
        leftStickY: Float,
        rightStickX: Float,
        rightStickY: Float,
        analogAsDpad: Boolean,
        includeRightStick: Boolean
    ): DpadDirectionState {
        val left = hatX <= -HAT_DPAD_THRESHOLD ||
            (analogAsDpad && (leftStickX <= -ANALOG_DPAD_THRESHOLD || (includeRightStick && rightStickX <= -ANALOG_DPAD_THRESHOLD)))
        val right = hatX >= HAT_DPAD_THRESHOLD ||
            (analogAsDpad && (leftStickX >= ANALOG_DPAD_THRESHOLD || (includeRightStick && rightStickX >= ANALOG_DPAD_THRESHOLD)))
        val up = hatY <= -HAT_DPAD_THRESHOLD ||
            (analogAsDpad && (leftStickY <= -ANALOG_DPAD_THRESHOLD || (includeRightStick && rightStickY <= -ANALOG_DPAD_THRESHOLD)))
        val down = hatY >= HAT_DPAD_THRESHOLD ||
            (analogAsDpad && (leftStickY >= ANALOG_DPAD_THRESHOLD || (includeRightStick && rightStickY >= ANALOG_DPAD_THRESHOLD)))
        return DpadDirectionState(
            up = up && !down,
            down = down && !up,
            left = left && !right,
            right = right && !left
        )
    }

    val REMAP_SCOPES: List<ConsoleRemapScope> = listOf(
        ConsoleRemapScope(null, "Global"),
        ConsoleRemapScope("snes", "SNES"),
        ConsoleRemapScope("nes", "NES"),
        ConsoleRemapScope("gba", "GBA"),
        ConsoleRemapScope("gb", "GB / GBC"),
        ConsoleRemapScope("n64", "N64"),
        ConsoleRemapScope("nds", "NDS"),
        ConsoleRemapScope("3ds", "3DS"),
        ConsoleRemapScope("gamecube", "GameCube"),
        ConsoleRemapScope("wii", "Wii"),
        ConsoleRemapScope("psx", "PS1"),
        ConsoleRemapScope("ps2", "PS2"),
        ConsoleRemapScope("psp", "PSP"),
        ConsoleRemapScope("megadrive", "Mega Drive"),
        ConsoleRemapScope("saturn", "Saturn"),
        ConsoleRemapScope("dreamcast", "Dreamcast"),
        ConsoleRemapScope("arcade", "Arcade"),
        ConsoleRemapScope("pcengine", "PC Engine")
    )

    fun buttonsForScope(consoleId: String?): List<RetroButton> {
        val scope = normalizeConsoleScope(consoleId)
        return when (scope) {
            "nes", "fds", "gb", "gbc", "mastersystem", "gamegear", "sg1000", "pcengine", "pcenginecd" -> listOf(
                RetroButton.SOUTH, RetroButton.EAST, RetroButton.WEST, RetroButton.NORTH,
                RetroButton.SELECT, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "atari2600" -> listOf(
                RetroButton.SOUTH, RetroButton.SELECT, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "gba" -> listOf(
                RetroButton.SOUTH, RetroButton.EAST, RetroButton.L1, RetroButton.R1,
                RetroButton.SELECT, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "snes", "nds", "arcade" -> listOf(
                RetroButton.SOUTH, RetroButton.EAST, RetroButton.WEST, RetroButton.NORTH,
                RetroButton.L1, RetroButton.R1, RetroButton.SELECT, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "megadrive", "megacd", "sega32x" -> listOf(
                RetroButton.WEST, RetroButton.SOUTH, RetroButton.EAST, RetroButton.NORTH,
                RetroButton.L1, RetroButton.R1, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "n64" -> listOf(
                RetroButton.SOUTH, RetroButton.WEST, RetroButton.L2,
                RetroButton.L1, RetroButton.R1, RetroButton.EAST, RetroButton.NORTH,
                RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "psp" -> listOf(
                RetroButton.SOUTH, RetroButton.EAST, RetroButton.WEST, RetroButton.NORTH,
                RetroButton.L1, RetroButton.R1, RetroButton.SELECT, RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "gamecube" -> listOf(
                RetroButton.EAST, RetroButton.SOUTH, RetroButton.NORTH, RetroButton.WEST,
                RetroButton.L2, RetroButton.R2, RetroButton.R1, RetroButton.L3, RetroButton.R3,
                RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            "dreamcast", "naomi" -> listOf(
                RetroButton.SOUTH, RetroButton.EAST, RetroButton.WEST, RetroButton.NORTH,
                RetroButton.L1, RetroButton.R1, RetroButton.L2, RetroButton.R2,
                RetroButton.START,
                RetroButton.UP, RetroButton.DOWN, RetroButton.LEFT, RetroButton.RIGHT,
                RetroButton.MENU, RetroButton.FAST_FORWARD
            )
            else -> RetroButton.entries
        }
    }

    fun isCapturablePhysicalKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_C,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_Z,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_BUTTON_1,
            KeyEvent.KEYCODE_BUTTON_2,
            KeyEvent.KEYCODE_BUTTON_3,
            KeyEvent.KEYCODE_BUTTON_4,
            KeyEvent.KEYCODE_BUTTON_5,
            KeyEvent.KEYCODE_BUTTON_6,
            KeyEvent.KEYCODE_BUTTON_7,
            KeyEvent.KEYCODE_BUTTON_8,
            KeyEvent.KEYCODE_BUTTON_9,
            KeyEvent.KEYCODE_BUTTON_10,
            KeyEvent.KEYCODE_BUTTON_11,
            KeyEvent.KEYCODE_BUTTON_12,
            KeyEvent.KEYCODE_BUTTON_13,
            KeyEvent.KEYCODE_BUTTON_14,
            KeyEvent.KEYCODE_BUTTON_15,
            KeyEvent.KEYCODE_BUTTON_16 -> true
            else -> false
        }
    }

    fun formatPhysicalKeyLabel(keyCode: Int): String {
        return when (keyCode) {
            UNBOUND_KEYCODE -> "Sin asignar"
            KeyEvent.KEYCODE_BUTTON_A -> "Sur (A Xbox / ✕ PS)"
            KeyEvent.KEYCODE_BUTTON_B -> "Este (B Xbox / ○ PS)"
            KeyEvent.KEYCODE_BUTTON_X -> "Oeste (X Xbox / □ PS)"
            KeyEvent.KEYCODE_BUTTON_Y -> "Norte (Y Xbox / △ PS)"
            KeyEvent.KEYCODE_BUTTON_C -> "Botón C"
            KeyEvent.KEYCODE_BUTTON_Z -> "Botón Z"
            KeyEvent.KEYCODE_BUTTON_L1 -> "L1 / LB"
            KeyEvent.KEYCODE_BUTTON_R1 -> "R1 / RB"
            KeyEvent.KEYCODE_BUTTON_L2 -> "L2 / LT"
            KeyEvent.KEYCODE_BUTTON_R2 -> "R2 / RT"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3 (Stick Izq.)"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3 (Stick Der.)"
            KeyEvent.KEYCODE_BUTTON_START -> "Start / Options"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "Select / Share"
            KeyEvent.KEYCODE_BUTTON_MODE -> "Guía / Home"
            KeyEvent.KEYCODE_DPAD_UP -> "Cruceta ↑"
            KeyEvent.KEYCODE_DPAD_DOWN -> "Cruceta ↓"
            KeyEvent.KEYCODE_DPAD_LEFT -> "Cruceta ←"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "Cruceta →"
            else -> runCatching {
                KeyEvent.keyCodeToString(keyCode)
                    .removePrefix("KEYCODE_")
                    .replace("BUTTON_", "Botón ")
                    .replace('_', ' ')
            }.getOrDefault("Tecla #$keyCode")
        }
    }

    fun listConnectedGamepads(): List<ConnectedGamepadInfo> {
        return runCatching {
            buildList {
                for (id in InputDevice.getDeviceIds()) {
                    val device = InputDevice.getDevice(id) ?: continue
                    if (device.isVirtual) continue
                    val sources = device.sources
                    val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    val isJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                    if (!isGamepad && !isJoystick) continue
                    add(
                        ConnectedGamepadInfo(
                            deviceId = id,
                            name = device.name?.trim().orEmpty().ifBlank { "Mando físico #$id" },
                            controllerNumber = device.controllerNumber.coerceAtLeast(1)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
