package com.vickymianbox.rommanager.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandaloneEmulatorLauncherTest {
    @Test
    fun identifiesSwitchEmulatorForksAndCandidateActivities() {
        val switchSpec = AndroidRuntimeSpec(
            engine = "standalone_intent",
            appName = "Eden",
            activityClass = "org.yuzu.yuzu_emu.activities.EmulationActivity"
        )

        assertEquals("Eden", StandaloneEmulatorLauncher.friendlyEmulatorName("dev.eden.eden_emulator"))
        assertEquals("Eden", StandaloneEmulatorLauncher.friendlyEmulatorName("dev.eden.eden_emulator.optimized"))
        assertEquals("Citron", StandaloneEmulatorLauncher.friendlyEmulatorName("org.citron.emu"))
        assertEquals("Sudachi", StandaloneEmulatorLauncher.friendlyEmulatorName("org.sudachi.sudachi_emu"))
        assertEquals("Yuzu", StandaloneEmulatorLauncher.friendlyEmulatorName("org.yuzu.yuzu_emu.ea"))
        assertEquals("Kenji-NX", StandaloneEmulatorLauncher.friendlyEmulatorName("org.kenjinx.android"))

        assertTrue(StandaloneEmulatorLauncher.isYuzuFamilyPackage("dev.eden.eden_emulator"))
        assertTrue(StandaloneEmulatorLauncher.isYuzuFamilyPackage("org.citron.citron_emu"))
        assertTrue(StandaloneEmulatorLauncher.isYuzuFamilyPackage("org.sudachi.sudachi_emu"))
        assertFalse(StandaloneEmulatorLauncher.isYuzuFamilyPackage("org.kenjinx.android"))

        val citronActivities = StandaloneEmulatorLauncher.candidateActivityClasses("org.citron.emu", switchSpec)
        assertEquals("org.citron.citron_emu.activities.EmulationActivity", citronActivities.first())
        assertTrue(citronActivities.contains("org.yuzu.yuzu_emu.activities.EmulationActivity"))

        val kenjiActivities = StandaloneEmulatorLauncher.candidateActivityClasses("org.kenjinx.android", switchSpec)
        assertEquals("org.kenjinx.android.MainActivity", kenjiActivities.first())
    }

    @Test
    fun buildsDeterministicRomStreamTokensAndSanitizesFilenames() {
        val token1 = RomStreamProvider.computeToken("content://com.android.externalstorage.documents/tree/x/doc/Cuphead.xci", "Cuphead.xci")
        val token2 = RomStreamProvider.computeToken("content://com.android.externalstorage.documents/tree/x/doc/Cuphead.xci", "Cuphead.xci")
        assertEquals(24, token1.length)
        assertEquals(token1, token2)
        assertEquals("Cuphead.xci", RomStreamProvider.sanitizeFilename("switch/Cuphead.xci"))
        assertEquals("com.vickymianbox.app.romstream", RomStreamProvider.authority("com.vickymianbox.app"))

        assertTrue(RomStreamProvider.isSupportedReadMode("r"))
        assertTrue(RomStreamProvider.isSupportedReadMode("rb"))
        assertTrue(RomStreamProvider.isSupportedReadMode("ro"))
        assertTrue(RomStreamProvider.isSupportedReadMode("rw"))
        assertTrue(RomStreamProvider.isSupportedReadMode("r+"))
        assertFalse(RomStreamProvider.isSupportedReadMode("w"))
        assertFalse(RomStreamProvider.isSupportedReadMode("wt"))
        assertFalse(RomStreamProvider.isSupportedReadMode("wa"))
        assertFalse(RomStreamProvider.isSupportedReadMode(""))
    }
}
