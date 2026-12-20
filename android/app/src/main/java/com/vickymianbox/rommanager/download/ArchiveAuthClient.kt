package com.vickymianbox.rommanager.download

import com.vickymianbox.rommanager.data.ArchiveCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ArchiveAuthClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loginMutex = Mutex()
    @Volatile
    private var cachedCookie: String = ""
    @Volatile
    private var cachedEmail: String = ""

    fun clearSession() {
        cachedCookie = ""
        cachedEmail = ""
    }

    suspend fun getCookie(credentials: ArchiveCredentials, forceRefresh: Boolean = false): String =
        withContext(Dispatchers.IO) {
            if (!forceRefresh && cachedCookie.isNotBlank() && cachedEmail == credentials.email) {
                return@withContext cachedCookie
            }
            loginMutex.withLock {
                if (!forceRefresh && cachedCookie.isNotBlank() && cachedEmail == credentials.email) {
                    return@withLock cachedCookie
                }
                val cookie = loginArchiveOrg(credentials.email, credentials.password)
                cachedCookie = cookie
                cachedEmail = credentials.email
                cookie
            }
        }

    suspend fun loginArchiveOrg(email: String, password: String): String = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        require(cleanEmail.isNotEmpty() && cleanEmail.length <= 254 && !cleanEmail.contains('\r') && !cleanEmail.contains('\n')) {
            "El correo de Archive.org no es válido."
        }
        require(password.isNotEmpty() && password.length <= 4096) {
            "La contraseña de Archive.org no es válida."
        }

        val form = FormBody.Builder()
            .add("email", cleanEmail)
            .add("password", password)
            .build()

        val postReq = Request.Builder()
            .url(ARCHIVE_LOGIN_URL)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .post(form)
            .build()

        httpClient.newCall(postReq).execute().use { resp ->
            val bodyText = resp.body?.string().orEmpty()
            val setCookies = resp.headers("Set-Cookie")
            return@withContext parseLoginResponse(resp.code, resp.isSuccessful, bodyText, setCookies, json)
        }
    }

    companion object {
        const val ARCHIVE_LOGIN_URL = "https://archive.org/services/xauthn/?op=login"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun isArchiveOrgHost(url: String): Boolean {
            val parsed = url.toHttpUrlOrNull() ?: return false
            if (parsed.scheme != "https") return false
            val host = parsed.host.lowercase()
            return host == "archive.org" || host.endsWith(".archive.org")
        }

        internal fun parseLoginResponse(
            statusCode: Int,
            isSuccessful: Boolean,
            bodyText: String,
            setCookieHeaders: List<String>,
            json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
        ): String {
            val root = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            val success = root?.get("success")?.jsonPrimitive?.booleanOrNull

            if (!isSuccessful || success == false) {
                val values = root?.get("values")?.jsonObject
                val reason = values?.get("reason")?.jsonPrimitive?.contentOrNull
                val details = when (reason) {
                    "account_not_found" -> "No se encontró la cuenta. Revisa el correo."
                    "account_bad_password" -> "La contraseña es incorrecta."
                    else -> reason
                        ?: root?.get("error")?.jsonPrimitive?.contentOrNull
                        ?: root?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: ""
                }
                val msg = if (details.isNotBlank()) {
                    "Archive.org rechazó el inicio de sesión: $details"
                } else {
                    "Archive.org respondió con HTTP $statusCode al iniciar sesión."
                }
                throw IllegalStateException(msg)
            }

            val jsonCookies = root?.get("values")?.jsonObject?.get("cookies")?.jsonObject
            val userCookie = jsonCookies?.get("logged-in-user")?.jsonPrimitive?.contentOrNull.orEmpty()
            val sigCookie = jsonCookies?.get("logged-in-sig")?.jsonPrimitive?.contentOrNull.orEmpty()
            val jsonCookiesSafe = userCookie.isNotEmpty() &&
                sigCookie.isNotEmpty() &&
                !userCookie.contains(';') && !userCookie.contains('\r') && !userCookie.contains('\n') &&
                !sigCookie.contains(';') && !sigCookie.contains('\r') && !sigCookie.contains('\n')

            val cookieHeader = if (jsonCookiesSafe) {
                "logged-in-user=$userCookie; logged-in-sig=$sigCookie"
            } else {
                extractArchiveCookieHeader(setCookieHeaders)
            }

            if (cookieHeader.isBlank()) {
                throw IllegalStateException("Archive.org no devolvió una sesión válida. Verifica tu cuenta y vuelve a intentarlo.")
            }
            return cookieHeader
        }

        internal fun extractArchiveCookieHeader(setCookieHeaders: List<String>): String {
            val required = listOf("logged-in-user", "logged-in-sig")
            val found = LinkedHashMap<String, String>()
            for (header in setCookieHeaders) {
                val parts = header.split(";")
                val pair = parts.firstOrNull()?.trim() ?: continue
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim().lowercase()
                if (name !in required) continue

                val domainAttr = parts.drop(1).firstOrNull { it.trim().startsWith("domain=", ignoreCase = true) }
                if (domainAttr != null) {
                    val domain = domainAttr.substringAfter('=').trim().trimStart('.').lowercase()
                    if (domain != "archive.org") continue
                }
                found[name] = pair
            }
            if (!required.all { found.containsKey(it) }) return ""
            return required.joinToString("; ") { found.getValue(it) }
        }
    }
}
