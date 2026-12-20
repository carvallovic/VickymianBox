package com.vickymianbox.rommanager.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class CatalogVaultReaderTest {
    @Test
    fun readsRealEncryptedVaultGeneratedByNodePacker() = runTest {
        val vaultFile = File("src/main/assets/catalogs.vmb")
        if (!vaultFile.exists()) return@runTest

        val secret = VaultKeyMaterial.getVaultSecret()
        assertEquals(32, secret.size)

        val reader = CatalogVaultReader(CatalogVaultReader.FileVaultSource(vaultFile), secret)
        val consoles = reader.readIndex()
        assertTrue("Debe leer más de 100 consolas del almacén", consoles.size > 100)
        assertTrue("Debe contener SNES", consoles.any { it.id == "snes" })

        val snes = reader.loadConsole("snes")
        assertEquals("snes", snes.console.id)
        assertTrue(snes.games.isNotEmpty())
        assertTrue(snes.gameGroups.isNotEmpty())

        val switchCatalog = reader.loadConsole("switch")
        assertTrue("Switch debe tener juegos torrent", switchCatalog.games.any { it.isTorrent })
    }

    @Test
    fun rejectsWrongVaultSecret() = runTest {
        val vaultFile = File("src/main/assets/catalogs.vmb")
        if (!vaultFile.exists()) return@runTest

        val wrongSecret = ByteArray(32) { 0x42 }
        val reader = CatalogVaultReader(CatalogVaultReader.FileVaultSource(vaultFile), wrongSecret)
        try {
            reader.readIndex()
            fail("Debía rechazar una clave incorrecta")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("descifrar", ignoreCase = true))
        }
    }
}
