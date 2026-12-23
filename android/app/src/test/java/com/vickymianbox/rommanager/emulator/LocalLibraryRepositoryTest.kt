package com.vickymianbox.rommanager.emulator

import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.DownloadStatus
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.GameGroup
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalLibraryRepositoryTest {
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
    fun ps2ExternalRuntimeStreamsSafRomWithoutCopying() = runTest {
        val registry = loadRegistry()
        val layout = VickymianStorageLayout(
            tempFolder.newFolder("ps2-data"),
            tempFolder.newFolder("ps2-cache"),
            registry.storageConfig
        )
        val repo = LocalLibraryRepository(
            null,
            File(layout.romExtractCacheDir, "index.json"),
            registry,
            layout,
            RomExtractor(layout.romExtractCacheDir)
        )
        val entry = LocalRomEntry(
            id = "ps2-game",
            consoleId = "ps2",
            title = "Juego",
            filename = "juego.iso",
            sourceUri = "content://example/juego.iso",
            sizeBytes = 1234L
        )
        val alternative = registry.resolve("ps2")!!.withAndroidAlternative()!!
        val plan = repo.prepareRomForLaunch(entry, alternative)
        assertEquals(AndroidEngineType.STANDALONE_INTENT, plan.runtime!!.engineType)
        assertEquals(alternative, plan.prepared.runtime)
        assertEquals(1234L, plan.prepared.sizeBytes)
        assertTrue(!plan.prepared.copiedFromSafCache)
        assertTrue(!plan.prepared.extractedFromArchive)
    }

    @Test
    fun registersCompletedDownloadsMatchesGroupsAndPersistsIndex() = runTest {
        val registry = loadRegistry()
        val dataDir = tempFolder.newFolder("data")
        val cacheDir = tempFolder.newFolder("cache")
        val indexFile = File(dataDir, "local-library/index.json")
        val layout = VickymianStorageLayout(dataDir, cacheDir, registry.storageConfig)
        val extractor = RomExtractor(layout.romExtractCacheDir)
        val repo = LocalLibraryRepository(null, indexFile, registry, layout, extractor)

        val romFile = File(layout.romsDir("snes").apply { mkdirs() }, "Super Mario World (USA).sfc")
        romFile.writeBytes(ByteArray(1024) { 0x42 })

        val completed = DownloadRecord(
            id = "dl-1",
            gameId = "snes:10",
            consoleId = "snes",
            name = "Super Mario World",
            filename = "Super Mario World (USA).sfc",
            url = "https://example.org/smw.sfc",
            status = DownloadStatus.COMPLETED,
            downloadedBytes = 1024L,
            totalBytes = 1024L,
            destinationDisplay = "roms/snes/Super Mario World (USA).sfc",
            destinationUri = romFile.toURI().toString()
        )
        repo.registerDownloadedRom(completed)

        val catalogEntry = GameEntry(
            id = "snes:10",
            name = "Super Mario World",
            downloadFilename = "Super Mario World (USA).zip",
            consoleId = "snes"
        )
        val group = GameGroup(
            id = "snes:10",
            consoleId = "snes",
            primary = catalogEntry,
            variants = listOf(catalogEntry),
            mergedLanguages = listOf("Inglés")
        )

        val index = repo.buildIndex()
        val found = index.findForGroup(group)
        assertNotNull("Debe detectar el grupo descargado para activar ▶ Jugar", found)
        assertEquals("snes:10", found!!.gameId)

        // Recargar desde disco y comprobar persistencia + matching por nombre base (sin gameId)
        val reloadedRepo = LocalLibraryRepository(null, indexFile, registry, layout, extractor)
        assertEquals(1, reloadedRepo.entries.value.size)
        val otherEntrySameStem = GameEntry(
            id = "snes:999",
            name = "Super Mario World",
            downloadFilename = "Super Mario World (USA).zip",
            consoleId = "snes"
        )
        assertNotNull(reloadedRepo.buildIndex().findForGame(otherEntrySameStem))
    }

    @Test
    fun scansModularRomsFolderPreparesLaunchPlanAndChecksBios() = runTest {
        val registry = loadRegistry()
        val dataDir = tempFolder.newFolder("data2")
        val cacheDir = tempFolder.newFolder("cache2")
        val indexFile = File(dataDir, "local-library/index.json")
        val layout = VickymianStorageLayout(dataDir, cacheDir, registry.storageConfig)
        val extractor = RomExtractor(layout.romExtractCacheDir, persistentExtractRootDir = layout.extractedRomsRootDir)
        val repo = LocalLibraryRepository(null, indexFile, registry, layout, extractor)

        // Crear un ROM .zip de FDS (que requiere disksys.rom) y un .txt que debe ignorarse
        val fdsDir = layout.romsDir("fds").apply { mkdirs() }
        val fdsZip = File(fdsDir, "Zelda FDS.zip")
        ZipOutputStream(FileOutputStream(fdsZip)).use { zos ->
            zos.putNextEntry(ZipEntry("Zelda FDS.fds"))
            zos.write(ByteArray(2048) { 0x33 })
            zos.closeEntry()
        }
        File(fdsDir, "leeme.txt").writeText("no es rom")

        val summary = repo.scanLocalFolders(downloadTreeUri = null, localRomsTreeUri = null)
        assertEquals(1, summary.totalCount)
        assertEquals(1, summary.addedCount)

        val entry = repo.entries.value.single()
        assertEquals("fds", entry.consoleId)

        val plan = repo.prepareRomForLaunch(entry)
        assertTrue(plan.prepared.extractedFromArchive)
        assertEquals("Zelda FDS.fds", plan.prepared.romFile.name)
        assertTrue(plan.savesDir.exists())
        assertTrue(plan.statesDir.exists())
        assertEquals(1, plan.missingRequiredBios.size)
        assertEquals("disksys.rom", plan.missingRequiredBios.first().requirement.filename)

        // Debe persistir la ruta extraída y en la 2.ª ejecución abrir directo sin volver a descomprimir
        val updatedEntry = repo.entries.value.single()
        assertTrue(updatedEntry.hasReadyExtractedRom())
        val extractedDir = File(updatedEntry.extractedDirPath!!)
        assertTrue(extractedDir.exists())

        val secondPlan = repo.prepareRomForLaunch(updatedEntry)
        assertTrue("La segunda ejecución debe usar la ruta ya descomprimida al instante", secondPlan.prepared.cacheHit)
        assertEquals(plan.prepared.romFile.absolutePath, secondPlan.prepared.romFile.absolutePath)

        // Al quitar el juego de Mis juegos se limpia también su carpeta descomprimida persistente
        repo.removeEntry(updatedEntry.id)
        assertTrue("Quitar el juego debe liberar su carpeta descomprimida", !extractedDir.exists())
    }
}
