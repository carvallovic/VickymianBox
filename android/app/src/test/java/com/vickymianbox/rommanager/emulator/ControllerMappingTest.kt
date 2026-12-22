package com.vickymianbox.rommanager.emulator

import android.view.KeyEvent
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerMappingTest {

    @Test
    fun defaultMappingUsesOriginalPhysicalPositionNotButtonName() {
        val config = ControllerMappingConfig()

        // En Android (mando Xbox / PlayStation / estándar):
        // KEYCODE_BUTTON_A = Sur (abajo), KEYCODE_BUTTON_B = Este (derecha),
        // KEYCODE_BUTTON_X = Oeste (izquierda), KEYCODE_BUTTON_Y = Norte (arriba).
        // En LibretroDroid (RetroPad):
        // KEYCODE_BUTTON_B = JOYPAD_B (Sur), KEYCODE_BUTTON_A = JOYPAD_A (Este),
        // KEYCODE_BUTTON_Y = JOYPAD_Y (Oeste), KEYCODE_BUTTON_X = JOYPAD_X (Norte).
        val consoles = listOf("snes", "nes", "gba", "psx", "psp", "megadrive", "n64", "dreamcast", "arcade")
        for (console in consoles) {
            val south = config.resolvePhysicalKey(console, KeyEvent.KEYCODE_BUTTON_A)
            val east = config.resolvePhysicalKey(console, KeyEvent.KEYCODE_BUTTON_B)
            val west = config.resolvePhysicalKey(console, KeyEvent.KEYCODE_BUTTON_X)
            val north = config.resolvePhysicalKey(console, KeyEvent.KEYCODE_BUTTON_Y)

            assertEquals("Sur en $console", RetroButton.SOUTH, south)
            assertEquals("Este en $console", RetroButton.EAST, east)
            assertEquals("Oeste en $console", RetroButton.WEST, west)
            assertEquals("Norte en $console", RetroButton.NORTH, north)

            assertEquals(KeyEvent.KEYCODE_BUTTON_B, south!!.libretroKeyCode)
            assertEquals(KeyEvent.KEYCODE_BUTTON_A, east!!.libretroKeyCode)
            assertEquals(KeyEvent.KEYCODE_BUTTON_Y, west!!.libretroKeyCode)
            assertEquals(KeyEvent.KEYCODE_BUTTON_X, north!!.libretroKeyCode)
        }
    }

    @Test
    fun rebindSwapsConflictingButtonCleanly() {
        val initial = ControllerMappingConfig()

        // Asignar botón físico Este (KEYCODE_BUTTON_B) al botón lógico SOUTH:
        // debe intercambiar automáticamente EAST para usar KEYCODE_BUTTON_A sin dejar botones duplicados.
        val updated = initial.rebind(consoleId = null, target = RetroButton.SOUTH, physicalKeyCode = KeyEvent.KEYCODE_BUTTON_B)

        assertEquals(RetroButton.SOUTH, updated.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(RetroButton.EAST, updated.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_A))
    }

    @Test
    fun consoleOverrideTakesPrecedenceAndInheritsRestFromGlobal() {
        val globalChanged = ControllerMappingConfig()
            .rebind(consoleId = null, target = RetroButton.FAST_FORWARD, physicalKeyCode = KeyEvent.KEYCODE_BUTTON_THUMBR)

        // Personalizamos solo N64 para poner Z (L2) en R1
        val withN64Override = globalChanged
            .rebind(consoleId = "n64", target = RetroButton.L2, physicalKeyCode = KeyEvent.KEYCODE_BUTTON_R1)

        assertTrue(withN64Override.hasConsoleOverride("n64"))
        assertFalse(withN64Override.hasConsoleOverride("snes"))

        // En N64 aplica el override y además hereda FAST_FORWARD de Global
        assertEquals(RetroButton.L2, withN64Override.resolvePhysicalKey("n64", KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(RetroButton.R1, withN64Override.resolvePhysicalKey("n64", KeyEvent.KEYCODE_BUTTON_L2))
        assertEquals(RetroButton.FAST_FORWARD, withN64Override.resolvePhysicalKey("n64", KeyEvent.KEYCODE_BUTTON_THUMBR))

        // En SNES no se afecta L2/R1 y también hereda FAST_FORWARD de Global
        assertEquals(RetroButton.R1, withN64Override.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(RetroButton.L2, withN64Override.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_L2))
        assertEquals(RetroButton.FAST_FORWARD, withN64Override.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_THUMBR))

        // Al restablecer N64 vuelve a heredar todo de Global
        val resetN64 = withN64Override.resetScope("n64")
        assertFalse(resetN64.hasConsoleOverride("n64"))
        assertEquals(RetroButton.R1, resetN64.resolvePhysicalKey("n64", KeyEvent.KEYCODE_BUTTON_R1))
    }

    @Test
    fun nintendoSwappedPresetAndUnbindWorkCorrectly() {
        val swapped = ControllerMappingConfig().applyPreset(null, ControllerPreset.NINTENDO_SWAPPED)
        assertEquals(RetroButton.SOUTH, swapped.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(RetroButton.EAST, swapped.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(RetroButton.WEST, swapped.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_Y))
        assertEquals(RetroButton.NORTH, swapped.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_X))

        val unbound = swapped.unbind(null, RetroButton.MENU)
        assertNull(unbound.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_MODE))
    }

    @Test
    fun jsonRoundTripPreservesGlobalAndConsoleOverrides() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = ControllerMappingConfig()
            .rebind(null, RetroButton.FAST_FORWARD, KeyEvent.KEYCODE_BUTTON_THUMBL)
            .rebind("ps1", RetroButton.SOUTH, KeyEvent.KEYCODE_BUTTON_B)

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<ControllerMappingConfig>(encoded)

        assertEquals(original, decoded)
        assertTrue(decoded.hasConsoleOverride("psx"))
        assertEquals(RetroButton.FAST_FORWARD, decoded.resolvePhysicalKey("snes", KeyEvent.KEYCODE_BUTTON_THUMBL))
        assertEquals(RetroButton.SOUTH, decoded.resolvePhysicalKey("psx", KeyEvent.KEYCODE_BUTTON_B))
    }

    @Test
    fun consoleLabelsMatchOriginalConsoleButtons() {
        assertEquals("✕ Cruz (Inferior)", RetroButton.SOUTH.labelForConsole("psx").first)
        assertEquals("○ Círculo (Derecho)", RetroButton.EAST.labelForConsole("ps1").first)
        assertEquals("B (Inferior)", RetroButton.SOUTH.labelForConsole("snes").first)
        assertEquals("A (Derecho)", RetroButton.EAST.labelForConsole("snes").first)
        assertEquals("A (Inferior)", RetroButton.SOUTH.labelForConsole("n64").first)
        assertEquals("B (Izquierdo)", RetroButton.WEST.labelForConsole("n64").first)
        assertEquals("A (Inferior)", RetroButton.SOUTH.labelForConsole("dreamcast").first)
        assertEquals("B (Derecho)", RetroButton.EAST.labelForConsole("dreamcast").first)
        assertEquals("C (Derecho)", RetroButton.EAST.labelForConsole("megadrive").first)
    }

    @Test
    fun mergedDpadSupportsBothAnalogSticksOnDpadOnlyConsolesAndRespectsDeadzone() {
        // Dentro de la zona muerta (drift leve) no activa ninguna dirección
        val idle = ControllerMappingHelper.resolveMergedDpadState(
            hatX = 0f, hatY = 0f,
            leftStickX = 0.20f, leftStickY = -0.15f,
            rightStickX = -0.25f, rightStickY = 0.30f,
            analogAsDpad = true,
            includeRightStick = true
        )
        assertFalse(idle.up || idle.down || idle.left || idle.right)
        assertEquals(0f, idle.axisX, 0.001f)
        assertEquals(0f, idle.axisY, 0.001f)

        // Stick izquierdo en diagonal arriba-derecha
        val leftDiag = ControllerMappingHelper.resolveMergedDpadState(
            hatX = 0f, hatY = 0f,
            leftStickX = 0.72f, leftStickY = -0.72f,
            rightStickX = 0f, rightStickY = 0f,
            analogAsDpad = true,
            includeRightStick = true
        )
        assertTrue(leftDiag.up && leftDiag.right)
        assertEquals(1f, leftDiag.axisX, 0.001f)
        assertEquals(-1f, leftDiag.axisY, 0.001f)

        // Stick derecho en consola de solo cruceta (SNES/GBA/NES) también mueve la cruceta
        val rightStickDpad = ControllerMappingHelper.resolveMergedDpadState(
            hatX = 0f, hatY = 0f,
            leftStickX = 0f, leftStickY = 0f,
            rightStickX = -0.8f, rightStickY = 0.6f,
            analogAsDpad = true,
            includeRightStick = true
        )
        assertTrue(rightStickDpad.left && rightStickDpad.down)

        // En consola con análogo nativo (includeRightStick = false), el stick derecho no mueve la cruceta
        val rightStickIgnored = ControllerMappingHelper.resolveMergedDpadState(
            hatX = 0f, hatY = 0f,
            leftStickX = 0f, leftStickY = 0f,
            rightStickX = -0.9f, rightStickY = 0.9f,
            analogAsDpad = true,
            includeRightStick = false
        )
        assertFalse(rightStickIgnored.left || rightStickIgnored.down)

        // HAT físico se mantiene activo aunque los sticks estén en reposo
        val hatHeld = ControllerMappingHelper.resolveMergedDpadState(
            hatX = 1f, hatY = 0f,
            leftStickX = 0f, leftStickY = 0f,
            rightStickX = 0f, rightStickY = 0f,
            analogAsDpad = true,
            includeRightStick = true
        )
        assertTrue(hatHeld.right)
        assertEquals(1f, hatHeld.axisX, 0.001f)
    }

    @Test
    fun gameCubePositionalMappingAlignsWithDolphinLibretroButtonsAndTouchLayout() {
        val config = ControllerMappingConfig()

        // Mando físico Xbox/PS/Android en GameCube (Dolphin mapea A/B/X/Y por letra literal):
        // Sur (KEYCODE_BUTTON_A) -> GC A (RetroButton.EAST -> JOYPAD_A)
        assertEquals(RetroButton.EAST, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, RetroButton.EAST.libretroKeyCode)
        // Oeste (KEYCODE_BUTTON_X) -> GC B (RetroButton.SOUTH -> JOYPAD_B)
        assertEquals(RetroButton.SOUTH, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, RetroButton.SOUTH.libretroKeyCode)
        // Este (KEYCODE_BUTTON_B) -> GC X (RetroButton.NORTH -> JOYPAD_X)
        assertEquals(RetroButton.NORTH, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, RetroButton.NORTH.libretroKeyCode)
        // Norte (KEYCODE_BUTTON_Y) -> GC Y (RetroButton.WEST -> JOYPAD_Y)
        assertEquals(RetroButton.WEST, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_Y))
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, RetroButton.WEST.libretroKeyCode)
        // R1 -> GC Z, L2 -> GC L, R2 -> GC R
        assertEquals(RetroButton.R1, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(RetroButton.L2, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_L2))
        assertEquals(RetroButton.R2, config.resolvePhysicalKey("gamecube", KeyEvent.KEYCODE_BUTTON_R2))

        // Controles táctiles GameCube coinciden con Dolphin
        val gcTouch = GamepadLayoutFactory.forConsole("gamecube")
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, gcTouch.bottomButton.keyCode)
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, gcTouch.leftButton.keyCode)
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, gcTouch.rightButton.keyCode)
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, gcTouch.topButton.keyCode)

        // PS2 mantiene el mapeo posicional estándar DualShock 2 (Sur=✕, Este=○, Oeste=□, Norte=△)
        assertEquals(RetroButton.SOUTH, config.resolvePhysicalKey("ps2", KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(RetroButton.EAST, config.resolvePhysicalKey("ps2", KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(RetroButton.WEST, config.resolvePhysicalKey("ps2", KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(RetroButton.NORTH, config.resolvePhysicalKey("ps2", KeyEvent.KEYCODE_BUTTON_Y))
    }
}
