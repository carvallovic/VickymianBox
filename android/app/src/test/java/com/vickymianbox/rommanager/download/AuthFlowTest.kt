package com.vickymianbox.rommanager.download

import com.vickymianbox.rommanager.artwork.ArtworkRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AuthFlowTest {
    @Test
    fun parsesArchiveOrgXauthnJsonCookiesAndSetCookieFallback() {
        val jsonBody = """
            {
              "success": true,
              "values": {
                "cookies": {
                  "logged-in-user": "user%40example.com",
                  "logged-in-sig": "abc123sig"
                }
              }
            }
        """.trimIndent()
        val cookie = ArchiveAuthClient.parseLoginResponse(200, true, jsonBody, emptyList())
        assertEquals("logged-in-user=user%40example.com; logged-in-sig=abc123sig", cookie)

        val setCookieFallback = ArchiveAuthClient.parseLoginResponse(
            200,
            true,
            """{"success":true}""",
            listOf(
                "logged-in-user=test%40example.com; Path=/; Domain=.archive.org; Secure",
                "logged-in-sig=sig999; Path=/; Domain=.archive.org; Secure"
            )
        )
        assertEquals("logged-in-user=test%40example.com; logged-in-sig=sig999", setCookieFallback)
    }

    @Test
    fun reportsArchiveOrgBadPasswordReason() {
        val body = """{"success":false,"values":{"reason":"account_bad_password"}}"""
        try {
            ArchiveAuthClient.parseLoginResponse(200, true, body, emptyList())
            fail("Debía rechazar contraseña incorrecta")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("contraseña es incorrecta", ignoreCase = true))
        }
    }

    @Test
    fun picksCorrectScreenScraperVerifyEndpoint() {
        assertEquals("systemesListe.php", ArtworkRepository.screenScraperVerifyEndpoint(""))
        assertEquals("systemesListe.php", ArtworkRepository.screenScraperVerifyEndpoint("   "))
        assertEquals("ssuserInfos.php", ArtworkRepository.screenScraperVerifyEndpoint("vickymian"))
    }
}
