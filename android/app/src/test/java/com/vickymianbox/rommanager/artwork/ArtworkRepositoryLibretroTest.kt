package com.vickymianbox.rommanager.artwork

import com.vickymianbox.rommanager.data.GameEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ArtworkRepositoryLibretroTest {
    @Test
    fun parsesGitmodulesRepoWithUnderscoresAndBuildsValidRawUrl() {
        val gitmodules = """
            [submodule "Nintendo - Super Nintendo Entertainment System"]
                path = Nintendo - Super Nintendo Entertainment System
                url = https://github.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System.git
                branch = master
            [submodule "Nintendo - Nintendo 3DS"]
                path = Nintendo - Nintendo 3DS
                url = https://github.com/libretro-thumbnails/Nintendo_-_Nintendo_3DS.git
        """.trimIndent()

        val modules = ArtworkRepository.parseLibretroModules(gitmodules)
        assertEquals(2, modules.size)
        assertEquals("Nintendo_-_Super_Nintendo_Entertainment_System", modules[0].repo)
        assertEquals("Nintendo - Super Nintendo Entertainment System", modules[0].path)
        assertEquals("master", modules[0].branch)

        val snesGame = GameEntry(id = "snes:1", name = "Super Mario World", consoleId = "snes", consoleName = "Super Nintendo")
        val matched = ArtworkRepository.findLibretroModule(snesGame, modules)
        assertNotNull(matched)
        assertEquals("Nintendo_-_Super_Nintendo_Entertainment_System", matched!!.repo)

        val url = ArtworkRepository.buildLibretroImageUrl(matched, "Named_Boxarts/Super Mario World (USA).png")
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Super_Nintendo_Entertainment_System/master/Named_Boxarts/Super%20Mario%20World%20(USA).png",
            url
        )
    }

    @Test
    fun buildsDirectCloudflareR2CoverUrlFromImgHash() {
        val game = GameEntry(
            id = "chihiro:1",
            name = "Ghost Squad",
            consoleId = "chihiro",
            img = "745245320b918288"
        )
        assertEquals(
            "https://pub-demo.r2.dev/chihiro/745245320b918288.webp",
            ArtworkRepository.buildCloudflareCoverUrl("https://pub-demo.r2.dev/", game)
        )
    }

    @Test
    fun mapsArcadeAndModernConsolesToLibretroModules() {
        val modules = listOf(
            LibretroModule(path = "FBNeo - Arcade Games", repo = "FBNeo_-_Arcade_Games"),
            LibretroModule(path = "Nintendo - GameCube", repo = "Nintendo_-_GameCube"),
            LibretroModule(path = "Sony - PlayStation 2", repo = "Sony_-_PlayStation_2"),
            LibretroModule(path = "Nintendo - Wii", repo = "Nintendo_-_Wii")
        )
        assertEquals(
            "FBNeo_-_Arcade_Games",
            ArtworkRepository.findLibretroModule(GameEntry(id = "1", name = "Xevius", consoleId = "fbneo"), modules)?.repo
        )
        assertEquals(
            "Nintendo_-_GameCube",
            ArtworkRepository.findLibretroModule(GameEntry(id = "2", name = "Twin Snakes", consoleId = "gamecube"), modules)?.repo
        )
        assertEquals(
            "Sony_-_PlayStation_2",
            ArtworkRepository.findLibretroModule(GameEntry(id = "3", name = "Castlevania", consoleId = "ps2"), modules)?.repo
        )
        assertEquals(
            "Nintendo_-_Wii",
            ArtworkRepository.findLibretroModule(GameEntry(id = "4", name = "Super Mario Galaxy", consoleId = "wii"), modules)?.repo
        )
    }
}
