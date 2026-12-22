package com.vickymianbox.rommanager.artwork

import com.vickymianbox.rommanager.data.ConsoleCatalogData
import com.vickymianbox.rommanager.data.ConsoleSummary
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.emulator.LocalRomEntry
import com.vickymianbox.rommanager.emulator.SystemRuntimeRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class LocalRomCatalogMatcherTest {

    private fun loadRegistry(): SystemRuntimeRegistry {
        val file = listOf(
            File("../config/systems-runtime.json"),
            File("../../config/systems-runtime.json"),
            File("config/systems-runtime.json")
        ).first { it.exists() }
        return file.inputStream().use { SystemRuntimeRegistry.fromInputStream(it) }
    }

    @Test
    fun resolvesAliasCatalogIdsAndPrioritizesGameIdPrefix() {
        val registry = loadRegistry()
        val index = listOf(
            ConsoleSummary("arcade", "Arcade", 100),
            ConsoleSummary("cave", "Cave", 20),
            ConsoleSummary("snes", "Super Nintendo", 200),
            ConsoleSummary("gamecube", "Nintendo GameCube", 50)
        )

        val arcadeRom = LocalRomEntry(
            id = "fbneo:xevius.zip:1",
            gameId = "arcade:42",
            consoleId = "fbneo",
            title = "Xevius",
            filename = "xevius.zip",
            sourceUri = "file:///roms/fbneo/xevius.zip"
        )
        val candidates = LocalRomCatalogMatcher.candidateCatalogConsoleIds(arcadeRom, index, registry)
        assertEquals(listOf("arcade", "cave"), candidates)
    }

    @Test
    fun matchesByStemTitleAndRecoversSiblingGroupCoverHashOrCache() {
        val gcSummary = ConsoleSummary("gamecube", "Nintendo GameCube", 2)
        val usa = GameEntry(
            id = "gamecube:1",
            name = "Metal Gear Solid : The Twin Snakes",
            downloadFilename = "Metal Gear Solid - The Twin Snakes (USA) (Disc 1).rvz",
            consoleId = "gamecube",
            img = "abc123coverhash"
        )
        val eurNoImg = GameEntry(
            id = "gamecube:2",
            name = "Metal Gear Solid : The Twin Snakes",
            downloadFilename = "Metal Gear Solid - The Twin Snakes (Europe) (Disc 1).iso",
            consoleId = "gamecube",
            img = ""
        )
        val catalog = ConsoleCatalogData(
            console = gcSummary,
            games = listOf(usa, eurNoImg),
            gameGroups = listOf(listOf("gamecube:1", "gamecube:2"))
        )

        // Caso 1: ROM local escaneado con gameId europeo sin `img` -> hereda `img` del hermano USA
        val localEur = LocalRomEntry(
            id = "gc:eur",
            gameId = "gamecube:2",
            consoleId = "gamecube",
            title = "Metal Gear Solid : The Twin Snakes",
            filename = "Metal Gear Solid - The Twin Snakes (Europe) (Disc 1).zip",
            sourceUri = "file:///roms/gamecube/mgs.zip"
        )
        val match1 = LocalRomCatalogMatcher.matchInCatalog(localEur, catalog)
        assertNotNull(match1)
        assertEquals("abc123coverhash", match1!!.primaryForCover.img)
        assertNull(match1.cachedCoverPath)

        // Caso 2: ROM escaneado sin gameId y nombre de archivo distinto -> matchea por título limpio
        val scanned = LocalRomEntry(
            id = "gc:scanned",
            gameId = "",
            consoleId = "gamecube",
            title = "Metal Gear Solid - The Twin Snakes (USA) (Disc 2)",
            filename = "MGS_Twin_Snakes_Disc2.iso",
            sourceUri = "file:///roms/gamecube/MGS_Twin_Snakes_Disc2.iso"
        )
        val match2 = LocalRomCatalogMatcher.matchInCatalog(scanned, catalog) { g ->
            if (g.id == "gamecube:1") "/cache/covers/mgs.webp" else null
        }
        assertNotNull(match2)
        assertEquals("/cache/covers/mgs.webp", match2!!.cachedCoverPath)
        assertEquals("gamecube:1", match2.primaryForCover.id)
    }
}
