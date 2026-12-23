package com.vickymianbox.rommanager.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Ps2BiosDocumentsProviderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun exposesOnlyExistingAllowedBiosFiles() {
        val dir = temporaryFolder.newFolder("ps2")
        val bios = File(dir, "bios.bin").apply { writeText("bios") }
        File(dir, "private.bin").writeText("private")
        val allowed = setOf("bios.bin", "missing.bin", "../private.bin", "sub\\private.bin")

        assertEquals(bios.canonicalFile, Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "bios:bios.bin"))
        assertNull(Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "bios:missing.bin"))
        assertNull(Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "bios:private.bin"))
        assertNull(Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "bios:../private.bin"))
        assertNull(Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "bios:sub\\private.bin"))
        assertNull(Ps2BiosDocumentsProvider.biosFileOrNull(dir, allowed, "ps2_bios"))
    }
}
