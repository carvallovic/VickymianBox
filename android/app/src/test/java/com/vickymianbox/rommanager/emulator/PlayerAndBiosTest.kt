package com.vickymianbox.rommanager.emulator

import com.vickymianbox.rommanager.player.PlayerActivity
import com.vickymianbox.rommanager.player.CitraScreenLayout
import com.vickymianbox.rommanager.player.NdsScreenLayout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
        assertEquals("disabled", ndsVars["melonds_use_fw_settings"])
        assertEquals("Spanish", ndsVars["melonds_language"])

        val citraVars = PlayerActivity.defaultCoreVariables("libcitra_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("enabled", citraVars["citra_touch_touchscreen"])
        assertEquals("disabled", citraVars["citra_mouse_touchscreen"])
        assertEquals("Default Top-Bottom Screen", citraVars["citra_layout_option"])
        assertEquals("Auto", citraVars["citra_region_value"])
        assertEquals("Spanish", citraVars["citra_language"])

        val pspVars = PlayerActivity.defaultCoreVariables("libppsspp_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("Spanish", pspVars["ppsspp_language"])

        val dcVars = PlayerActivity.defaultCoreVariables("libflycast_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("Spanish", dcVars["reicast_language"])
        assertEquals("disabled", dcVars["reicast_threaded_rendering"])
        assertEquals("per-triangle (normal)", dcVars["reicast_alpha_sorting"])
        assertEquals("640x480", dcVars["reicast_internal_resolution"])
        assertEquals("disabled", dcVars["reicast_delay_frame_swapping"])

        val saturnVars = PlayerActivity.defaultCoreVariables("libyabasanshiro_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("spanish", saturnVars["yabasanshiro_system_language"])

        val dolphinVars = PlayerActivity.defaultCoreVariables("libdolphin_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("Hardware", dolphinVars["dolphin_renderer"])
        assertEquals("1", dolphinVars["dolphin_efb_scale"])
        assertEquals("4", dolphinVars["dolphin_cpu_core"])
        assertEquals("disabled", dolphinVars["dolphin_fastmem"])
        assertEquals("disabled", dolphinVars["dolphin_fastmem_arena"])
        assertEquals("disabled", dolphinVars["dolphin_main_cpu_thread"])
        assertEquals("0", dolphinVars["dolphin_shader_compilation_mode"])

        val playVars = PlayerActivity.defaultCoreVariables("libplay_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("1x", playVars["play_res_multi"])
        assertEquals("false", playVars["play_bilinear_filtering"])
    }

    @Test
    fun screenLayoutsSurviveSerializationAndAreAppliedAtCoreStartup() {
        val legacy = Json.decodeFromString<PlayerVideoSettings>(
            """{"fpsMonitorEnabled":true,"resolutionByConsole":{"3ds":"3x"}}"""
        )
        assertEquals(NdsScreenLayout.TOP_BOTTOM, NdsScreenLayout.fromPreference(legacy.ndsScreenLayout))
        assertEquals(CitraScreenLayout.TOP_BOTTOM, CitraScreenLayout.fromPreference(legacy.citraScreenLayout))

        for (nds in NdsScreenLayout.entries) {
            for (citra in CitraScreenLayout.entries) {
                val changed = legacy.copy(ndsScreenLayout = nds.name, citraScreenLayout = citra.name)
                val restored = Json.decodeFromString<PlayerVideoSettings>(Json.encodeToString(changed))
                assertEquals(nds, NdsScreenLayout.fromPreference(restored.ndsScreenLayout))
                assertEquals(citra, CitraScreenLayout.fromPreference(restored.citraScreenLayout))
                val ndsVars = PlayerActivity.defaultCoreVariables(
                    "libmelonds_libretro_android.so", videoSettings = restored
                ).associate { it.key to it.value }
                val citraVars = PlayerActivity.defaultCoreVariables(
                    "libcitra_libretro_android.so",
                    resolutionPreset = CoreResolutionRegistry.profileForCore("citra")!!.resolvePreset(restored.resolutionPresetIdFor("3ds")),
                    videoSettings = restored
                ).associate { it.key to it.value }
                assertEquals(nds.coreValue, ndsVars["melonds_screen_layout"])
                assertEquals(citra.coreValue, citraVars["citra_layout_option"])
                assertEquals("3x", citraVars["citra_resolution_factor"])
                assertTrue(restored.fpsMonitorEnabled)
            }
        }

        val unknown = legacy.copy(ndsScreenLayout = "future", citraScreenLayout = "future")
        val ndsVars = PlayerActivity.defaultCoreVariables("libmelonds_libretro_android.so", videoSettings = unknown)
            .associate { it.key to it.value }
        val citraVars = PlayerActivity.defaultCoreVariables("libcitra_libretro_android.so", videoSettings = unknown)
            .associate { it.key to it.value }
        assertEquals(NdsScreenLayout.TOP_BOTTOM.coreValue, ndsVars["melonds_screen_layout"])
        assertEquals(CitraScreenLayout.TOP_BOTTOM.coreValue, citraVars["citra_layout_option"])
    }

    @Test
    fun coreSystemAssetsExtractorUnpacksSafelyAndBlocksZipSlip() {
        val zipBytes = java.io.ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("dolphin-emu/Sys/codehandler.bin"))
                zos.write(byteArrayOf(0x01, 0x02, 0x03))
                zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("../evil.txt"))
                zos.write("blocked".toByteArray())
                zos.closeEntry()
            }

        }.toByteArray()

        val dest = tempFolder.newFolder("dolphin_sys_test")
        CoreSystemAssetsExtractor.extractZipSafely(zipBytes.inputStream(), dest)
        assertTrue(File(dest, "dolphin-emu/Sys/codehandler.bin").exists())
        assertFalse(File(dest.parentFile, "evil.txt").exists())
    }

    @Test
    fun armsx2BiosSyncUsesIsolatedSystemDirectory() {
        val biosDir = tempFolder.newFolder("ps2_bios")
        val biosName = "ps2-0230a-20080220.bin"
        File(biosDir, biosName).writeBytes(byteArrayOf(1, 2, 3))
        val systemDir = CoreSystemAssetsExtractor.armsx2SystemDir(biosDir)

        assertEquals(biosName, CoreSystemAssetsExtractor.syncPcsx2Bios(biosDir, systemDir))
        assertArrayEquals(byteArrayOf(1, 2, 3), File(systemDir, "pcsx2/bios/$biosName").readBytes())
        assertTrue(File(systemDir, "pcsx2/memcards").isDirectory)
        assertFalse(File(biosDir, "pcsx2/bios/$biosName").exists())
    }

    @Test
    fun crashDiagnosticsExtractsSignalAbortAndBacktrace() {
        val sample = """
            *** *** *** *** *** *** *** ***
            ABI: 'arm64'
            signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0
            Abort message: 'Fatal GLES init error'
            backtrace:
              #00 pc 0000000000123456  /data/app/lib/arm64/libdolphin_libretro_android.so (Video_Init+48)
              #01 pc 0000000000654321  /data/app/lib/arm64/liblibretrodroid.so (retro_load_game+12)
        """.trimIndent()

        val highlights = com.vickymianbox.rommanager.player.PlayerCrashDiagnostics.extractTombstoneHighlights(sample)
        assertTrue(highlights.any { it.contains("SIGSEGV") })
        assertTrue(highlights.any { it.contains("Abort message:") })
        assertTrue(highlights.any { it.contains("libdolphin_libretro_android.so") })
    }

    @Test
    fun citraSysDataSyncCopies3dsKeysAndBootromIntoSavesFolder() {
        val biosDir = tempFolder.newFolder("bios_3ds")
        val savesDir = tempFolder.newFolder("saves_3ds")
        File(biosDir, "aes_keys.txt").writeText("slot0x25KeyX=0000")
        File(biosDir, "boot9.bin").writeBytes(ByteArray(64) { 0x5A })
        File(biosDir, "otp.bin").writeBytes(ByteArray(16) { 0x11 })
        File(biosDir, "seeddb.bin").writeBytes(ByteArray(24) { 0x33 })
        File(biosDir, "shared_font.bin").writeBytes(ByteArray(32) { 0x22 })
        File(biosDir, "shared_font_00014002.app.romfs").writeBytes(ByteArray(48) { 0x44 })

        val copied = CoreSystemAssetsExtractor.syncCitraSysData(biosDir, savesDir)
        // 5 sysdata + 2 rutas NAND (Old 3DS 00014002 + New 3DS 20014002) en savesDir y biosDir = 14 copias
        assertEquals(14, copied)
        assertTrue(File(savesDir, "Citra/sysdata/aes_keys.txt").exists())
        assertTrue(File(savesDir, "Citra/sysdata/boot9.bin").exists())
        assertTrue(File(savesDir, "Citra/sysdata/otp.bin").exists())
        assertTrue(File(savesDir, "Citra/sysdata/seeddb.bin").exists())
        assertTrue(File(savesDir, "Citra/sysdata/shared_font.bin").exists())
        assertTrue(
            File(
                savesDir,
                "Citra/nand/00000000000000000000000000000000/title/0004009b/00014002/content/00000000.app.romfs"
            ).exists()
        )
        assertTrue(
            File(
                savesDir,
                "Citra/nand/00000000000000000000000000000000/title/0004009b/20014002/content/00000000.app.romfs"
            ).exists()
        )
        assertTrue(
            File(
                biosDir,
                "Citra/nand/00000000000000000000000000000000/title/0004009b/00014002/content/00000000.app.romfs"
            ).exists()
        )

        // Segunda llamada idempotente
        assertEquals(0, CoreSystemAssetsExtractor.syncCitraSysData(biosDir, savesDir))

        val registry = loadRegistry()
        val threeDs = registry.resolve("3ds")!!
        val filenames = threeDs.spec.bios.map { it.filename }
        assertTrue(
            filenames.containsAll(
                listOf("aes_keys.txt", "boot9.bin", "otp.bin", "seeddb.bin", "shared_font.bin", "shared_font_00014002.app.romfs")
            )
        )
    }

    @Test
    fun pcsx2BiosSyncCopiesPs2BiosIntoPcsx2SubfolderAndConfiguresDefaults() {
        val biosDir = tempFolder.newFolder("bios_ps2")
        File(biosDir, "ps2-0250e-20100415.bin").writeBytes(ByteArray(128) { 0x10 })
        File(biosDir, "ps2-0230a-20080220.bin").writeBytes(ByteArray(128) { 0x20 })

        val selected = CoreSystemAssetsExtractor.syncPcsx2Bios(biosDir)
        assertEquals("ps2-0230a-20080220.bin", selected)
        assertTrue(File(biosDir, "pcsx2/bios/ps2-0230a-20080220.bin").exists())
        assertTrue(File(biosDir, "pcsx2/bios/ps2-0250e-20100415.bin").exists())
        assertTrue(File(biosDir, "pcsx2/memcards").isDirectory)

        val pcsx2Vars = com.vickymianbox.rommanager.player.PlayerActivity
            .defaultCoreVariables("libpcsx2_libretro_android.so", selected.orEmpty())
            .associate { it.key to it.value }
        assertEquals("OpenGL", pcsx2Vars["pcsx2_renderer"])
        assertEquals("ps2-0230a-20080220.bin", pcsx2Vars["pcsx2_bios"])
        assertEquals("disabled", pcsx2Vars["pcsx2_fastmem"])

        val dolphinVars = com.vickymianbox.rommanager.player.PlayerActivity
            .defaultCoreVariables("libdolphin_libretro_android.so")
            .associate { it.key to it.value }
        assertEquals("Hardware", dolphinVars["dolphin_renderer"])
        assertEquals("4", dolphinVars["dolphin_cpu_core"])
        assertEquals("4", dolphinVars["dolphin_language"])
    }
}
