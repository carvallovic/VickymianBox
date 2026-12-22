package com.vickymianbox.rommanager.emulator

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.InputStream

class SystemRuntimeRegistry private constructor(
    val manifest: SystemsRuntimeManifest
) {
    val storageConfig: StorageDirConfig = manifest.storage

    private val canonicalSystems: Map<String, ResolvedSystemRuntime>
    private val lookupByIdOrAlias: Map<String, ResolvedSystemRuntime>

    init {
        val canonical = linkedMapOf<String, ResolvedSystemRuntime>()
        val lookup = linkedMapOf<String, ResolvedSystemRuntime>()

        for ((rawId, spec) in manifest.systems) {
            val id = normalizeKey(rawId)
            if (id.isEmpty()) continue
            val resolved = ResolvedSystemRuntime(canonicalId = id, spec = spec)
            canonical[id] = resolved
            lookup[id] = resolved

            val folderKey = normalizeKey(resolved.storageFolder)
            if (folderKey.isNotEmpty()) {
                lookup.putIfAbsent(folderKey, resolved)
            }
            for (alias in spec.aliases) {
                val aliasKey = normalizeKey(alias)
                if (aliasKey.isNotEmpty()) {
                    lookup.putIfAbsent(aliasKey, resolved)
                }
            }
        }

        canonicalSystems = canonical
        lookupByIdOrAlias = lookup
    }

    fun allSystems(): List<ResolvedSystemRuntime> = canonicalSystems.values.toList()

    fun resolve(consoleId: String?): ResolvedSystemRuntime? {
        if (consoleId.isNullOrBlank()) return null
        return lookupByIdOrAlias[normalizeKey(consoleId)]
    }

    fun isSupportedOnAndroid(consoleId: String?, includeExternal: Boolean = false): Boolean {
        val resolved = resolve(consoleId) ?: return false
        return resolved.isIntegratedOnAndroid ||
            (resolved.isExternalOnAndroid && (resolved.spec.android.visibleByDefault || includeExternal))
    }

    fun canonicalConsoleId(consoleId: String?): String {
        val normalized = normalizeKey(consoleId.orEmpty())
        if (normalized.isEmpty()) return "otros"
        return lookupByIdOrAlias[normalized]?.canonicalId ?: normalized
    }

    fun storageFolderFor(consoleId: String?): String {
        val resolved = resolve(consoleId)
        if (resolved != null) return resolved.storageFolder
        val normalized = normalizeKey(consoleId.orEmpty())
        return normalized.ifEmpty { "otros" }
    }

    fun inferConsoleFromFolderName(folderName: String?): ResolvedSystemRuntime? {
        if (folderName.isNullOrBlank()) return null
        resolve(folderName)?.let { return it }
        val compact = folderName.lowercase().replace(Regex("[^a-z0-9]"), "")
        if (compact.isEmpty()) return null
        return canonicalSystems.values.firstOrNull { runtime ->
            runtime.canonicalId.replace(Regex("[^a-z0-9]"), "") == compact ||
                runtime.name.lowercase().replace(Regex("[^a-z0-9]"), "") == compact ||
                runtime.spec.aliases.any { it.lowercase().replace(Regex("[^a-z0-9]"), "") == compact }
        }
    }

    companion object {
        const val ASSET_FILENAME = "systems-runtime.json"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun normalizeKey(value: String): String {
            return value.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
        }

        fun fromJsonString(content: String): SystemRuntimeRegistry {
            val parsed = json.decodeFromString<SystemsRuntimeManifest>(content)
            return SystemRuntimeRegistry(parsed)
        }

        fun fromInputStream(input: InputStream): SystemRuntimeRegistry {
            return fromJsonString(input.bufferedReader(Charsets.UTF_8).use { it.readText() })
        }

        fun fromAssets(context: Context, assetName: String = ASSET_FILENAME): SystemRuntimeRegistry {
            return context.assets.open(assetName).use { fromInputStream(it) }
        }
    }
}
