package com.vickymianbox.rommanager.download

import com.vickymianbox.rommanager.data.ArchiveCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class HttpDownloadEngine(
    private val archiveAuthClient: ArchiveAuthClient
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(STALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun downloadToPartial(
        url: String,
        partialFile: File,
        archiveCredentials: ArchiveCredentials?,
        knownTotalBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        partialFile.parentFile?.mkdirs()
        var reconnectAttempt = 0
        var totalBytes = knownTotalBytes

        while (true) {
            coroutineContext.ensureActive()
            var existingBytes = if (partialFile.exists()) partialFile.length() else 0L
            val isArchive = ArchiveAuthClient.isArchiveOrgHost(url)
            var cookie = if (isArchive && archiveCredentials != null) {
                runCatching { archiveAuthClient.getCookie(archiveCredentials, forceRefresh = false) }.getOrDefault("")
            } else {
                ""
            }

            val response = executeWithRetries(
                initialUrl = url,
                rangeStart = existingBytes,
                initialCookie = cookie,
                archiveCredentials = archiveCredentials
            )

            var shouldReconnect = false
            response.use { resp ->
                val isPartial = resp.code == 206
                if (existingBytes > 0L && !isPartial) {
                    // El servidor ignoró el rango; reiniciamos limpio desde 0
                    existingBytes = 0L
                }

                val parsedTotal = parseTotalBytes(resp, existingBytes)
                if (parsedTotal > 0L) totalBytes = parsedTotal

                var downloaded = existingBytes
                onProgress(downloaded, totalBytes)

                val body = resp.body ?: throw IOException("El servidor devolvió una respuesta vacía.")
                try {
                    FileOutputStream(partialFile, existingBytes > 0L && isPartial).use { fos ->
                        val buffer = ByteArray(128 * 1024)
                        val stream = body.byteStream()
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = stream.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, totalBytes)
                        }
                        fos.fd.sync()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SocketTimeoutException) {
                    if (reconnectAttempt < MAX_RECONNECTS) {
                        reconnectAttempt += 1
                        shouldReconnect = true
                    } else {
                        throw IOException("La descarga se detuvo sin recibir datos del servidor.", e)
                    }
                } catch (e: IOException) {
                    if (reconnectAttempt < MAX_RECONNECTS) {
                        reconnectAttempt += 1
                        shouldReconnect = true
                    } else {
                        throw e
                    }
                }

                if (!shouldReconnect && totalBytes > 0L && downloaded < totalBytes) {
                    if (reconnectAttempt < MAX_RECONNECTS) {
                        reconnectAttempt += 1
                        shouldReconnect = true
                    } else {
                        throw IOException("La conexión se cerró antes de completar el archivo ($downloaded / $totalBytes bytes).")
                    }
                }
            }
            if (shouldReconnect) {
                delay(1500L)
                continue
            }
            return
        }
    }

    private suspend fun executeWithRetries(
        initialUrl: String,
        rangeStart: Long,
        initialCookie: String,
        archiveCredentials: ArchiveCredentials?
    ): Response {
        var cookie = initialCookie
        var refreshedSession = false
        var lastError: Exception? = null

        for (attempt in 0..RETRY_DELAYS_MS.size) {
            coroutineContext.ensureActive()
            val response = try {
                followRedirectsSafely(initialUrl, rangeStart, cookie)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt < RETRY_DELAYS_MS.size) {
                    delay(RETRY_DELAYS_MS[attempt])
                    continue
                }
                throw e
            }

            val code = response.code
            if (code in 200..299) return response

            val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
            response.close()

            val isArchive = ArchiveAuthClient.isArchiveOrgHost(initialUrl)
            if (isArchive && !refreshedSession && archiveCredentials != null && code in listOf(401, 403, 500)) {
                refreshedSession = true
                cookie = archiveAuthClient.getCookie(archiveCredentials, forceRefresh = true)
                delay(800L)
                continue
            }

            if (code in RETRYABLE_HTTP_CODES && attempt < RETRY_DELAYS_MS.size) {
                val waitMs = retryAfterSec?.times(1000L)?.coerceIn(500L, 15_000L) ?: RETRY_DELAYS_MS[attempt]
                delay(waitMs)
                continue
            }

            if (code == 401 || code == 403) {
                if (isArchive && archiveCredentials == null) {
                    throw IOException("Este archivo requiere iniciar sesión en Archive.org desde Configuración.")
                }
                throw IOException("Acceso denegado por el servidor (HTTP $code).")
            }
            throw IOException("El servidor respondió con HTTP $code.")
        }

        throw lastError ?: IOException("No se pudo conectar con el servidor.")
    }

    private fun followRedirectsSafely(startUrl: String, rangeStart: Long, archiveCookie: String): Response {
        var currentUrl = startUrl
        repeat(MAX_REDIRECTS) {
            val parsed = currentUrl.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("La URL de descarga no es válida.")
            if (parsed.scheme != "http" && parsed.scheme != "https") {
                throw IllegalArgumentException("Solo se permiten descargas HTTP o HTTPS.")
            }
            val isArchive = ArchiveAuthClient.isArchiveOrgHost(currentUrl)
            val reqBuilder = Request.Builder()
                .url(parsed)
                .header("User-Agent", ArchiveAuthClient.BROWSER_USER_AGENT)
                .header("Accept", "*/*")
            if (isArchive) {
                reqBuilder.header("Referer", "https://archive.org/")
                if (archiveCookie.isNotBlank()) {
                    reqBuilder.header("Cookie", archiveCookie)
                }
            }
            if (rangeStart > 0L) {
                reqBuilder.header("Range", "bytes=$rangeStart-")
            }
            val response = client.newCall(reqBuilder.build()).execute()
            if (response.code in listOf(301, 302, 303, 307, 308)) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirección sin destino.")
                }
                val resolved = parsed.resolve(location)?.toString()
                    ?: throw IOException("URL de redirección inválida.")
                currentUrl = resolved
            } else {
                return response
            }
        }
        throw IOException("Demasiadas redirecciones al descargar el archivo.")
    }

    private fun parseTotalBytes(response: Response, rangeStart: Long): Long {
        if (response.code == 206) {
            val contentRange = response.header("Content-Range") ?: ""
            val total = contentRange.substringAfter("/", "").toLongOrNull()
            if (total != null && total > 0L) return total
        }
        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
        return if (contentLength > 0L) {
            if (response.code == 206) rangeStart + contentLength else contentLength
        } else {
            0L
        }
    }

    companion object {
        private const val STALL_TIMEOUT_MS = 30_000L
        private const val MAX_RECONNECTS = 5
        private const val MAX_REDIRECTS = 10
        private val RETRY_DELAYS_MS = longArrayOf(1200L, 3000L, 6000L)
        private val RETRYABLE_HTTP_CODES = setOf(429, 500, 502, 503, 504)
    }
}
