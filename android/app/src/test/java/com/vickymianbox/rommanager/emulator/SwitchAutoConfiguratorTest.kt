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
}
