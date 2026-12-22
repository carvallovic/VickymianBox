package com.vickymianbox.rommanager.emulator

import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomExtractorTest {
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
    fun extractsSnesRomFromZipIgnoringReadmeAndReusesCache() = runTest {
        val registry = loadRegistry()
        val snes = registry.resolve("snes")!!
        val cacheDir = tempFolder.newFolder("cache")
        val zipFile = tempFolder.newFile("chrono.zip")

        val romPayload = ByteArray(4096) { (it % 251).toByte() }
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("readme.txt"))
            zos.write("Ignore me".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("Chrono Trigger (USA).sfc"))
            zos.write(romPayload)
            zos.closeEntry()
        }

        val extractor = RomExtractor(cacheDir)
        val first = extractor.prepareRom(RomSourceInput.LocalFile(zipFile), "snes", snes)
        assertTrue(first.extractedFromArchive)
        assertFalse(first.cacheHit)
        assertEquals("Chrono Trigger (USA).sfc", first.romFile.name)
        assertArrayEquals(romPayload, first.romFile.readBytes())

        val second = extractor.prepareRom(RomSourceInput.LocalFile(zipFile), "snes", snes)
        assertTrue("Segunda llamada debe reutilizar caché", second.cacheHit)
        assertEquals(first.romFile.absolutePath, second.romFile.absolutePath)

        val freed = extractor.clearCache()
        assertTrue(freed > 0L)
        assertEquals(0L, extractor.getCacheSizeBytes())
    }

    @Test
    fun extractsGbaRomFromRealSevenZArchiveViaStream() = runTest {
        val registry = loadRegistry()
        val gba = registry.resolve("gba")!!
        val cacheDir = tempFolder.newFolder("cache7z")
        val sevenZFile = tempFolder.newFile("metroid.7z")
        val romSrc = tempFolder.newFile("Metroid Fusion (USA).gba")
        val payload = ByteArray(8192) { ((it * 7) % 256).toByte() }
        romSrc.writeBytes(payload)

        SevenZOutputFile(sevenZFile).use { out ->
            val entry = out.createArchiveEntry(romSrc, "Metroid Fusion (USA).gba")
            out.putArchiveEntry(entry)
            out.write(payload)
            out.closeArchiveEntry()
        }

        val extractor = RomExtractor(cacheDir)
        val streamSource = RomSourceInput.CustomStream(
            cacheIdentity = "saf:metroid.7z",
            filename = "metroid.7z",
            sizeBytes = sevenZFile.length(),
            opener = { sevenZFile.inputStream() }
        )

        val prepared = extractor.prepareRom(streamSource, "gba", gba)
        assertTrue(prepared.extractedFromArchive)
        assertTrue(prepared.copiedFromSafCache)
        assertFalse(prepared.cacheHit)
        assertEquals("Metroid Fusion (USA).gba", prepared.romFile.name)
        assertArrayEquals(payload, prepared.romFile.readBytes())
    }

    @Test
    fun extractsAllTracksForMultiFileCueBinZipAndSelectsCue() = runTest {
        val registry = loadRegistry()
        val psx = registry.resolve("psx")!!
        val cacheDir = tempFolder.newFolder("cachePsx")
        val zipFile = tempFolder.newFile("game_psx.zip")

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("Game (USA).cue"))
            zos.write("FILE \"Game (USA) (Track 1).bin\" BINARY\n".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("Game (USA) (Track 1).bin"))
            zos.write(ByteArray(2048) { 0x11 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("Game (USA) (Track 2).bin"))
            zos.write(ByteArray(1024) { 0x22 })
            zos.closeEntry()
        }

        val extractor = RomExtractor(cacheDir)
        val prepared = extractor.prepareRom(RomSourceInput.LocalFile(zipFile), "psx", psx)
        assertEquals("Game (USA).cue", prepared.romFile.name)
        assertEquals(3, prepared.allExtractedFiles.size)
        assertTrue(File(prepared.romFile.parentFile, "Game (USA) (Track 1).bin").exists())
        assertTrue(File(prepared.romFile.parentFile, "Game (USA) (Track 2).bin").exists())
    }

    @Test
    fun keepsArcadeZipIntactWhenExtractArchivesIsFalse() = runTest {
        val registry = loadRegistry()
        val fbneo = registry.resolve("fbneo")!!
        val cacheDir = tempFolder.newFolder("cacheArcade")
        val zipFile = tempFolder.newFile("mslug.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("201-p1.p1"))
            zos.write(ByteArray(512) { 0x5A })
            zos.closeEntry()
        }

        val extractor = RomExtractor(cacheDir)
        val streamSource = RomSourceInput.CustomStream(
            cacheIdentity = "saf:mslug.zip",
            filename = "mslug.zip",
            sizeBytes = zipFile.length(),
            opener = { zipFile.inputStream() }
        )

        val prepared = extractor.prepareRom(streamSource, "fbneo", fbneo)
        assertFalse("FBNeo no debe descomprimir el .zip", prepared.extractedFromArchive)
        assertTrue("Archivo desde SAF debe copiarse a caché local", prepared.copiedFromSafCache)
        assertEquals("mslug.zip", prepared.romFile.name)
        assertEquals(zipFile.length(), prepared.romFile.length())
    }

    @Test
    fun blocksZipSlipTraversalAttempts() = runTest {
        val registry = loadRegistry()
        val nes = registry.resolve("nes")!!
        val cacheDir = tempFolder.newFolder("cacheSlip")
        val maliciousZip = tempFolder.newFile("evil.zip")

        ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../escaped.nes"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()
        }

        val extractor = RomExtractor(cacheDir)
        try {
            extractor.prepareRom(RomSourceInput.LocalFile(maliciousZip), "nes", nes)
            fail("Debía bloquear el intento de Zip Slip")
        } catch (e: SecurityException) {
            assertTrue(e.message.orEmpty().contains("Zip Slip", ignoreCase = true))
        }
    }

    @Test
    fun evictsOldestCacheEntriesWhenExceedingMaxBudget() = runTest {
        val registry = loadRegistry()
        val nes = registry.resolve("nes")!!
        val cacheDir = tempFolder.newFolder("cacheLru")
        val extractor = RomExtractor(cacheDir, maxCacheBytes = 6000L)

        val rom1 = tempFolder.newFile("rom1.nes").apply { writeBytes(ByteArray(4000) { 1 }) }
        val rom2 = tempFolder.newFile("rom2.nes").apply { writeBytes(ByteArray(4000) { 2 }) }

        val first = extractor.prepareRom(
            RomSourceInput.CustomStream("id1", "rom1.nes", rom1.length()) { rom1.inputStream() },
            "nes",
            nes
        )
        first.romFile.parentFile?.setLastModified(System.currentTimeMillis() - 60_000L)

        val second = extractor.prepareRom(
            RomSourceInput.CustomStream("id2", "rom2.nes", rom2.length()) { rom2.inputStream() },
            "nes",
            nes
        )

        assertTrue("El archivo más reciente debe permanecer en caché", second.romFile.exists())
        assertFalse("El archivo más antiguo debe haberse purgado por LRU", first.romFile.exists())
    }

    @Test
    fun detectsMisnamedChdAndSevenZWithZipExtensionAndExplainsHtmlOrCorruptZip() = runTest {
        val registry = loadRegistry()
        val ps2 = registry.resolve("ps2")!!
        val cacheDir = tempFolder.newFolder("cacheSniff")
        val extractor = RomExtractor(cacheDir)

        // 1. Archivo CHD real pero nombrado .zip -> debe detectarse y entregarse como .chd sin error de ZIP
        val misnamedChd = tempFolder.newFile("castlevania.zip")
        val chdBytes = "MComprHD".toByteArray(Charsets.US_ASCII) + ByteArray(256) { 0x33 }
        misnamedChd.writeBytes(chdBytes)
        val chdRes = extractor.prepareRom(RomSourceInput.LocalFile(misnamedChd), "ps2", ps2)
        assertFalse(chdRes.extractedFromArchive)
        assertEquals("castlevania.chd", chdRes.romFile.name)
        assertArrayEquals(chdBytes, chdRes.romFile.readBytes())

        // 2. Archivo 7z real pero nombrado .zip -> debe extraerse con SevenZFile automáticamente
        val misnamed7z = tempFolder.newFile("game_as_zip.zip")
        val isoSrc = tempFolder.newFile("Game.iso").apply { writeBytes(ByteArray(1024) { 0x42 }) }
        SevenZOutputFile(misnamed7z).use { out ->
            val entry = out.createArchiveEntry(isoSrc, "Game.iso")
            out.putArchiveEntry(entry)
            out.write(isoSrc.readBytes())
            out.closeArchiveEntry()
        }
        val sevenZRes = extractor.prepareRom(RomSourceInput.LocalFile(misnamed7z), "ps2", ps2)
        assertTrue(sevenZRes.extractedFromArchive)
        assertEquals("Game.iso", sevenZRes.romFile.name)

        // 3. Página HTML con extensión .zip -> mensaje claro en español
        val htmlFakeZip = tempFolder.newFile("broken_html.zip").apply {
            writeText("<!DOCTYPE html><html><body>503 Service Unavailable</body></html>")
        }
        try {
            extractor.prepareRom(RomSourceInput.LocalFile(htmlFakeZip), "ps2", ps2)
            fail("Debía rechazar HTML disfrazado de ZIP")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("HTML", ignoreCase = true))
        }
    }

    @Test
    fun extractsZipAndRarOnceIntoPersistentStorageWithoutLruEviction() = runTest {
        val registry = loadRegistry()
        val snes = registry.resolve("snes")!!
        val cacheDir = tempFolder.newFolder("tempCache")
        val persistentDir = tempFolder.newFolder("persistentExtracted")

        var rarExtractCalls = 0
        val fakeRarExtractor = RarArchiveExtractor { _, destDir, _, _, _, _, _, _ ->
            rarExtractCalls++
            val out = File(destDir, "Super Metroid (USA).sfc")
            out.writeBytes(ByteArray(5000) { 0x7A })
            listOf(out)
        }

        // Límite LRU diminuto (4000 bytes) que borraría en cacheDir, pero NUNCA debe borrar persistentDir
        val extractor = RomExtractor(
            cacheRootDir = cacheDir,
            maxCacheBytes = 4000L,
            persistentExtractRootDir = persistentDir,
            rarExtractor = fakeRarExtractor
        )

        val zip1 = tempFolder.newFile("game1.zip")
        ZipOutputStream(FileOutputStream(zip1)).use { zos ->
            zos.putNextEntry(ZipEntry("Game 1.sfc"))
            zos.write(ByteArray(5000) { 0x11 })
            zos.closeEntry()
        }

        val rar2 = tempFolder.newFile("metroid.rar").apply {
            // Firma RAR5: Rar!\x1A\x07\x01\x00
            writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00, 0x00))
        }

        val firstZip = extractor.prepareRom(RomSourceInput.LocalFile(zip1), "snes", snes)
        assertTrue(firstZip.extractedFromArchive)
        assertFalse(firstZip.cacheHit)
        assertTrue(firstZip.romFile.canonicalPath.startsWith(persistentDir.canonicalPath))

        val firstRar = extractor.prepareRom(RomSourceInput.LocalFile(rar2), "snes", snes)
        assertTrue(firstRar.extractedFromArchive)
        assertFalse(firstRar.cacheHit)
        assertEquals(1, rarExtractCalls)
        assertEquals("Super Metroid (USA).sfc", firstRar.romFile.name)
        assertTrue(firstRar.romFile.canonicalPath.startsWith(persistentDir.canonicalPath))

        // Ambos juegos deben seguir descomprimidos y listos sin haber sido purgados por LRU
        assertTrue("El primer ZIP persistente no debe ser purgado por LRU", firstZip.romFile.exists())
        assertTrue("El RAR persistente no debe ser purgado por LRU", firstRar.romFile.exists())

        // Segunda ejecución de ambos: 100% instantánea (cacheHit = true) y sin volver a descomprimir RAR
        val secondZip = extractor.prepareRom(RomSourceInput.LocalFile(zip1), "snes", snes)
        assertTrue(secondZip.cacheHit)
        assertEquals(firstZip.romFile.absolutePath, secondZip.romFile.absolutePath)

        val secondRar = extractor.prepareRom(RomSourceInput.LocalFile(rar2), "snes", snes)
        assertTrue(secondRar.cacheHit)
        assertEquals(1, rarExtractCalls)
        assertEquals(firstRar.romFile.absolutePath, secondRar.romFile.absolutePath)
    }
}
