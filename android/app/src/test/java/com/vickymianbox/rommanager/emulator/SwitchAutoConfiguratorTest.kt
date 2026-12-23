package com.vickymianbox.rommanager.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitchAutoConfiguratorTest {
    @Test
    fun buildsDocumentProviderAuthorityAndChecksSupport() {
        assertEquals("dev.eden.eden_emulator.user", SwitchAutoConfigurator.documentProviderAuthority("dev.eden.eden_emulator"))
        assertTrue(SwitchAutoConfigurator.supportsAutomaticProvisioning("dev.eden.eden_emulator"))
        assertTrue(SwitchAutoConfigurator.supportsAutomaticProvisioning("org.citron.citron_emu"))
        assertTrue(SwitchAutoConfigurator.supportsAutomaticProvisioning("org.sudachi.sudachi_emu"))
        assertFalse(SwitchAutoConfigurator.supportsAutomaticProvisioning("org.kenjinx.android"))

        assertTrue(SwitchAutoConfigurator.isRootDocumentId("root"))
        assertTrue(SwitchAutoConfigurator.isRootDocumentId("root/"))
        assertTrue(SwitchAutoConfigurator.isRootDocumentId("ROOT/"))
        assertFalse(SwitchAutoConfigurator.isRootDocumentId("root/keys"))
        assertFalse(SwitchAutoConfigurator.isRootDocumentId("root/config"))
        assertFalse(SwitchAutoConfigurator.isRootDocumentId(""))
        assertFalse(SwitchAutoConfigurator.isRootDocumentId(null))
    }

    @Test
    fun patchesConfigIniForSpanishPreservingExistingSections() {
        val fromScratch = SwitchAutoConfigurator.patchConfigIniForSpanish(null)
        assertTrue(fromScratch.contains("[System]"))
        assertTrue(fromScratch.contains("language_index=5"))
        assertTrue(fromScratch.contains("language_index\\default=false"))
        assertTrue(fromScratch.contains("region_index=1"))

        val existing = """
            [Renderer]
            backend=1
            use_asynchronous_gpu_emulation=true

            [System]
            language_index=1
            language_index\default=true
            sound_index=1

            [Controls]
            vibration_enabled=true
        """.trimIndent()

        val patched = SwitchAutoConfigurator.patchConfigIniForSpanish(existing)
        assertTrue(patched.contains("backend=1"))
        assertTrue(patched.contains("sound_index=1"))
        assertTrue(patched.contains("vibration_enabled=true"))
        assertTrue(patched.contains("language_index=5"))
        assertTrue(patched.contains("language_index\\default=false"))
        assertTrue(patched.contains("region_index=1"))
        assertFalse(patched.contains("language_index=1"))
        assertFalse(patched.contains("language_index\\default=true"))
    }

    @Test
    fun detectsAdreno6xx7xxForTurnipAndExcludesMaliAndAdreno8xx() {
        assertTrue(SwitchAutoConfigurator.isTurnipAdreno6xxOr7xx("QTI", "QCS8550", "qcom", "Adreno740v3"))
        assertTrue(SwitchAutoConfigurator.isTurnipAdreno6xxOr7xx("Qualcomm", "SM8650", "pineapple", ""))
        assertFalse(SwitchAutoConfigurator.isTurnipAdreno6xxOr7xx("Mediatek", "MT6989", "mt6989", "Mali-G720"))
        assertFalse(SwitchAutoConfigurator.isTurnipAdreno6xxOr7xx("QTI", "SM8750", "qcom", "Adreno830"))
    }

    @Test
    fun patchesDriverPathGameDirAndFirstLaunchWithoutDuplicating() {
        val driver = "/storage/emulated/0/Android/data/dev.eden.eden_emulator/files/gpu_drivers/Turnip_v26.0.0_R8.zip"
        val gameDir = "content://com.vickymianbox.app.romstream/tree/switch_roms"
        val ini = SwitchAutoConfigurator.patchConfigIni(
            existingContent = """
                [Miscellaneous]
                first_launch=true
                first_launch\default=true
            """.trimIndent(),
            driverPath = driver,
            defaultGameDirUri = gameDir
        )
        assertTrue(ini.contains("[GpuDriver]"))
        assertTrue(ini.contains("driver_path=$driver"))
        assertTrue(ini.contains("driver_path\\default=false"))
        assertTrue(ini.contains("first_launch=false"))
        assertTrue(ini.contains("first_launch\\default=false"))
        assertTrue(ini.contains("[UI]"))
        assertTrue(ini.contains("Paths\\gamedirs\\1\\path=$gameDir"))
        assertTrue(ini.contains("Paths\\gamedirs\\1\\deep_scan=true"))
        assertTrue(ini.contains("Paths\\gamedirs\\size=1"))

        // Re-parchear no debe duplicar la misma carpeta de ROMs
        val iniSecond = SwitchAutoConfigurator.patchConfigIni(
            existingContent = ini,
            driverPath = driver,
            defaultGameDirUri = gameDir
        )
        assertTrue(iniSecond.contains("Paths\\gamedirs\\size=1"))
        assertFalse(iniSecond.contains("Paths\\gamedirs\\2\\path="))
    }

    @Test
    fun buildsPositionalSwitchGamepadMappingForOdinXboxAndNativeNintendo() {
        assertEquals("000000000000028e000000000000045e", EdenGamepadSpec.formatEdenGuid(0x028e, 0x045e))

        val odinPad = EdenGamepadSpec(
            name = "Odin2 Controller",
            vendorId = 0x045e,
            productId = 0x028e,
            hasHatAxes = true,
            hasLTriggerAxis = true,
            hasRTriggerAxis = true,
            hasRxRyAxes = false,
            hasZRzAxes = true
        )
        val odinEntries = SwitchAutoConfigurator.buildPositionalSwitchControlsEntries(odinPad)
        // En mandos Xbox/Odin: Switch A (Derecha) = BUTTON_B (97), Switch B (Abajo) = BUTTON_A (96),
        // Switch X (Arriba) = BUTTON_Y (100), Switch Y (Izquierda) = BUTTON_X (99)
        assertTrue(odinEntries["player_0_button_a"]!!.contains("button:97,"))
        assertTrue(odinEntries["player_0_button_b"]!!.contains("button:96,"))
        assertTrue(odinEntries["player_0_button_x"]!!.contains("button:100,"))
        assertTrue(odinEntries["player_0_button_y"]!!.contains("button:99,"))
        assertEquals("false", odinEntries["player_0_button_a\\default"])
        assertTrue(odinEntries["player_0_lstick"]!!.contains("invert_y:-"))
        assertTrue(odinEntries["player_0_rstick"]!!.contains("axis_x:11,axis_y:14"))

        val nintendoPad = odinPad.copy(name = "Nintendo Pro Controller", vendorId = 0x057E)
        val nintendoEntries = SwitchAutoConfigurator.buildPositionalSwitchControlsEntries(nintendoPad)
        assertTrue(nintendoEntries["player_0_button_a"]!!.contains("button:96,"))
        assertTrue(nintendoEntries["player_0_button_b"]!!.contains("button:97,"))
        assertTrue(nintendoEntries["player_0_button_x"]!!.contains("button:99,"))
        assertTrue(nintendoEntries["player_0_button_y"]!!.contains("button:100,"))

        val fullIni = SwitchAutoConfigurator.patchConfigIni(
            existingContent = null,
            driverPath = "/storage/emulated/0/Android/data/dev.eden.eden_emulator/files/gpu_drivers/Turnip_v26.0.0_R8.zip",
            defaultGameDirUri = "content://com.vickymianbox.app.romstream/tree/switch_roms",
            positionalGamepad = odinPad
        )
        assertTrue(fullIni.contains("[Controls]"))
        assertTrue(fullIni.contains("player_0_button_a=\"button:97,"))
        assertTrue(fullIni.contains("player_0_button_b=\"button:96,"))
    }
}
