package com.vickymianbox.rommanager.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WiiUAutoConfiguratorTest {

    @Test
    fun buildsExpectedAuthorityAndValidatesRootDocumentId() {
        assertEquals("info.cemu.cemu.provider", WiiUAutoConfigurator.documentProviderAuthority("info.cemu.cemu"))
        assertTrue(WiiUAutoConfigurator.supportsAutomaticProvisioning("info.cemu.cemu"))
        assertTrue(WiiUAutoConfigurator.supportsAutomaticProvisioning("info.cemu.cemu.debug"))
        assertFalse(WiiUAutoConfigurator.supportsAutomaticProvisioning("dev.eden.eden_emulator"))

        assertTrue(WiiUAutoConfigurator.isRootDocumentId("root"))
        assertTrue(WiiUAutoConfigurator.isRootDocumentId("root/"))
        assertFalse(WiiUAutoConfigurator.isRootDocumentId("root/customDrivers"))
        assertFalse(WiiUAutoConfigurator.isRootDocumentId("primary:Download"))
    }

    @Test
    fun patchesSettingsXmlFromScratchWithSpanishVulkanAndTurnip() {
        val driverPath = "/storage/emulated/0/Android/data/info.cemu.cemu/files/customDrivers/Turnip_v26.0.0_R8"
        val xml = WiiUAutoConfigurator.patchCemuSettingsXml(
            existingXml = null,
            customDriverPath = driverPath
        )
        assertTrue(xml.contains("<console_language>5</console_language>"))
        assertTrue(xml.contains("<api>1</api>"))
        assertTrue(xml.contains("<AsyncCompile>true</AsyncCompile>"))
        assertTrue(xml.contains("<custom_driver_path>$driverPath</custom_driver_path>"))
        assertTrue(xml.contains("<TVDevice>Default</TVDevice>"))
        assertTrue(xml.contains("<TVVolume>80</TVVolume>"))
        assertTrue(xml.contains("<TVChannels>1</TVChannels>"))
    }

    @Test
    fun enablesMutedTvAudioWithoutChangingGraphicsOrGamepadAudio() {
        val existing = """
            <content>
                <Graphic><api>0</api><AsyncCompile>false</AsyncCompile></Graphic>
                <Audio><api>2</api><TVDevice/><TVVolume>0</TVVolume><PadVolume>35</PadVolume></Audio>
            </content>
        """.trimIndent()
        val patched = WiiUAutoConfigurator.patchCemuSettingsXml(existing)
        assertTrue(patched.contains("<Graphic><api>1</api>"))
        assertTrue(patched.contains("<Audio><api>2</api>"))
        assertTrue(patched.contains("<TVDevice>Default</TVDevice>"))
        assertTrue(patched.contains("<TVVolume>80</TVVolume>"))
        assertTrue(patched.contains("<PadVolume>35</PadVolume>"))
        assertEquals(patched, WiiUAutoConfigurator.patchCemuSettingsXml(patched))
    }

    @Test
    fun handlesEmptyAudioBlockAndPreservesExistingTvSettings() {
        val empty = WiiUAutoConfigurator.patchCemuSettingsXml("<content><Audio/></content>")
        assertTrue(empty.contains("<TVDevice>Default</TVDevice>"))
        assertTrue(empty.contains("<TVVolume>80</TVVolume>"))
        assertEquals(1, Regex("<Audio>").findAll(empty).count())

        val existing = "<content><Audio><TVDevice>Custom</TVDevice><TVVolume>42</TVVolume></Audio></content>"
        val patched = WiiUAutoConfigurator.patchCemuSettingsXml(existing)
        assertTrue(patched.contains("<TVDevice>Custom</TVDevice>"))
        assertTrue(patched.contains("<TVVolume>42</TVVolume>"))
    }

    @Test
    fun patchesExistingSettingsXmlPreservingMlcPathAndReplacingLanguageAndDriver() {
        val existing = """
            <?xml version="1.0" encoding="UTF-8"?>
            <content>
                <mlc_path>/storage/emulated/0/Android/data/info.cemu.cemu/files/mlc01</mlc_path>
                <console_language>1</console_language>
                <Graphic>
                    <api>0</api>
                    <AsyncCompile>false</AsyncCompile>
                </Graphic>
                <custom_driver_path></custom_driver_path>
            </content>
        """.trimIndent()
        val driverPath = "/storage/emulated/0/Android/data/info.cemu.cemu/files/customDrivers/Turnip_v26.0.0_R8"
        val patched = WiiUAutoConfigurator.patchCemuSettingsXml(existing, driverPath)

        assertTrue(patched.contains("<mlc_path>/storage/emulated/0/Android/data/info.cemu.cemu/files/mlc01</mlc_path>"))
        assertTrue(patched.contains("<console_language>5</console_language>"))
        assertFalse(patched.contains("<console_language>1</console_language>"))
        assertTrue(patched.contains("<api>1</api>"))
        assertTrue(patched.contains("<AsyncCompile>true</AsyncCompile>"))
        assertTrue(patched.contains("<custom_driver_path>$driverPath</custom_driver_path>"))
    }

    @Test
    fun buildsPositionalVpadProfileXmlForXboxOdinGamepad() {
        val odinPad = CemuGamepadSpec(
            name = "Odin Controller",
            descriptor = "abc123descriptor",
            vendorId = 0x045E,
            productId = 0x028E,
            hasHatAxes = true,
            hasLTriggerAxis = true,
            hasRTriggerAxis = true
        )
        val xml = WiiUAutoConfigurator.buildPositionalVpadProfileXml(odinPad)
        assertTrue(xml.contains("<type>Wii U GamePad</type>"))
        assertTrue(xml.contains("<api>Android</api>"))
        assertTrue(xml.contains("<uuid>abc123descriptor</uuid>"))
        assertTrue(xml.contains("<display_name>Odin Controller</display_name>"))
        // Posicional en Xbox/Odin: VPAD A (1) = Derecha (KEYCODE_BUTTON_B = 97), VPAD B (2) = Abajo (96),
        // VPAD X (3) = Arriba (100), VPAD Y (4) = Izquierda (99)
        assertTrue(xml.contains("<mapping>1</mapping>\n                <button>97</button>"))
        assertTrue(xml.contains("<mapping>2</mapping>\n                <button>96</button>"))
        assertTrue(xml.contains("<mapping>3</mapping>\n                <button>100</button>"))
        assertTrue(xml.contains("<mapping>4</mapping>\n                <button>99</button>"))
        // Triggers analógicos ZL (7) = kTriggerXP (42), ZR (8) = kTriggerYP (43)
        assertTrue(xml.contains("<mapping>7</mapping>\n                <button>42</button>"))
        assertTrue(xml.contains("<mapping>8</mapping>\n                <button>43</button>"))
        // Stick izquierdo Up (17) = kAxisYN (45), Down (18) = kAxisYP (39)
        assertTrue(xml.contains("<mapping>17</mapping>\n                <button>45</button>"))
        assertTrue(xml.contains("<mapping>18</mapping>\n                <button>39</button>"))
    }

    @Test
    fun preservesNativeButtonCodesForNintendoGamepad() {
        val proPad = CemuGamepadSpec(
            name = "Pro Controller",
            descriptor = "nintendo_pro_desc",
            vendorId = 0x057E,
            productId = 0x2009,
            hasHatAxes = false,
            hasLTriggerAxis = false,
            hasRTriggerAxis = false
        )
        val xml = WiiUAutoConfigurator.buildPositionalVpadProfileXml(proPad)
        assertTrue(xml.contains("<mapping>1</mapping>\n                <button>96</button>"))
        assertTrue(xml.contains("<mapping>2</mapping>\n                <button>97</button>"))
        assertTrue(xml.contains("<mapping>3</mapping>\n                <button>99</button>"))
        assertTrue(xml.contains("<mapping>4</mapping>\n                <button>100</button>"))
        // Digital triggers fall back to L2 (104) / R2 (105)
        assertTrue(xml.contains("<mapping>7</mapping>\n                <button>104</button>"))
        assertTrue(xml.contains("<mapping>8</mapping>\n                <button>105</button>"))
    }
}
