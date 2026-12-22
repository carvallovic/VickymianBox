package com.vickymianbox.rommanager.emulator

import com.vickymianbox.rommanager.player.PlayerActivity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlayerAndBiosTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun loadRegistry(): SystemRuntimeRegistry {
        val file = listOf(
            File("../config/systems-runtime.json"),
            File("../../config/systems-runtime.json"),
            File("config/systems-runtime.json")
        ).first { it.exists() }
        return file.inputStream().use { SystemRuntimeRegistry.fromInputStream(it) }
    }

    @Test
    fun saveStateManagerPersistsSrmSlotsAndThumbnailsAtomically() {
        val savesDir = tempFolder.newFolder("saves")
        val statesDir = tempFolder.newFolder("states")
        val logsDir = tempFolder.newFolder("logs")

        val manager = SaveStateManager(savesDir, statesDir, logsDir, "Super Mario World (USA).sfc")
        assertEquals("Super Mario World (USA)", manager.romBaseKey)

        val srmData = byteArrayOf(0x01, 0x02, 0x7F, 0x42)
        assertTrue(manager.writeSrmBytes(srmData))
        assertArrayEquals(srmData, manager.readSrmBytes())
        assertTrue(File(savesDir, "Super Mario World (USA).srm").exists())

        val stateData = ByteArray(512) { (it % 127).toByte() }
        val thumbPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val slot1 = manager.writeStateSlot(1, stateData, thumbPng)
        assertTrue(slot1.exists)
        assertEquals(512L, slot1.sizeBytes)
        assertTrue(slot1.thumbnailFile.exists())
        assertArrayEquals(stateData, manager.readStateSlot(1))

        val allSlots = manager.listSlots()
        assertEquals(SaveStateManager.MAX_SLOTS, allSlots.size)
        assertTrue(allSlots[0].exists)
        assertFalse(allSlots[1].exists)
    }

    @Test
    fun biosManagerListsConsolesAndValidatesMd5() {
        val registry = loadRegistry()
        val dataDir = tempFolder.newFolder("data")
        val cacheDir = tempFolder.newFolder("cache")
        val layout = VickymianStorageLayout(dataDir, cacheDir, registry.storageConfig)
        layout.ensureBaseDirectories()

        val initial = BiosManager.listAllBiosStatuses(registry, layout)
        assertTrue("Debe listar consolas con requisitos BIOS", initial.isNotEmpty())
        val psxSummary = initial.firstOrNull { it.consoleId == "psx" }
        assertNotNull(psxSummary)
        assertTrue(psxSummary!!.items.none { it.exists })

        // Colocar un archivo dummy con nombre neogeo.zip (sin md5 fijo -> presente = ready)
        val neoDir = layout.biosDir("neogeo").apply { mkdirs() }
        val neoBios = File(neoDir, "neogeo.zip").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }

        val updated = BiosManager.listAllBiosStatuses(registry, layout)
        val neoSummary = updated.first { it.consoleId == "neogeo" }
        assertTrue(neoSummary.allRequiredReady)
        assertTrue(BiosManager.deleteBios(neoBios))
    }

    @Test
    fun gamepadLayoutAdaptsPerConsole() {
        val nes = GamepadLayoutFactory.forConsole("nes")
        assertFalse(nes.showXYButtons)
        assertFalse(nes.showShoulders)

        val gba = GamepadLayoutFactory.forConsole("gba")
        assertFalse(gba.showXYButtons)
        assertTrue(gba.showShoulders)

        val snes = GamepadLayoutFactory.forConsole("snes")
        assertTrue(snes.showXYButtons)
        assertTrue(snes.showShoulders)
        assertFalse(snes.showAnalogStick)

        val psx = GamepadLayoutFactory.forConsole("psx")
        assertTrue(psx.showL2R2)
        assertTrue(psx.showAnalogStick)
    }

    @Test
    fun melonDsAndCitraEnableTouchModeByDefault() {
        val ndsVars = PlayerActivity.defaultCoreVariables("libmelonds_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("Touch", ndsVars["melonds_touch_mode"])
        assertEquals("Top/Bottom", ndsVars["melonds_screen_layout"])
        assertEquals("enabled", ndsVars["melonds_threaded_renderer"])
        assertEquals("enabled", ndsVars["melonds_boot_directly"])

        val citraVars = PlayerActivity.defaultCoreVariables("libcitra_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("enabled", citraVars["citra_touch_touchscreen"])
        assertEquals("disabled", citraVars["citra_mouse_touchscreen"])
        assertEquals("Default Top-Bottom Screen", citraVars["citra_layout_option"])
    }
}
