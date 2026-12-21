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
}
