package com.vickymianbox.rommanager.emulator

import android.view.InputDevice
import android.view.KeyEvent

data class TouchButtonSpec(
    val label: String,
    val keyCode: Int
)

data class GamepadLayoutProfile(
    val consoleId: String,
    val showXYButtons: Boolean,
    val showShoulders: Boolean,
    val showL2R2: Boolean,
    val showAnalogStick: Boolean,
    val showSelect: Boolean = true,
    val topButton: TouchButtonSpec = TouchButtonSpec("X", KeyEvent.KEYCODE_BUTTON_X),
    val bottomButton: TouchButtonSpec = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
    val leftButton: TouchButtonSpec = TouchButtonSpec("Y", KeyEvent.KEYCODE_BUTTON_Y),
    val rightButton: TouchButtonSpec = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
)

object GamepadLayoutFactory {
    fun forConsole(consoleId: String): GamepadLayoutProfile {
        return when (consoleId.lowercase()) {
            "nes", "fds", "gb", "gbc", "mastersystem", "gamegear", "sg1000", "pcengine", "pcenginecd" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = false,
                    showShoulders = false,
                    showL2R2 = false,
                    showAnalogStick = false,
                    bottomButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "atari2600" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = false,
                    showShoulders = false,
                    showL2R2 = false,
                    showAnalogStick = false,
                    bottomButton = TouchButtonSpec("FIRE", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "gba" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = false,
                    showShoulders = true,
                    showL2R2 = false,
                    showAnalogStick = false,
                    bottomButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "megadrive", "megacd", "sega32x", "saturn" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = consoleId.equals("saturn", ignoreCase = true),
                    showAnalogStick = false,
                    showSelect = false,
                    topButton = TouchButtonSpec("Y", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("C", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "psx", "ps1", "ps2" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    topButton = TouchButtonSpec("△", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("□", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("✕", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("○", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "3ds", "n3ds" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    topButton = TouchButtonSpec("X", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("Y", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "gamecube", "gc" -> {
                // Dolphin Libretro mapea RetroPad A/B/X/Y literalmente a GameCube A/B/X/Y
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    showSelect = false,
                    topButton = TouchButtonSpec("Y", KeyEvent.KEYCODE_BUTTON_Y),
                    leftButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    bottomButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A),
                    rightButton = TouchButtonSpec("X", KeyEvent.KEYCODE_BUTTON_X)
                )
            }

            "wii", "wiiware" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    showSelect = true,
                    topButton = TouchButtonSpec("1", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("2", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "psp" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = false,
                    showAnalogStick = true,
                    topButton = TouchButtonSpec("△", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("□", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("✕", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("○", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "n64" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    topButton = TouchButtonSpec("C←", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("C↓", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            "dreamcast", "naomi" -> {
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = true,
                    showAnalogStick = true,
                    showSelect = false,
                    topButton = TouchButtonSpec("Y", KeyEvent.KEYCODE_BUTTON_X),
                    leftButton = TouchButtonSpec("X", KeyEvent.KEYCODE_BUTTON_Y),
                    bottomButton = TouchButtonSpec("A", KeyEvent.KEYCODE_BUTTON_B),
                    rightButton = TouchButtonSpec("B", KeyEvent.KEYCODE_BUTTON_A)
                )
            }

            else -> {
                // SNES, NDS, Arcade/FBNeo, Neo Geo, CPS1/2/3
                GamepadLayoutProfile(
                    consoleId = consoleId,
                    showXYButtons = true,
                    showShoulders = true,
                    showL2R2 = false,
                    showAnalogStick = false
                )
            }
        }
    }

    fun hasPhysicalGamepadConnected(): Boolean {
        return runCatching {
            InputDevice.getDeviceIds().any { id ->
                val device = InputDevice.getDevice(id) ?: return@any false
                if (device.isVirtual) return@any false
                val sources = device.sources
                val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                val isJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                isGamepad || isJoystick
            }
        }.getOrDefault(false)
    }
}
