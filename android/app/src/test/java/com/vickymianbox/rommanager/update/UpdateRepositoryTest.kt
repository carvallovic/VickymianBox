package com.vickymianbox.rommanager.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositoryTest {

    private val trustedHost = "pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev"
    private val validSha = "a".repeat(64)

    @Test
    fun compareSemverOrdersVersionsProperly() {
        assertEquals(1, UpdateRepository.compareSemver("1.2.0", "1.1.0"))
        assertEquals(1, UpdateRepository.compareSemver("1.10.0", "1.2.0"))
        assertEquals(0, UpdateRepository.compareSemver("v1.1.0", "1.1.0"))
        assertEquals(-1, UpdateRepository.compareSemver("1.0.9", "1.1.0"))
    }

    @Test
    fun validateTrustedHttpsUrlAllowsTrustedAndRejectsHttpOrForeignHost() {
        UpdateRepository.validateTrustedHttpsUrl(
            "https://$trustedHost/releases/v1.2.0/VickymianBox.apk",
            trustedHost
        )

        val httpFailed = runCatching {
            UpdateRepository.validateTrustedHttpsUrl(
                "http://$trustedHost/releases/v1.2.0/VickymianBox.apk",
                trustedHost
            )
        }.isFailure
        assertTrue("HTTP URL must be rejected", httpFailed)

        val foreignFailed = runCatching {
            UpdateRepository.validateTrustedHttpsUrl(
                "https://evil.example.com/releases/v1.2.0/VickymianBox.apk",
                trustedHost
            )
        }.isFailure
        assertTrue("Foreign host URL must be rejected", foreignFailed)
    }

    @Test
    fun evaluateManifestDetectsNewerVersionAndRejectsInvalidSha() {
        val body = """
            {
              "version": "1.2.0",
              "releasedAt": "2026-12-21T15:00:00Z",
              "notes": "Auto-update Cloudflare R2",
              "android": {
                "url": "https://$trustedHost/releases/v1.2.0/VickymianBox.apk",
                "filename": "VickymianBox ROM Manager 1.2.0.apk",
                "versionCode": 10200,
                "sha256": "${validSha.uppercase()}",
                "size": 52428800
              }
            }
        """.trimIndent()

        val updateAvailable = UpdateRepository.evaluateManifest(
            body = body,
            expectedHost = trustedHost,
            currentVersionName = "1.1.0",
            currentVersionCode = 10100
        )
        assertTrue(updateAvailable.available)
        assertEquals("1.2.0", updateAvailable.latestVersion)
        assertNotNull(updateAvailable.artifact)
        assertEquals(validSha, updateAvailable.artifact?.sha256)

        val alreadyCurrent = UpdateRepository.evaluateManifest(
            body = body,
            expectedHost = trustedHost,
            currentVersionName = "1.2.0",
            currentVersionCode = 10200
        )
        assertFalse(alreadyCurrent.available)
        assertNull(alreadyCurrent.artifact)

        val badShaBody = body.replace(validSha.uppercase(), "invalid-sha")
        val badShaFailed = runCatching {
            UpdateRepository.evaluateManifest(
                body = badShaBody,
                expectedHost = trustedHost,
                currentVersionName = "1.1.0",
                currentVersionCode = 10100
            )
        }.isFailure
        assertTrue("Invalid SHA-256 must fail validation", badShaFailed)
    }
}
