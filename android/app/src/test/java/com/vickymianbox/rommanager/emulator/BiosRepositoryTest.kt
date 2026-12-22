package com.vickymianbox.rommanager.emulator

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class BiosRepositoryTest {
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

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    private fun md5Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    @Test
    fun parseAndValidateManifestFiltersUntrustedAndUnsafeEntries() {
        val host = "pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev"
        val validSha = sha256Hex("hello".toByteArray())
        val raw = """
            {
              "schemaVersion": 1,
              "baseUrl": "https://$host",
              "items": [
                {
                  "consoleId": "neogeo",
                  "storageFolder": "neogeo",
                  "filename": "neogeo.zip",
                  "required": true,
                  "sha256": "$validSha",
                  "url": "https://$host/bios/neogeo/neogeo.zip"
                },
                {
                  "consoleId": "psx",
                  "storageFolder": "psx",
                  "filename": "../evil.bin",
                  "url": "https://$host/bios/psx/evil.bin"
                },
                {
                  "consoleId": "gba",
                  "storageFolder": "gba",
                  "filename": "gba_bios.bin",
                  "url": "http://$host/bios/gba/gba_bios.bin"
                },
                {
                  "consoleId": "fds",
                  "storageFolder": "fds",
                  "filename": "disksys.rom",
                  "url": "https://evil.example.com/bios/fds/disksys.rom"
                }
              ]
            }
        """.trimIndent()

        val parsed = BiosRepository.parseAndValidateManifest(raw, expectedHost = host)
        assertEquals(1, parsed.items.size)
        assertEquals("neogeo.zip", parsed.items.first().filename)
    }

    @Test
    fun ensureRequiredBiosAndSyncDownloadVerifyAndPersistFiles() = runBlocking {
        val host = "pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev"
        val neoBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x11, 0x22, 0x33)
        val neoSha = sha256Hex(neoBytes)
        val neoMd5 = md5Hex(neoBytes)

        val manifestJson = """
            {
              "schemaVersion": 1,
              "baseUrl": "https://$host",
              "items": [
                {
                  "consoleId": "neogeo",
                  "storageFolder": "neogeo",
                  "filename": "neogeo.zip",
                  "required": true,
                  "md5": "$neoMd5",
                  "sha256": "$neoSha",
                  "size": ${neoBytes.size},
                  "url": "https://$host/bios/neogeo/neogeo.zip"
                }
              ]
            }
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/bios/manifest.json") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(manifestJson.toResponseBody("application/json".toMediaType()))
                        .build()

                    url.endsWith("/bios/neogeo/neogeo.zip") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(neoBytes.toResponseBody("application/zip".toMediaType()))
                        .build()

                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            })
            .build()

        val registry = loadRegistry()
        val dataDir = tempFolder.newFolder("data")
        val cacheDir = tempFolder.newFolder("cache")
        val layout = VickymianStorageLayout(dataDir, cacheDir, registry.storageConfig).apply {
            ensureBaseDirectories()
        }
        val repo = BiosRepository(
            manifestUrl = "https://$host/bios/manifest.json",
            httpClient = mockClient
        )

        val neoRuntime = registry.resolve("neogeo")!!
        val ensured = repo.ensureRequiredBiosForConsole(neoRuntime, layout)
        assertEquals(listOf("neogeo.zip"), ensured.downloadedFilenames)
        assertTrue(ensured.stillMissing.isEmpty())

        val savedFile = File(layout.biosDir("neogeo"), "neogeo.zip")
        assertTrue(savedFile.exists())
        assertArrayEquals(neoBytes, savedFile.readBytes())

        // Segunda llamada: ya está lista localmente, no vuelve a descargar
        val second = repo.ensureRequiredBiosForConsole(neoRuntime, layout)
        assertTrue(second.downloadedFilenames.isEmpty())
        assertTrue(second.stillMissing.isEmpty())

        // syncAllMissingBios contabiliza ya presentes y no publicadas
        val summary = repo.syncAllMissingBios(registry, layout)
        assertEquals(0, summary.downloadedCount)
        assertTrue(summary.alreadyPresentCount >= 1)
        assertTrue(summary.notPublishedCount >= 1)
        assertTrue(summary.failedMessages.isEmpty())
    }

    @Test
    fun downloadRejectsCorruptedSha256AndCleansTempFile() = runBlocking {
        val host = "pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev"
        val badBytes = "corrupted".toByteArray()
        val expectedSha = sha256Hex("expected".toByteArray())

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(badBytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val registry = loadRegistry()
        val layout = VickymianStorageLayout(
            tempFolder.newFolder("d2"),
            tempFolder.newFolder("c2"),
            registry.storageConfig
        ).apply { ensureBaseDirectories() }

        val repo = BiosRepository("https://$host/bios/manifest.json", mockClient)
        val item = BiosManifestItem(
            consoleId = "gba",
            storageFolder = "gba",
            filename = "gba_bios.bin",
            sha256 = expectedSha,
            url = "https://$host/bios/gba/gba_bios.bin"
        )

        var failed = false
        try {
            repo.downloadItem(item, layout)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("Debe rechazar archivo con SHA-256 distinto", failed)
        assertFalse(File(layout.biosDir("gba"), "gba_bios.bin").exists())
        assertFalse(File(layout.biosDir("gba"), "gba_bios.bin.tmp").exists())
    }
}
