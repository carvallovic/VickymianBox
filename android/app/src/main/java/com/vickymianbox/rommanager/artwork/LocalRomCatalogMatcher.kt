package com.vickymianbox.rommanager.artwork

import com.vickymianbox.rommanager.data.ConsoleCatalogData
import com.vickymianbox.rommanager.data.ConsoleSummary
import com.vickymianbox.rommanager.data.GameEntry
import com.vickymianbox.rommanager.emulator.LocalLibraryIndex
import com.vickymianbox.rommanager.emulator.LocalRomEntry
import com.vickymianbox.rommanager.emulator.SystemRuntimeRegistry
import java.text.Normalizer

data class LocalRomCatalogMatch(
    val primaryForCover: GameEntry,
    val matchedGame: GameEntry,
    val groupVariants: List<GameEntry>,
    val cachedCoverPath: String? = null
)

/**
 * Resuelve qué entrada del catálogo cifrado corresponde a un ROM local (`LocalRomEntry`)
 * para recuperar su hash exacto de carátula en Cloudflare R2 o reutilizar la portada ya
 * descargada en caché por cualquier variante del mismo grupo.
 */
object LocalRomCatalogMatcher {

    fun candidateCatalogConsoleIds(
        entry: LocalRomEntry,
        index: List<ConsoleSummary>,
        runtimeRegistry: SystemRuntimeRegistry
    ): List<String> {
        if (index.isEmpty()) return emptyList()
        val indexIds = index.map { it.id }.toSet()
        val ordered = linkedSetOf<String>()

        // 1. Si el gameId trae prefijo de catálogo (ej. "arcade:123", "snes:45"), priorizarlo
        val gameIdPrefix = entry.gameId.substringBefore(':', "").trim().lowercase()
        if (gameIdPrefix.isNotEmpty() && gameIdPrefix in indexIds) {
            ordered.add(gameIdPrefix)
        }

        // 2. Coincidencia exacta por consoleId
        val rawConsoleId = entry.consoleId.trim().lowercase()
        if (rawConsoleId.isNotEmpty() && rawConsoleId in indexIds) {
            ordered.add(rawConsoleId)
        }

        // 3. Todos los catálogos que mapean a la misma consola canónica (ej. fbneo -> arcade, cave)
        val canonicalTarget = runtimeRegistry.canonicalConsoleId(entry.consoleId)
        for (console in index) {
            if (runtimeRegistry.canonicalConsoleId(console.id) == canonicalTarget) {
                ordered.add(console.id)
            }
        }

        return ordered.toList()
    }

    fun matchInCatalog(
        entry: LocalRomEntry,
        catalog: ConsoleCatalogData,
        cachedCoverLookup: (GameEntry) -> String? = { null }
    ): LocalRomCatalogMatch? {
        if (catalog.games.isEmpty()) return null

        val matched = findBestGameEntry(entry, catalog.games) ?: return null
        val gamesById = catalog.games.associateBy { it.id }
        val groupIds = catalog.gameGroups.firstOrNull { ids -> matched.id in ids }
        val variants = groupIds
            ?.mapNotNull { gamesById[it] }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(matched)

        // Prioridad: variante con portada ya en caché → variante exacta con hash `img` →
        // cualquier variante del grupo con hash `img` → variante exacta
        for (variant in variants) {
            val cached = cachedCoverLookup(variant)
            if (!cached.isNullOrBlank()) {
                return LocalRomCatalogMatch(
                    primaryForCover = variant,
                    matchedGame = matched,
                    groupVariants = variants,
                    cachedCoverPath = cached
                )
            }
        }

        val bestForCover = when {
            matched.img.isNotBlank() -> matched
            else -> variants.firstOrNull { it.img.isNotBlank() } ?: matched
        }

        return LocalRomCatalogMatch(
            primaryForCover = bestForCover,
            matchedGame = matched,
            groupVariants = variants,
            cachedCoverPath = null
        )
    }

    private fun findBestGameEntry(entry: LocalRomEntry, games: List<GameEntry>): GameEntry? {
        // 1. Coincidencia exacta por gameId
        if (entry.gameId.isNotBlank()) {
            games.firstOrNull { it.id == entry.gameId }?.let { return it }
        }

        // 2. Coincidencia exacta por nombre de archivo completo
        val entryNormFile = LocalLibraryIndex.normalizeFilename(entry.filename)
        if (entryNormFile.isNotEmpty()) {
            games.firstOrNull { game ->
                candidateFilenames(game).any { LocalLibraryIndex.normalizeFilename(it) == entryNormFile }
            }?.let { return it }
        }

        // 3. Coincidencia por nombre base sin extensión (ej. .zip vs .iso/.sfc/.chd)
        val entryNormStem = LocalLibraryIndex.normalizeStem(entry.filename)
        if (entryNormStem.isNotEmpty()) {
            games.firstOrNull { game ->
                candidateFilenames(game).any { LocalLibraryIndex.normalizeStem(it) == entryNormStem }
            }?.let { return it }
        }

        // 4. Coincidencia por título limpio normalizado (sin región, idiomas, Disc N, etc.)
        val entryCleanTitles = linkedSetOf(
            normalizeCleanTitle(entry.title),
            normalizeCleanTitle(entryNormStem)
        ).filter { it.isNotEmpty() }

        if (entryCleanTitles.isEmpty()) return null

        val exactTitleMatches = games.filter { game ->
            val gameNorm = normalizeCleanTitle(game.name)
            gameNorm.isNotEmpty() && gameNorm in entryCleanTitles
        }
        if (exactTitleMatches.isNotEmpty()) {
            return exactTitleMatches.firstOrNull { it.img.isNotBlank() } ?: exactTitleMatches.first()
        }

        // 5. Coincidencia por tokens completos de alta confianza
        val primaryQuery = entryCleanTitles.first()
        val queryTokens = primaryQuery.split(" ").filter { it.length >= 2 }.toSet()
        if (queryTokens.size < 2) return null

        var bestGame: GameEntry? = null
        var bestScore = 0
        for (game in games) {
            val gameNorm = normalizeCleanTitle(game.name)
            if (gameNorm.isEmpty()) continue
            val gameTokens = gameNorm.split(" ").filter { it.length >= 2 }.toSet()
            if (gameTokens.isEmpty()) continue

            val score = when {
                gameNorm.startsWith("$primaryQuery ") || primaryQuery.startsWith("$gameNorm ") -> 90
                queryTokens == gameTokens -> 88
                queryTokens.all { it in gameTokens } && gameTokens.size <= queryTokens.size + 2 -> 75
                gameTokens.size >= 2 && gameTokens.all { it in queryTokens } && queryTokens.size <= gameTokens.size + 2 -> 72
                else -> 0
            }
            val bonus = if (score > 0 && game.img.isNotBlank()) 5 else 0
            if (score + bonus > bestScore) {
                bestScore = score + bonus
                bestGame = game
            }
        }
        return bestGame
    }

    private fun candidateFilenames(game: GameEntry): List<String> {
        return listOf(
            game.downloadFilename,
            game.file.substringAfterLast('/').substringAfterLast('\\')
        ).filter { it.isNotBlank() }
    }

    fun normalizeCleanTitle(value: String): String {
        return Normalizer.normalize(value, Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("\\b(?:disc|disk|cd)\\s*\\d+\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .lowercase()
    }
}
