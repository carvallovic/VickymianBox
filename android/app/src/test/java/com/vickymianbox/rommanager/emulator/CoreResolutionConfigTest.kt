package com.vickymianbox.rommanager.emulator

import com.vickymianbox.rommanager.player.PlayerActivity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreResolutionConfigTest {

    @Test
    fun resolvesProfilesForAllPsxAndUpwardLibretroCores() {
        val supportedCores = listOf(
            "libpcsx_rearmed_libretro_android.so",
            "libmupen64plus_next_gles3_libretro_android.so",
            "libyabasanshiro_libretro_android.so",
            "libflycast_libretro_android.so",
            "libppsspp_libretro_android.so",
            "libcitra_libretro_android.so",
            "libpcsx2_libretro_android.so",
            "libdolphin_libretro_android.so"
        )
        for (core in supportedCores) {
            val profile = CoreResolutionRegistry.profileForCore(core)
            assertNotNull("Debe existir perfil de resolución para $core", profile)
            assertTrue("Perfil de $core debe tener al menos 2 presets", profile!!.presets.size >= 2)
            assertTrue("Preset por defecto debe existir en $core", profile.presets.any { it.id == profile.defaultPresetId })
        }
    }

    @Test
    fun omitsResolutionProfileFor2DAndSoftwareCores() {
        val cores2D = listOf(
            "libfceumm_libretro_android.so",
            "libsnes9x_libretro_android.so",
            "libmgba_libretro_android.so",
            "libgenesis_plus_gx_libretro_android.so",
            "libfbneo_libretro_android.so",
            "libmame2003_plus_libretro_android.so",
            "libstella_libretro_android.so",
            "libmelonds_libretro_android.so"
        )
        for (core in cores2D) {
            assertNull("No debe mostrar selector de resolución en $core", CoreResolutionRegistry.profileForCore(core))
        }
    }

    @Test
    fun aspectRatioIsUnavailableForDualScreenCores() {
        assertFalse(CoreResolutionRegistry.supportsAspectRatio("libmelonds_libretro_android.so"))
        assertFalse(CoreResolutionRegistry.supportsAspectRatio("libcitra_libretro_android.so"))
        assertNotNull(CoreResolutionRegistry.profileForCore("libcitra_libretro_android.so"))
        assertTrue(CoreResolutionRegistry.supportsAspectRatio("libarmsx2_libretro_android.so"))
        assertTrue(CoreResolutionRegistry.supportsAspectRatio("libdolphin_libretro_android.so"))
    }

    @Test
    fun mergesSelectedResolutionIntoDefaultCoreVariables() {
        val armsx2Profile = CoreResolutionRegistry.profileForCore("libarmsx2_libretro_android.so")!!
        val armsx2Vars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libarmsx2_libretro_android.so",
            resolutionPreset = armsx2Profile.resolvePreset("2x")
        ).associate { it.key to it.value }
        assertEquals("2x", armsx2Vars["armsx2_upscale"])
        assertEquals("OpenGL", armsx2Vars["armsx2_renderer"])
        assertEquals("auto", armsx2Vars["armsx2_bios"])

        val ps2Profile = CoreResolutionRegistry.profileForCore("libpcsx2_libretro_android.so")!!
        val ps2Vars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libpcsx2_libretro_android.so",
            resolutionPreset = ps2Profile.resolvePreset("2x")
        ).associate { it.key to it.value }
        assertEquals("2x", ps2Vars["pcsx2_upscale_multiplier"])
        assertEquals("OpenGL", ps2Vars["pcsx2_renderer"])

        val dolphinProfile = CoreResolutionRegistry.profileForCore("libdolphin_libretro_android.so")!!
        val gcVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libdolphin_libretro_android.so",
            resolutionPreset = dolphinProfile.resolvePreset("3x")
        ).associate { it.key to it.value }
        assertEquals("3", gcVars["dolphin_efb_scale"])

        val psxProfile = CoreResolutionRegistry.profileForCore("libpcsx_rearmed_libretro_android.so")!!
        val psxVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libpcsx_rearmed_libretro_android.so",
            resolutionPreset = psxProfile.resolvePreset("2x")
        ).associate { it.key to it.value }
        assertEquals("enabled", psxVars["pcsx_rearmed_neon_enhancement_enable"])

        val citraProfile = CoreResolutionRegistry.profileForCore("libcitra_libretro_android.so")!!
        val citraVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libcitra_libretro_android.so",
            resolutionPreset = citraProfile.resolvePreset("6x")
        ).associate { it.key to it.value }
        assertEquals("6x", citraVars["citra_resolution_factor"])
        assertEquals("Spanish", citraVars["citra_language"])

        val ps2Vars3x = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libpcsx2_libretro_android.so",
            resolutionPreset = ps2Profile.resolvePreset("3x")
        ).associate { it.key to it.value }
        assertEquals("3x", ps2Vars3x["pcsx2_upscale_multiplier"])

        val pspProfile = CoreResolutionRegistry.profileForCore("libppsspp_libretro_android.so")!!
        val psp2kVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libppsspp_libretro_android.so",
            resolutionPreset = pspProfile.resolvePreset("6x")
        ).associate { it.key to it.value }
        assertEquals("2880x1632", psp2kVars["ppsspp_internal_resolution"])

        val n64Profile = CoreResolutionRegistry.profileForCore("libmupen64plus_next_gles3_libretro_android.so")!!
        val n642kVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libmupen64plus_next_gles3_libretro_android.so",
            resolutionPreset = n64Profile.resolvePreset("2k")
        ).associate { it.key to it.value }
        assertEquals("1920x1440", n642kVars["mupen64plus-43screensize"])
        assertEquals("2560x1440", n642kVars["mupen64plus-169screensize"])

        val flycastProfile = CoreResolutionRegistry.profileForCore("libflycast_libretro_android.so")!!
        val flycastVars = PlayerActivity.defaultCoreVariables(
            coreLibrary = "libflycast_libretro_android.so",
            resolutionPreset = flycastProfile.resolvePreset("3x")
        ).associate { it.key to it.value }
        assertEquals("1920x1440", flycastVars["reicast_internal_resolution"])
        assertEquals("enabled", flycastVars["reicast_digital_triggers"])
        assertEquals("VMU", flycastVars["reicast_device_port1_slot1"])
        assertEquals("Purupuru", flycastVars["reicast_device_port1_slot2"])
    }

    @Test
    fun persistsPerConsoleResolutionAndFpsToggle() {
        val initial = PlayerVideoSettings()
        assertFalse(initial.fpsMonitorEnabled)
        assertNull(initial.resolutionPresetIdFor("ps2"))

        val updated = initial
            .withFpsMonitor(true)
            .withConsoleResolution("PS2", "2x")
            .withConsoleResolution("gamecube", "3x")
        assertTrue(updated.fpsMonitorEnabled)
        assertEquals("2x", updated.resolutionPresetIdFor("ps2"))
        assertEquals("3x", updated.resolutionPresetIdFor("GameCube"))
        assertNull(updated.resolutionPresetIdFor("wii"))
    }

    @Test
    fun persistsAspectRatioPerConsoleWithoutChangingOtherVideoSettings() {
        val original = Json.decodeFromString<PlayerVideoSettings>(
            """{"fpsMonitorEnabled":true,"resolutionByConsole":{"ps2":"2x"}}"""
        )
        assertEquals(AspectRatioOption.ORIGINAL, original.aspectRatioFor("PS2"))
        val updated = original.withConsoleAspectRatio(" PS2 ", AspectRatioOption.SIXTEEN_NINE)
            .withConsoleAspectRatio("gamecube", AspectRatioOption.FOUR_THREE)
            .withConsoleAspectRatio(" ", AspectRatioOption.FULLSCREEN)
        val restored = Json.decodeFromString<PlayerVideoSettings>(Json.encodeToString(updated))
        assertEquals(AspectRatioOption.SIXTEEN_NINE, restored.aspectRatioFor("ps2"))
        assertEquals(AspectRatioOption.FOUR_THREE, restored.aspectRatioFor("GAMECUBE"))
        assertEquals(AspectRatioOption.ORIGINAL, restored.aspectRatioFor("wii"))
        assertEquals("2x", restored.resolutionPresetIdFor("ps2"))
        assertTrue(restored.fpsMonitorEnabled)
        assertEquals(2, restored.aspectRatioByConsole.size)
        assertEquals(AspectRatioOption.ORIGINAL, AspectRatioOption.fromId("unknown"))
    }

    @Test
    fun fpsMeterCalculatesAccurateRollingFpsAndResetsCleanly() {
        val meter = FpsMeter(windowNs = 500_000_000L)
        val frameIntervalNs = 16_666_667L // ~60 FPS
        var t = 1_000_000_000L
        var lastSample: Float? = null
        for (i in 0..35) {
            val sample = meter.onFrame(t)
            if (sample != null) lastSample = sample
            t += frameIntervalNs
        }
        assertNotNull(lastSample)
        assertTrue("FPS calculado debe rondar 60 (actual=$lastSample)", lastSample!! in 58.0f..62.0f)

        meter.reset()
        assertNull(meter.onFrame(t + 5_000_000_000L))
    }
}
