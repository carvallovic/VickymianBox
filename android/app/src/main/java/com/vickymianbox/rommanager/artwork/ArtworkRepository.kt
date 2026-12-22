package com.vickymianbox.rommanager.artwork

import android.content.Context
import com.vickymianbox.rommanager.data.ArtworkCandidate
import com.vickymianbox.rommanager.data.ArtworkProvider
import com.vickymianbox.rommanager.data.ArtworkSearchResponse
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.data.ScreenScraperCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
data class LibretroModule(
    val path: String,
    val repo: String,
    val branch: String = "master"
)

class ArtworkRepository(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val cloudflareCoversBaseUrl: String = DEFAULT_CLOUDFLARE_COVERS_BASE_URL
) {
    @Serializable
    private data class StoredState(
        val version: Int = STATE_VERSION,
        val covers: MutableMap<String, String> = mutableMapOf(),
        val autoMisses: MutableSet<String> = mutableSetOf(),
        val libretroModules: MutableList<LibretroModule> = mutableListOf(),
        val libretroTrees: MutableMap<String, List<String>> = mutableMapOf()
    )

    private val artworkDir = File(context.filesDir, "artwork").apply { mkdirs() }
    private val coversDir = File(artworkDir, "covers").apply { mkdirs() }
    private val stateFile = File(artworkDir, "state.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stateMutex = Mutex()
    private val modulesFetchMutex = Mutex()
    private val treeFetchMutexes = ConcurrentHashMap<String, Mutex>()
    private val screenScraperMutex = Mutex()
    private var state: StoredState = loadStateFromDisk()

    private fun loadStateFromDisk(): StoredState {
        if (!stateFile.exists()) return StoredState()
        val loaded = runCatching {
            json.decodeFromString<StoredState>(stateFile.readText(Charsets.UTF_8))
        }.getOrElse { StoredState() }
        // Si venimos de la versión anterior con autoMisses falsos por 404 de Libretro, limpiamos misses y caché vieja de árboles
        if (loaded.version < STATE_VERSION) {
            return StoredState(
                version = STATE_VERSION,
                covers = loaded.covers,
                autoMisses = mutableSetOf(),
                libretroModules = mutableListOf(),
                libretroTrees = mutableMapOf()
            )
        }
        return loaded
    }

    private fun persistStateLocked() {
        val tmp = File(artworkDir, "state.json.tmp")
        tmp.writeText(json.encodeToString(state), Charsets.UTF_8)
        if (!tmp.renameTo(stateFile)) {
            tmp.copyTo(stateFile, overwrite = true)
            tmp.delete()
        }
    }

    fun getCachedCoverPath(game: GameEntry): String? {
        val key = gameArtworkKey(game)
        val filename = state.covers[key] ?: return null
        val file = File(coversDir, filename)
        return if (file.exists() && file.length() > 0L) file.absolutePath else null
    }

    suspend fun clearScreenScraperMisses() = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            state.autoMisses.clear()
            persistStateLocked()
        }
    }

    suspend fun loadAutoCover(
        game: GameEntry,
        screenScraperCredentials: ScreenScraperCredentials?,
        allowLibretroFallback: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        getCachedCoverPath(game)?.let { return@withContext it }

        val key = gameArtworkKey(game)
        val r2OnlyMissKey = "r2:$key"
        val alreadyMissed = stateMutex.withLock {
            state.autoMisses.contains(key) ||
                (!allowLibretroFallback && state.autoMisses.contains(r2OnlyMissKey))
        }
        if (alreadyMissed) return@withContext null

        var hadTransientFailure = false

        // 1.ª opción automática: Cloudflare R2 por hash exacto `img`
        if (cloudflareCoversBaseUrl.isNotBlank()) {
            val r2Url = buildCloudflareCoverUrl(cloudflareCoversBaseUrl, game)
            if (r2Url != null) {
                try {
                    val saved = downloadAndSaveDirectCover(game, r2Url)
                    if (saved != null) return@withContext saved
                } catch (_: Exception) {
                    hadTransientFailure = true
                }
            }
        }

        // 2.ª opción automática: Libretro Thumbnails (cuando R2 no tiene hash o devolvió 404)
        if (allowLibretroFallback || cloudflareCoversBaseUrl.isBlank()) {
            val libretroMatches = try {
                searchLibretro(game, game.name, refresh = false).results
            } catch (_: Exception) {
                hadTransientFailure = true
                emptyList()
            }
            if (libretroMatches.isNotEmpty()) {
                val saved = runCatching { saveCover(game, libretroMatches.first()) }.getOrNull()
                if (saved != null) return@withContext saved
                hadTransientFailure = true
            }
        }

        // 3.ª opción automática: ScreenScraper (si está configurado)
        if (screenScraperCredentials != null) {
            val ssMatches = try {
                searchScreenScraper(game, game.name, screenScraperCredentials).results
            } catch (_: Exception) {
                hadTransientFailure = true
                emptyList()
            }
            if (ssMatches.isNotEmpty()) {
                val saved = runCatching { saveCover(game, ssMatches.first()) }.getOrNull()
                if (saved != null) return@withContext saved
                hadTransientFailure = true
            }
        }

        // Solo guardar como "sin coincidencia" si NO hubo error de red/rate-limit
        if (!hadTransientFailure) {
            val missKey = if (allowLibretroFallback) key else r2OnlyMissKey
            stateMutex.withLock {
                state.autoMisses.add(missKey)
                persistStateLocked()
            }
        }
        null
    }

    suspend fun searchArtwork(
        game: GameEntry,
        query: String,
        provider: ArtworkProvider,
        theGamesDbApiKey: String,
        screenScraperCredentials: ScreenScraperCredentials?,
        refresh: Boolean = false
    ): ArtworkSearchResponse = withContext(Dispatchers.IO) {
        val cleaned = query.trim().take(160)
        require(cleaned.isNotEmpty()) { "Escribe un nombre para buscar." }
        when (provider) {
            ArtworkProvider.LIBRETRO -> searchLibretro(game, cleaned, refresh)
            ArtworkProvider.SCREENSCRAPER -> {
                val creds = screenScraperCredentials
                    ?: throw IllegalStateException("Configura tus credenciales de ScreenScraper antes de buscar portadas.")
                searchScreenScraper(game, cleaned, creds)
            }
            ArtworkProvider.THEGAMESDB -> {
                if (theGamesDbApiKey.isBlank()) {
                    throw IllegalStateException("Configura tu API key de TheGamesDB antes de buscar portadas.")
                }
                searchTheGamesDb(cleaned, theGamesDbApiKey)
            }
        }
    }

    private suspend fun downloadAndSaveDirectCover(game: GameEntry, imageUrl: String): String? {
        val request = Request.Builder()
            .url(imageUrl)
            .header("Accept", "image/webp,image/*,*/*")
            .header("User-Agent", USER_AGENT)
            .build()
        val bytes = httpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                throw IllegalStateException("Cloudflare R2 respondió con HTTP ${response.code}.")
            }
            response.body?.bytes() ?: return null
        }
        val extension = detectImageExtension(bytes) ?: return null
        val key = gameArtworkKey(game)
        val filename = "$key.$extension"
        val target = File(coversDir, filename)
        val tmp = File(coversDir, "$filename.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        stateMutex.withLock {
            state.covers[key] = filename
            state.autoMisses.remove(key)
            state.autoMisses.remove("r2:$key")
            persistStateLocked()
        }
        return target.absolutePath
    }

    suspend fun saveCover(game: GameEntry, candidate: ArtworkCandidate): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(candidate.imageUrl)
            .header("User-Agent", USER_AGENT)
            .build()
        val bytes = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("No se pudo descargar la imagen (HTTP ${response.code}).")
            }
            response.body?.bytes() ?: throw IllegalStateException("La imagen descargada está vacía.")
        }
        val extension = detectImageExtension(bytes)
            ?: throw IllegalStateException("El archivo descargado no es una imagen PNG/JPG/WebP válida.")

        val key = gameArtworkKey(game)
        val filename = "$key.$extension"
        val target = File(coversDir, filename)
        val tmp = File(coversDir, "$filename.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }

        stateMutex.withLock {
            state.covers[key] = filename
            state.autoMisses.remove(key)
            state.autoMisses.remove("r2:$key")
            persistStateLocked()
        }
        target.absolutePath
    }

    suspend fun verifyScreenScraperCredentials(creds: ScreenScraperCredentials): ScreenScraperCredentials =
        withContext(Dispatchers.IO) {
            val devId = creds.devId.trim()
            val devPass = creds.devPassword.trim()
            val username = creds.username.trim()
            val password = creds.password
            require(devId.isNotEmpty() && devPass.isNotEmpty()) {
                "Introduce Dev ID y Dev Password válidos de ScreenScraper."
            }
            require((username.isEmpty() && password.isEmpty()) || (username.isNotEmpty() && password.isNotEmpty())) {
                "Si indicas usuario de ScreenScraper, debes completar también su contraseña."
            }

            val endpoint = screenScraperVerifyEndpoint(username)
            val urlBuilder = "https://api.screenscraper.fr/api2/$endpoint".toHttpUrl().newBuilder()
                .addQueryParameter("devid", devId)
                .addQueryParameter("devpassword", devPass)
                .addQueryParameter("softname", SCREENSCRAPER_SOFTNAME)
                .addQueryParameter("output", "json")
            if (username.isNotEmpty() && password.isNotEmpty()) {
                urlBuilder.addQueryParameter("ssid", username)
                urlBuilder.addQueryParameter("sspassword", password)
            }
            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("Accept", "application/json")
                .header("User-Agent", "$SCREENSCRAPER_SOFTNAME/1.0")
                .build()
            val body = httpClient.newCall(request).execute().use { response ->
                if (response.code == 403) {
                    throw IllegalStateException("ScreenScraper rechazó las credenciales o bloqueó el acceso (HTTP 403).")
                }
                if (response.code in listOf(423, 426, 429, 430, 431, 503)) {
                    throw IllegalStateException("ScreenScraper limitó temporalmente las consultas o no está disponible (HTTP ${response.code}).")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("ScreenScraper respondió con HTTP ${response.code}.")
                }
                response.body?.string().orEmpty()
            }
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw IllegalStateException("ScreenScraper no devolvió una respuesta JSON válida.")
            val responseObj = root["response"]?.jsonObject

            if (username.isNotEmpty()) {
                val ssuser = responseObj?.get("ssuser")?.jsonObject
                val userId = ssuser?.get("id")?.jsonPrimitive?.contentOrNull
                if (userId.isNullOrBlank()) {
                    throw IllegalStateException("ScreenScraper no validó las credenciales de usuario.")
                }
                val maxThreads = ssuser["maxthreads"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 2) ?: 1
                return@withContext creds.copy(
                    devId = devId,
                    devPassword = devPass,
                    username = username,
                    password = password,
                    maxThreads = maxThreads
                )
            }

            val systems = responseObj?.get("systemes")?.jsonArray
            if (systems == null || systems.isEmpty()) {
                throw IllegalStateException("ScreenScraper no validó las credenciales de desarrollador.")
            }
            creds.copy(
                devId = devId,
                devPassword = devPass,
                username = "",
                password = "",
                maxThreads = 1
            )
        }

    private suspend fun getLibretroModules(refresh: Boolean): List<LibretroModule> {
        val cached = stateMutex.withLock { if (!refresh) state.libretroModules.toList() else emptyList() }
        if (cached.isNotEmpty()) return cached

        return modulesFetchMutex.withLock {
            val rechecked = stateMutex.withLock { if (!refresh) state.libretroModules.toList() else emptyList() }
            if (rechecked.isNotEmpty()) return@withLock rechecked

            val request = Request.Builder()
                .url("https://api.github.com/repos/libretro-thumbnails/libretro-thumbnails/contents/.gitmodules")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", USER_AGENT)
                .build()
            val body = httpClient.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    throw IllegalStateException("GitHub limitó temporalmente la consulta de sistemas Libretro.")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("No se pudo consultar Libretro (HTTP ${response.code}).")
                }
                response.body?.string().orEmpty()
            }
            val payload = json.parseToJsonElement(body).jsonObject
            val contentB64 = payload["content"]?.jsonPrimitive?.contentOrNull?.replace("\n", "")
                ?: throw IllegalStateException("Respuesta inesperada de Libretro.")
            val text = java.util.Base64.getDecoder().decode(contentB64).toString(Charsets.UTF_8)
            val modules = parseLibretroModules(text)
            if (modules.isEmpty()) {
                throw IllegalStateException("No se encontró la lista de sistemas de Libretro.")
            }

            stateMutex.withLock {
                state.libretroModules.clear()
                state.libretroModules.addAll(modules)
                persistStateLocked()
            }
            modules
        }
    }

    private suspend fun getLibretroBoxarts(module: LibretroModule, refresh: Boolean): List<String> {
        val cached = stateMutex.withLock { if (!refresh) state.libretroTrees[module.repo] else null }
        if (cached != null) return cached

        val repoMutex = treeFetchMutexes.computeIfAbsent(module.repo) { Mutex() }
        return repoMutex.withLock {
            val rechecked = stateMutex.withLock { if (!refresh) state.libretroTrees[module.repo] else null }
            if (rechecked != null) return@withLock rechecked

            val treeUrl = HttpUrl.Builder()
                .scheme("https")
                .host("api.github.com")
                .addPathSegment("repos")
                .addPathSegment(LIBRETRO_OWNER)
                .addPathSegment(module.repo)
                .addPathSegment("git")
                .addPathSegment("trees")
                .addPathSegment(module.branch)
                .addQueryParameter("recursive", "1")
                .build()

            val request = Request.Builder()
                .url(treeUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", USER_AGENT)
                .build()
            val body = httpClient.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    throw IllegalStateException("GitHub limitó temporalmente la consulta del índice de portadas.")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("No se pudo consultar el índice de Libretro (HTTP ${response.code}).")
                }
                response.body?.string().orEmpty()
            }
            val tree = runCatching {
                json.parseToJsonElement(body).jsonObject["tree"]?.jsonArray
            }.getOrNull() ?: emptyList()

            val files = tree.mapNotNull { item ->
                val obj = item.jsonObject
                if (obj["type"]?.jsonPrimitive?.contentOrNull != "blob") return@mapNotNull null
                val itemPath = obj["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (itemPath.startsWith("Named_Boxarts/") &&
                    (itemPath.endsWith(".png", true) || itemPath.endsWith(".jpg", true) || itemPath.endsWith(".jpeg", true) || itemPath.endsWith(".webp", true))
                ) {
                    itemPath.removePrefix("Named_Boxarts/")
                } else {
                    null
                }
            }
            stateMutex.withLock {
                state.libretroTrees[module.repo] = files
                persistStateLocked()
            }
            files
        }
    }

    private suspend fun searchLibretro(game: GameEntry, query: String, refresh: Boolean): ArtworkSearchResponse {
        val modules = getLibretroModules(refresh)
        val module = findLibretroModule(game, modules)
            ?: return ArtworkSearchResponse(ArtworkProvider.LIBRETRO, emptyList(), note = "Sistema no encontrado en Libretro.")
        val files = getLibretroBoxarts(module, refresh)
        if (files.isEmpty()) {
            return ArtworkSearchResponse(ArtworkProvider.LIBRETRO, emptyList())
        }

        val normalizedQuery = normalizeMatchTitle(query)
        val tokens = normalizedQuery.split(" ").filter { it.length >= 2 }

        val scored = files.mapNotNull { filename ->
            val base = filename.replace(Regex("\\.(png|jpe?g|webp)$", RegexOption.IGNORE_CASE), "")
            val normFile = normalizeMatchTitle(base)
            val score = when {
                normFile == normalizedQuery -> 100
                normFile.startsWith("$normalizedQuery ") || normFile.startsWith(normalizedQuery) -> 85
                normalizedQuery.length >= 4 && normFile.contains(normalizedQuery) -> 70
                tokens.size >= 2 && tokens.all { normFile.contains(it) } -> 55
                else -> 0
            }
            if (score <= 0) return@mapNotNull null
            val regionBonus = when {
                base.contains("(USA)", ignoreCase = true) || Regex("\\bUSA\\b", RegexOption.IGNORE_CASE).containsMatchIn(base) -> 8
                base.contains("(World)", ignoreCase = true) -> 6
                base.contains("(Europe)", ignoreCase = true) -> 4
                else -> 0
            }
            Triple(filename, base, score + regionBonus)
        }.sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second.length })
            .take(15)

        val candidates = scored.map { (filename, title, _) ->
            ArtworkCandidate(
                id = "libretro:${module.repo}/$filename",
                title = title,
                platform = module.path,
                imageUrl = buildLibretroImageUrl(module, "Named_Boxarts/$filename"),
                provider = ArtworkProvider.LIBRETRO.name
            )
        }
        return ArtworkSearchResponse(ArtworkProvider.LIBRETRO, candidates)
    }

    private suspend fun searchScreenScraper(
        game: GameEntry,
        query: String,
        creds: ScreenScraperCredentials
    ): ArtworkSearchResponse = screenScraperMutex.withLock {
        val urlBuilder = "https://api.screenscraper.fr/api2/jeuRecherche.php".toHttpUrl().newBuilder()
            .addQueryParameter("devid", creds.devId)
            .addQueryParameter("devpassword", creds.devPassword)
            .addQueryParameter("softname", SCREENSCRAPER_SOFTNAME)
            .addQueryParameter("output", "json")
            .addQueryParameter("recherche", query)
        if (creds.username.isNotBlank() && creds.password.isNotBlank()) {
            urlBuilder.addQueryParameter("ssid", creds.username)
            urlBuilder.addQueryParameter("sspassword", creds.password)
        }
        screenScraperSystemIds[game.consoleId.lowercase()]?.let { sysId ->
            urlBuilder.addQueryParameter("systemeid", sysId.toString())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json")
            .header("User-Agent", "$SCREENSCRAPER_SOFTNAME/1.0")
            .build()
        val body = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("ScreenScraper respondió con HTTP ${response.code}.")
            }
            response.body?.string().orEmpty()
        }
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@withLock ArtworkSearchResponse(ArtworkProvider.SCREENSCRAPER, emptyList())
        val gamesArray = root["response"]?.jsonObject?.get("jeux")?.jsonArray
            ?: return@withLock ArtworkSearchResponse(ArtworkProvider.SCREENSCRAPER, emptyList())

        val candidates = gamesArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val names = obj["noms"] as? JsonArray
            val title = pickPreferredText(names) ?: query
            val system = obj["systeme"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull ?: ""
            val dates = obj["dates"] as? JsonArray
            val year = dates?.firstNotNullOfOrNull { d ->
                val text = (d as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: ""
                Regex("""\b(19\d{2}|20\d{2})\b""").find(text)?.groupValues?.get(1)
            } ?: ""
            val medias = obj["medias"] as? JsonArray ?: return@mapNotNull null
            val boxUrl = pickBestScreenScraperMedia(medias) ?: return@mapNotNull null
            ArtworkCandidate(
                id = "ss:$id",
                title = title,
                platform = system,
                year = year,
                imageUrl = boxUrl,
                provider = ArtworkProvider.SCREENSCRAPER.name
            )
        }.take(15)

        ArtworkSearchResponse(ArtworkProvider.SCREENSCRAPER, candidates)
    }

    private fun searchTheGamesDb(query: String, apiKey: String): ArtworkSearchResponse {
        val url = "https://api.thegamesdb.net/v1.1/Games/ByGameName".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", apiKey.trim())
            .addQueryParameter("name", query)
            .addQueryParameter("include", "boxart,platform")
            .addQueryParameter("fields", "platform")
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val body = httpClient.newCall(request).execute().use { response ->
            if (response.code == 403) {
                throw IllegalStateException("TheGamesDB rechazó la API key o se alcanzó el límite mensual.")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("TheGamesDB respondió con HTTP ${response.code}.")
            }
            response.body?.string().orEmpty()
        }
        val root = json.parseToJsonElement(body).jsonObject
        val remaining = root["remaining_monthly_allowance"]?.jsonPrimitive?.intOrNull
        val data = root["data"]?.jsonObject
        val games = data?.get("games")?.jsonArray ?: return ArtworkSearchResponse(
            ArtworkProvider.THEGAMESDB, emptyList(), remainingAllowance = remaining
        )
        val include = root["include"]?.jsonObject
        val boxart = include?.get("boxart")?.jsonObject
        val baseUrl = boxart?.get("base_url")?.jsonObject?.get("medium")?.jsonPrimitive?.contentOrNull
            ?: boxart?.get("base_url")?.jsonObject?.get("small")?.jsonPrimitive?.contentOrNull
            ?: return ArtworkSearchResponse(ArtworkProvider.THEGAMESDB, emptyList(), remainingAllowance = remaining)
        val boxartData = boxart?.get("data")?.jsonObject
        val platformsData = include?.get("platform")?.jsonObject?.get("data")?.jsonObject

        val candidates = games.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["game_title"]?.jsonPrimitive?.contentOrNull ?: ""
            val releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull ?: ""
            val year = releaseDate.take(4).takeIf { it.all(Char::isDigit) } ?: ""
            val platformId = obj["platform"]?.jsonPrimitive?.contentOrNull
            val platformName = platformId?.let {
                platformsData?.get(it)?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
            } ?: ""
            val artArray = boxartData?.get(id)?.jsonArray ?: return@mapNotNull null
            val front = artArray.firstOrNull {
                val a = it.jsonObject
                a["type"]?.jsonPrimitive?.contentOrNull == "boxart" &&
                    a["side"]?.jsonPrimitive?.contentOrNull == "front"
            } ?: artArray.firstOrNull()
            val filename = front?.jsonObject?.get("filename")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ArtworkCandidate(
                id = "tgdb:$id",
                title = title,
                platform = platformName,
                year = year,
                imageUrl = baseUrl + filename,
                provider = ArtworkProvider.THEGAMESDB.name
            )
        }.take(18)

        return ArtworkSearchResponse(
            provider = ArtworkProvider.THEGAMESDB,
            results = candidates,
            remainingAllowance = remaining
        )
    }

    private fun pickPreferredText(array: JsonArray?): String? {
        if (array == null || array.isEmpty()) return null
        val priority = listOf("us", "wor", "eu", "es", "ss", "jp")
        for (region in priority) {
            val found = array.firstOrNull {
                (it as? JsonObject)?.get("region")?.jsonPrimitive?.contentOrNull?.equals(region, true) == true
            } as? JsonObject
            val text = found?.get("text")?.jsonPrimitive?.contentOrNull
            if (!text.isNullOrBlank()) return text
        }
        return (array.firstOrNull() as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
    }

    private fun pickBestScreenScraperMedia(medias: JsonArray): String? {
        val types = listOf("box-2D", "box-2D-front", "box-3D", "ss", "sstitle")
        val regions = listOf("us", "wor", "eu", "es", "jp")
        for (type in types) {
            for (region in regions) {
                val match = medias.firstOrNull { elem ->
                    val obj = elem as? JsonObject ?: return@firstOrNull false
                    obj["type"]?.jsonPrimitive?.contentOrNull.equals(type, ignoreCase = true) &&
                        obj["region"]?.jsonPrimitive?.contentOrNull.equals(region, ignoreCase = true)
                } as? JsonObject
                val url = match?.get("url")?.jsonPrimitive?.contentOrNull
                if (!url.isNullOrBlank() && url.startsWith("https://")) return url
            }
            val anyRegion = medias.firstOrNull { elem ->
                val obj = elem as? JsonObject ?: return@firstOrNull false
                obj["type"]?.jsonPrimitive?.contentOrNull.equals(type, ignoreCase = true)
            } as? JsonObject
            val url = anyRegion?.get("url")?.jsonPrimitive?.contentOrNull
            if (!url.isNullOrBlank() && url.startsWith("https://")) return url
        }
        return null
    }

    companion object {
        private const val STATE_VERSION = 4
        private const val LIBRETRO_OWNER = "libretro-thumbnails"
        private const val SCREENSCRAPER_SOFTNAME = "VickymianBox"
        private const val USER_AGENT = "VickymianBox/1.0"
        const val DEFAULT_CLOUDFLARE_COVERS_BASE_URL = "https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev"

        fun buildCloudflareCoverUrl(baseUrl: String, game: GameEntry): String? {
            val cleanBase = baseUrl.trim().trimEnd('/')
            if (cleanBase.isEmpty()) return null
            val consoleId = game.consoleId.lowercase().replace(Regex("[^a-z0-9_-]"), "")
            val cleanImg = game.img.trim().replace(Regex("[^a-zA-Z0-9._-]"), "")
            if (consoleId.isEmpty() || cleanImg.isEmpty()) return null
            val filename = if (Regex("\\.(webp|png|jpe?g)$", RegexOption.IGNORE_CASE).containsMatchIn(cleanImg)) {
                cleanImg
            } else {
                "$cleanImg.webp"
            }
            return "$cleanBase/$consoleId/$filename"
        }

        internal fun screenScraperVerifyEndpoint(username: String): String {
            return if (username.trim().isNotEmpty()) "ssuserInfos.php" else "systemesListe.php"
        }

        private val libretroAliases = mapOf(
            "snes" to listOf("Nintendo - Super Nintendo Entertainment System"),
            "nes" to listOf("Nintendo - Nintendo Entertainment System"),
            "fds" to listOf("Nintendo - Family Computer Disk System"),
            "megadrive" to listOf("Sega - Mega Drive - Genesis"),
            "genesis" to listOf("Sega - Mega Drive - Genesis"),
            "megacd" to listOf("Sega - Mega-CD - Sega CD"),
            "segacd" to listOf("Sega - Mega-CD - Sega CD"),
            "sega32x" to listOf("Sega - 32X"),
            "32x" to listOf("Sega - 32X"),
            "sg1000" to listOf("Sega - SG-1000"),
            "gb" to listOf("Nintendo - Game Boy"),
            "gameboy" to listOf("Nintendo - Game Boy"),
            "gbc" to listOf("Nintendo - Game Boy Color"),
            "gba" to listOf("Nintendo - Game Boy Advance"),
            "n64" to listOf("Nintendo - Nintendo 64"),
            "3ds" to listOf("Nintendo - Nintendo 3DS"),
            "nds" to listOf("Nintendo - Nintendo DS"),
            "ds" to listOf("Nintendo - Nintendo DS"),
            "ps1" to listOf("Sony - PlayStation"),
            "psx" to listOf("Sony - PlayStation"),
            "ps2" to listOf("Sony - PlayStation 2"),
            "ps3" to listOf("Sony - PlayStation 3"),
            "psp" to listOf("Sony - PlayStation Portable"),
            "psvita" to listOf("Sony - PlayStation Vita"),
            "gamecube" to listOf("Nintendo - GameCube"),
            "gc" to listOf("Nintendo - GameCube"),
            "wii" to listOf("Nintendo - Wii"),
            "wiiu" to listOf("Nintendo - Wii U"),
            "switch" to listOf("Nintendo - Nintendo Switch"),
            "dreamcast" to listOf("Sega - Dreamcast"),
            "naomi" to listOf("Sega - NAOMI"),
            "atomiswave" to listOf("Atomiswave"),
            "saturn" to listOf("Sega - Saturn"),
            "mastersystem" to listOf("Sega - Master System - Mark III"),
            "gamegear" to listOf("Sega - Game Gear"),
            "atari2600" to listOf("Atari - 2600"),
            "atari7800" to listOf("Atari - 7800"),
            "lynx" to listOf("Atari - Lynx"),
            "fbneo" to listOf("FBNeo - Arcade Games", "MAME"),
            "arcade" to listOf("FBNeo - Arcade Games", "MAME"),
            "mame" to listOf("MAME", "FBNeo - Arcade Games"),
            "cps1" to listOf("FBNeo - Arcade Games", "MAME"),
            "cps2" to listOf("FBNeo - Arcade Games", "MAME"),
            "cps3" to listOf("FBNeo - Arcade Games", "MAME"),
            "neogeo" to listOf("SNK - Neo Geo"),
            "ngp" to listOf("SNK - Neo Geo Pocket"),
            "ngpc" to listOf("SNK - Neo Geo Pocket Color"),
            "pcengine" to listOf("NEC - PC Engine - TurboGrafx 16"),
            "pcenginecd" to listOf("NEC - PC Engine CD - TurboGrafx-CD"),
            "pcecd" to listOf("NEC - PC Engine CD - TurboGrafx-CD"),
            "virtualboy" to listOf("Nintendo - Virtual Boy"),
            "wswan" to listOf("Bandai - WonderSwan"),
            "wswanc" to listOf("Bandai - WonderSwan Color"),
            "colecovision" to listOf("Coleco - ColecoVision"),
            "xbox" to listOf("Microsoft - Xbox"),
            "xbox360" to listOf("Microsoft - Xbox 360")
        )

        private val screenScraperSystemIds = mapOf(
            "megadrive" to 1, "genesis" to 1, "mastersystem" to 2, "nes" to 3, "snes" to 4,
            "gb" to 9, "gbc" to 10, "gba" to 12, "gamecube" to 13, "n64" to 14, "nds" to 15,
            "wii" to 16, "3ds" to 17, "wiiu" to 18, "gamegear" to 21, "saturn" to 22, "dreamcast" to 23,
            "xbox" to 32, "xbox360" to 33, "psx" to 57, "ps1" to 57, "ps2" to 58, "ps3" to 59,
            "psp" to 61, "psvita" to 62, "mame" to 75, "neogeo" to 142, "switch" to 225, "ps4" to 237,
            "windows" to 138
        )

        fun parseLibretroModules(contents: String): List<LibretroModule> {
            val modules = mutableListOf<LibretroModule>()
            var pathVal: String? = null
            var urlVal: String? = null
            var branchVal: String? = null

            fun flush() {
                val p = pathVal?.trim()
                val u = urlVal?.trim()
                if (!p.isNullOrEmpty() && !u.isNullOrEmpty()) {
                    val uri = runCatching { URI(u) }.getOrNull()
                    if (uri != null &&
                        uri.host.equals("github.com", ignoreCase = true) &&
                        uri.path.orEmpty().startsWith("/$LIBRETRO_OWNER/")
                    ) {
                        val segments = uri.path.orEmpty().split("/").filter { it.isNotEmpty() }
                        val repo = segments.getOrNull(1)?.removeSuffix(".git")
                        if (!repo.isNullOrEmpty()) {
                            modules.add(LibretroModule(path = p, repo = repo, branch = branchVal?.trim().takeUnless { it.isNullOrEmpty() } ?: "master"))
                        }
                    }
                }
                pathVal = null
                urlVal = null
                branchVal = null
            }

            val sectionRegex = Regex("""^\[submodule "([^"]+)"\]$""")
            val propRegex = Regex("""^\s*(path|url|branch)\s*=\s*(.+?)\s*$""")
            for (line in contents.split(Regex("\\r?\\n"))) {
                if (sectionRegex.matches(line)) {
                    flush()
                    continue
                }
                val prop = propRegex.matchEntire(line)
                if (prop != null) {
                    when (prop.groupValues[1]) {
                        "path" -> pathVal = prop.groupValues[2]
                        "url" -> urlVal = prop.groupValues[2]
                        "branch" -> branchVal = prop.groupValues[2]
                    }
                }
            }
            flush()
            return modules
        }

        fun findLibretroModule(game: GameEntry, modules: List<LibretroModule>): LibretroModule? {
            val consoleId = game.consoleId.lowercase()
            val aliases = libretroAliases[consoleId]
                ?: listOf(game.consoleName, game.consoleShortName, consoleId.replace(Regex("[-_]"), " "))
            val orderedAliases = aliases.filter { it.isNotBlank() }.sortedByDescending { it.length }
            for (alias in orderedAliases) {
                val normalized = normalizeSystemName(alias)
                if (normalized.isEmpty()) continue
                val matches = modules.filter { normalizeSystemName(it.path).contains(normalized) }
                if (matches.isNotEmpty()) {
                    return matches.firstOrNull { normalizeSystemName(it.path) == normalized }
                        ?: matches.minByOrNull { normalizeSystemName(it.path).length }
                }
            }
            return null
        }

        fun buildLibretroImageUrl(module: LibretroModule, imagePath: String): String {
            val builder = HttpUrl.Builder()
                .scheme("https")
                .host("raw.githubusercontent.com")
                .addPathSegment(LIBRETRO_OWNER)
                .addPathSegment(module.repo)
                .addPathSegment(module.branch)
            for (segment in imagePath.split("/").filter { it.isNotEmpty() }) {
                builder.addPathSegment(segment)
            }
            return builder.build().toString()
        }

        fun gameArtworkKey(game: GameEntry): String {
            val identity = listOf(game.consoleId, game.name, game.file)
                .joinToString("\u0000") { Normalizer.normalize(it, Normalizer.Form.NFKC).trim().lowercase() }
            val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun normalizeSystemName(value: String): String {
            return Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
                .replace(Regex("[^a-z0-9]"), "")
        }

        private fun normalizeMatchTitle(value: String): String {
            return Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
                .replace(Regex("\\b(?:disc|disk|cd)\\s*\\d+\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
                .lowercase()
        }

        private fun detectImageExtension(bytes: ByteArray): String? {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4e.toByte() && bytes[3] == 0x47.toByte()
            ) return "png"
            if (bytes.size >= 3 &&
                bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
            ) return "jpg"
            if (bytes.size >= 12 &&
                bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
                bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP"
            ) return "webp"
            return null
        }
    }
}
