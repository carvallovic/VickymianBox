package com.vickymianbox.rommanager.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SystemRuntimeRegistryTest {
    private fun loadRealRegistry(): SystemRuntimeRegistry {
        val candidates = listOf(
            File("../config/systems-runtime.json"),
            File("../../config/systems-runtime.json"),
            File("config/systems-runtime.json")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("No se encontró config/systems-runtime.json desde ${File(".").absolutePath}")
        return file.inputStream().use { SystemRuntimeRegistry.fromInputStream(it) }
    }

    @Test
    fun loadsSharedManifestAndModularStorageLayout() {
        val registry = loadRealRegistry()
        assertEquals(1, registry.manifest.schemaVersion)
        assertEquals("roms", registry.storageConfig.romsDir)
        assertEquals("bios", registry.storageConfig.biosDir)
        assertEquals("saves", registry.storageConfig.savesDir)
        assertEquals("states", registry.storageConfig.statesDir)
        assertEquals("logs", registry.storageConfig.logsDir)
        assertTrue(registry.allSystems().size >= 25)
    }

    @Test
    fun resolvesPackagedLibretroCoresAndAliases() {
        val registry = loadRealRegistry()

        val expectedLibretro = mapOf(
            "nes" to "fceumm",
            "snes" to "snes9x",
            "gb" to "mgba",
            "gameboy" to "mgba",
            "gbc" to "mgba",
            "gba" to "mgba",
            "n64" to "mupen64plus_next_gles3",
            "nds" to "melonds",
            "ds" to "melonds",
            "3ds" to "citra",
            "saturn" to "yabasanshiro",
            "sega32x" to "picodrive",
            "mastersystem" to "genesis_plus_gx",
            "gamegear" to "genesis_plus_gx",
            "megadrive" to "genesis_plus_gx",
            "genesis" to "genesis_plus_gx",
            "megacd" to "genesis_plus_gx",
            "dreamcast" to "flycast",
            "naomi" to "flycast",
            "naomi2" to "flycast",
            "naomigd" to "flycast",
            "psx" to "pcsx_rearmed",
            "ps1" to "pcsx_rearmed",
            "ps2" to "pcsx2",
            "gamecube" to "dolphin",
            "gc" to "dolphin",
            "wii" to "dolphin",
            "psp" to "ppsspp",
            "fbneo" to "fbneo",
            "mame" to "mame2003_plus",
            "neogeo" to "fbneo",
            "cps1" to "fbneo",
            "cps2" to "fbneo",
            "cps3" to "fbneo",
            "arcade" to "fbneo",
            "pcengine" to "mednafen_pce_fast",
            "atari2600" to "stella"
        )

        for ((id, core) in expectedLibretro) {
            val resolved = registry.resolve(id)
            assertNotNull("Debe resolver sistema $id", resolved)
            assertEquals("Motor libretro esperado para $id", AndroidEngineType.LIBRETRO, resolved!!.engineType)
            assertEquals("Core esperado para $id", core, resolved.spec.android.core)
            assertTrue("Core $core debe estar marcado packagedInApk", resolved.spec.android.packagedInApk)
            assertTrue("coreLibrary debe terminar en _libretro_android.so", resolved.spec.android.coreLibrary.endsWith("_libretro_android.so"))
        }

        assertEquals("psx", registry.canonicalConsoleId("ps1"))
        assertEquals("megadrive", registry.canonicalConsoleId("genesis"))
        assertEquals("gamecube", registry.canonicalConsoleId("gc"))
    }

    @Test
    fun resolvesStandaloneAndroidEmulatorsAndArchiveExtractionRules() {
        val registry = loadRealRegistry()

        for (id in listOf("psvita", "switch", "wiiu")) {
            val resolved = registry.resolve(id)
            assertNotNull("Debe resolver sistema standalone $id", resolved)
            assertEquals(AndroidEngineType.STANDALONE_INTENT, resolved!!.engineType)
            assertTrue(resolved.spec.android.packageNames.isNotEmpty())
            assertTrue(resolved.spec.android.installUrl.startsWith("https://"))
        }

        val snes = registry.resolve("snes")!!
        assertTrue(snes.shouldExtractArchive("Super Mario World.zip"))
        assertTrue(snes.shouldExtractArchive("Super Mario World.7z"))
        assertFalse(snes.shouldExtractArchive("Super Mario World.sfc"))

        val fbneo = registry.resolve("fbneo")!!
        assertFalse("Arcade/FBNeo debe conservar el .zip sin extraer", fbneo.shouldExtractArchive("mslug.zip"))
        assertTrue(fbneo.isSupportedRomExtension("mslug.zip"))

        val neogeo = registry.resolve("neogeo")!!
        assertFalse("Neo Geo debe conservar el .zip sin extraer", neogeo.shouldExtractArchive("kof98.zip"))
        assertTrue(neogeo.spec.bios.any { it.filename == "neogeo.zip" && it.required })

        assertTrue(registry.resolve("naomi")!!.spec.bios.any { it.filename == "naomi.zip" && it.required })
        assertTrue(registry.resolve("naomi2")!!.spec.bios.any { it.filename == "naomi2.zip" && it.required })
        assertTrue(registry.resolve("naomigd")!!.spec.bios.any { it.filename == "naomigd.zip" && it.required })
    }

    @Test
    fun ps2ExternalAlternativeKeepsIntegratedRuntimeAndRomMetadata() {
        val registry = loadRealRegistry()
        val ps2 = registry.resolve("ps2")!!
        val external = ps2.withAndroidAlternative()!!

        assertEquals(AndroidEngineType.LIBRETRO, ps2.engineType)
        assertEquals("pcsx2", ps2.spec.android.core)
        assertEquals(AndroidEngineType.STANDALONE_INTENT, external.engineType)
        assertEquals(listOf("xyz.aethersx2.android"), external.spec.android.packageNames)
        assertEquals("xyz.aethersx2.android.EmulationActivity", external.spec.android.activityClass)
        assertTrue(external.spec.android.installUrl.startsWith("https://"))
        assertTrue(external.spec.android.r2ApkUrl.endsWith("/emulators/NetherSX2-v2.1-4248.apk"))
        assertEquals(ps2.canonicalId, external.canonicalId)
        assertEquals(ps2.spec.extensions, external.spec.extensions)
        assertTrue(external.shouldExtractArchive("juego.zip"))
        assertEquals(null, registry.resolve("nes")!!.withAndroidAlternative())
    }

    @Test
    fun ps2SelectionPreservesLegacyPreferenceAndResolvesAllEmulators() {
        val ps2 = loadRealRegistry().resolve("ps2")!!
        assertEquals(Ps2Emulator.ARMSX2_LIBRETRO, Ps2Emulator.fromPreference(null, false, true))
        assertEquals(Ps2Emulator.LRPS2, Ps2Emulator.fromPreference(null, false, false))
        assertEquals(Ps2Emulator.NETHERSX2, Ps2Emulator.fromPreference(null, true, true))
        assertEquals(Ps2Emulator.LRPS2, Ps2Emulator.fromPreference("LRPS2", false, true))
        assertEquals(Ps2Emulator.NETHERSX2, Ps2Emulator.fromPreference("NETHERSX2", false, true))
        assertEquals(Ps2Emulator.ARMSX2, Ps2Emulator.fromPreference("ARMSX2", true, true))
        assertEquals("pcsx2", Ps2Emulator.LRPS2.resolve(ps2)!!.spec.android.core)
        assertEquals(listOf("xyz.aethersx2.android"), Ps2Emulator.NETHERSX2.resolve(ps2)!!.spec.android.packageNames)
        val armsx2 = Ps2Emulator.ARMSX2.resolve(ps2)!!
        assertEquals(AndroidEngineType.STANDALONE_INTENT, armsx2.engineType)
        assertEquals(listOf("com.armsx2"), armsx2.spec.android.packageNames)
        assertEquals("com.armsx2.BootSplashActivity", armsx2.spec.android.activityClass)
        assertTrue(armsx2.spec.android.r2ApkUrl.endsWith("/emulators/ARMSX2-3.0.5-legacy-armv8.0-sdk26.apk"))
        assertEquals(ps2.spec.bios, armsx2.spec.bios)
        assertEquals(ps2.spec.extensions, armsx2.spec.extensions)

        val integrated = Ps2Emulator.ARMSX2_LIBRETRO.resolve(ps2)!!
        assertEquals(Ps2Emulator.ARMSX2_LIBRETRO, Ps2Emulator.fromPreference("ARMSX2_LIBRETRO", false, true))
        assertTrue(integrated.isIntegratedOnAndroid)
        assertEquals("libarmsx2_libretro_android.so", integrated.spec.android.coreLibrary)
        assertEquals(ps2.spec.bios, integrated.spec.bios)
        assertEquals(ps2.spec.extensions, integrated.spec.extensions)
    }

    @Test
    fun ps2ApkDownloadOpensArmsx2InBrowserAndKeepsNethersx2DownloadManager() {
        val ps2 = loadRealRegistry().resolve("ps2")!!
        val opened = mutableListOf<String>()
        val enqueued = mutableListOf<Pair<String, String>>()
        val browser: (String) -> Unit = { opened.add(it) }
        val download: (String, String) -> Unit = { url, name -> enqueued.add(url to name) }

        val armsx2 = Ps2Emulator.ARMSX2.resolve(ps2)!!.spec.android
        openPs2ApkDownload(armsx2.r2ApkUrl, armsx2.appName, armsx2.packageNames, browser, download)
        assertEquals(listOf(armsx2.r2ApkUrl), opened)
        assertTrue(enqueued.isEmpty())

        val nethersx2 = Ps2Emulator.NETHERSX2.resolve(ps2)!!.spec.android
        openPs2ApkDownload(nethersx2.r2ApkUrl, nethersx2.appName, nethersx2.packageNames, browser, download)
        assertEquals(listOf(armsx2.r2ApkUrl), opened)
        assertEquals(listOf(nethersx2.r2ApkUrl to nethersx2.appName), enqueued)
    }

    @Test(expected = IllegalStateException::class)
    fun ps2SelectionRejectsUnknownPersistedValue() {
        Ps2Emulator.fromPreference("unknown", false, true)
    }

    @Test
    fun filtersAndroidSupportedConsolesCorrectly() {
        val registry = loadRealRegistry()

        // Por defecto (includeExternal = false): todas las consolas integradas + Nintendo Switch y Nintendo Wii U (visibleByDefault)
        for (id in listOf("nes", "snes", "gba", "n64", "nds", "3ds", "psx", "ps2", "gamecube", "wii", "wiiu", "psp", "saturn", "sega32x", "dreamcast", "fbneo", "mame", "switch")) {
            assertTrue("$id debe ser visible en Android por defecto", registry.isSupportedOnAndroid(id))
        }

        // Externas adicionales (PS Vita) ocultas por defecto, visibles al activar includeExternal = true
        assertFalse("psvita debe ocultarse por defecto en Android", registry.isSupportedOnAndroid("psvita", includeExternal = false))
        assertTrue("psvita debe mostrarse al habilitar emuladores externos", registry.isSupportedOnAndroid("psvita", includeExternal = true))

        // Verificar configuración completa de Nintendo Switch (Eden/Citron/Sudachi/Yuzu/Kenji-NX + R2 APK + prod.keys)
        val sw = registry.resolve("switch")!!
        assertTrue(sw.spec.android.visibleByDefault)
        assertTrue(sw.spec.android.packageNames.contains("dev.eden.eden_emulator"))
        assertTrue(sw.spec.android.packageNames.contains("org.citron.citron_emu"))
        assertTrue(sw.spec.android.packageNames.contains("org.sudachi.sudachi_emu"))
        assertTrue(sw.spec.android.r2ApkUrl.startsWith("https://"))
        assertTrue(sw.spec.bios.any { it.filename == "prod.keys" })
        assertTrue(sw.shouldExtractArchive("Mario.rar"))
        assertFalse(sw.shouldExtractArchive("Mario.xci"))

        // Verificar configuración completa de Nintendo Wii U (Cemu + R2 APK + keys.txt/otp/seeprom/shareddata)
        val wiiu = registry.resolve("wiiu")!!
        assertTrue(wiiu.spec.android.visibleByDefault)
        assertEquals(AndroidEngineType.STANDALONE_INTENT, wiiu.engineType)
        assertTrue(wiiu.spec.android.packageNames.contains("info.cemu.cemu"))
        assertEquals("info.cemu.cemu.emulation.EmulationActivity", wiiu.spec.android.activityClass)
        assertTrue(wiiu.spec.android.r2ApkUrl.startsWith("https://"))
        assertTrue(wiiu.spec.bios.any { it.filename == "keys.txt" })
        assertTrue(wiiu.spec.bios.any { it.filename == "otp.bin" })
        assertTrue(wiiu.spec.bios.any { it.filename == "seeprom.bin" })
        assertTrue(wiiu.spec.bios.any { it.filename == "shareddata.bin" })
        assertFalse(wiiu.shouldExtractArchive("Bayonetta 2.wua"))
        assertTrue(wiiu.shouldExtractArchive("Game.zip"))

        // Exclusivos de PC / sin motor Android siempre ocultos
        for (id in listOf("ps3", "ps4", "xbox", "xbox360", "model2", "model3", "c64", "amiga500", "unknown")) {
            assertFalse("$id debe ocultarse en Android", registry.isSupportedOnAndroid(id, includeExternal = true))
        }
    }
}
