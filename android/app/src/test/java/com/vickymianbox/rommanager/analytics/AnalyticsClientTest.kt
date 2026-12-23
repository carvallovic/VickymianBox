package com.vickymianbox.rommanager.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AnalyticsClientTest {
    @Test
    fun includesSanitizedDeviceOnlyOnAppOpen() {
        val client = AnalyticsClient(
            appVersion = "1.0",
            isEnabledProvider = { true },
            deviceManufacturer = " AYN\u0000 ",
            deviceModel = " Odin\u007f" + "x".repeat(80)
        )
        val open = client.buildSanitizedPayload(AnalyticsClient.EVENT_APP_OPEN)!!
        assertEquals("AYN", open.deviceManufacturer)
        assertEquals(("Odin " + "x".repeat(80)).take(64), open.deviceModel)
        val other = client.buildSanitizedPayload(AnalyticsClient.EVENT_GAME_PLAY_START)!!
        assertEquals("", other.deviceManufacturer)
        assertEquals("", other.deviceModel)
    }

    @Test
    fun sanitizesPayloadAndRejectsUnknownEvents() {
        val client = AnalyticsClient(
            appVersion = "0.2.2",
            isEnabledProvider = { true },
            sessionToken = "abc123def456"
        )

        assertNull(client.buildSanitizedPayload(event = "unknown_tracker_event"))

        val payload = client.buildSanitizedPayload(
            event = AnalyticsClient.EVENT_DOWNLOAD_COMPLETE,
            consoleId = " SNES / .. ",
            gameName = "  Super Mario World\u0007 (USA)  ",
            core = "Snes9x",
            detail = "http",
            durationSec = -50
        )
        assertNotNull(payload)
        assertEquals("download_complete", payload!!.event)
        assertEquals("android", payload.platform)
        assertEquals("0.2.2", payload.appVersion)
        assertEquals("snes", payload.consoleId)
        assertEquals("Super Mario World  (USA)", payload.gameName)
        assertEquals("snes9x", payload.core)
        assertEquals(0, payload.durationSec)
        assertEquals("abc123def456", payload.sessionToken)
    }

    @Test
    fun refusesNonHttpsEndpoints() {
        val client = AnalyticsClient(
            appVersion = "0.2.2",
            isEnabledProvider = { true },
            endpointUrl = "http://insecure.example.com/v1/events"
        )
        val payload = client.buildSanitizedPayload(AnalyticsClient.EVENT_APP_OPEN)!!
        assertFalse("Nunca debe enviar telemetría por HTTP sin cifrar", client.sendBlocking(payload))
    }
}
