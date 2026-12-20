package com.vickymianbox.rommanager.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentPathMatcherTest {
    @Test
    fun extractsDirectLinkFromMediaFireHtml() {
        val html = """
            <html><body>
            <a id="downloadButton" href="https://download1234.mediafire.com/abc/switch.torrent">Download</a>
            </body></html>
        """.trimIndent()
        assertEquals(
            "https://download1234.mediafire.com/abc/switch.torrent",
            TorrentDownloadEngine.extractMediaFireDownloadUrl(html)
        )
        assertNull(TorrentDownloadEngine.extractMediaFireDownloadUrl("<html>sin enlace</html>"))
    }

    @Test
    fun matchesTargetFileAcrossRootPrefixAndWindowsSlashes() {
        val files = listOf(
            "MIG Switch\\A\\Astral Chain.xci",
            "MIG Switch\\C\\Cuphead\\Cuphead.xci",
            "MIG Switch\\Z\\Zelda.xci"
        )
        assertEquals(1, TorrentDownloadEngine.findTargetFileIndex(files, "C/Cuphead/Cuphead.xci"))
        assertEquals(2, TorrentDownloadEngine.findTargetFileIndex(files, "Zelda.xci"))
        assertNull(TorrentDownloadEngine.findTargetFileIndex(files, "NoExiste.xci"))
    }
}
