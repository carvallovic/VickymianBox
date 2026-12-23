package com.vickymianbox.rommanager.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.atomic.AtomicInteger

class BugReportClientTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val client = BugReportClient("1.0", " AYN ", "Odin\u0000 2", { false })

    @Test
    fun validatesRequiredFieldsAndSanitizesReport() {
        assertNull(client.buildReport("manual", "", "Juego", "", "Error"))
        assertNull(client.buildReport("manual", "DS", " ", "", "Error"))
        assertNull(client.buildReport("manual", "DS", "Juego", "", " "))
        assertNull(client.buildReport("other", "DS", "Juego", "", "Error"))
        val report = client.buildReport("manual", " DS ", "Juego", "", "Error\n" + "x".repeat(2200))!!
        assertEquals("AYN", report.deviceManufacturer)
        assertEquals("Odin  2", report.deviceModel)
        assertEquals("DS", report.console)
        assertEquals(2000, report.description.length)
    }

    @Test
    fun substitutesUnavailableDeviceFields() {
        val report = BugReportClient("1.0", "", "", { true })
            .buildReport("automatic", "No disponible", "No disponible", "", "Error")!!
        assertEquals("No disponible", report.deviceManufacturer)
        assertEquals("No disponible", report.deviceModel)
    }

    @Test
    fun manualReportIsExplicitEvenWhenAnalyticsIsDisabled() = runBlocking {
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(201).message("Created").body("".toResponseBody()).build()
        }.build()
        val disabledClient = BugReportClient("1.0", "AYN", "Odin", { false }, http = http)
        disabledClient.reportAutomatic("DS", "Juego", "core", "Cierre")
        assertTrue(disabledClient.sendManual("DS", "Juego", "Error"))
        assertEquals(1, requests.get())
    }

    @Test
    fun savesOnlyMinimalCrashInformationWhenEnabled() {
        val dir = temporaryFolder.newFolder()
        val enabledClient = BugReportClient("1.0", "AYN", "Odin", { true })
        enabledClient.saveUncaughtException(dir, "DS", "Juego", "core", IllegalStateException("/private/path"))
        val saved = dir.listFiles()!!.single().readText()
        assertTrue(saved.contains("IllegalStateException"))
        assertTrue(saved.contains("\"console\":\"DS\""))
        assertTrue(!saved.contains("/private/path"))
        client.saveUncaughtException(dir, "DS", "Juego", "core", IllegalStateException("private"))
        assertEquals(1, dir.listFiles()!!.size)
    }
}
