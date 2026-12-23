package com.vickymianbox.rommanager.emulator

import kotlinx.serialization.Serializable

const val ARMSX2_SOURCE_URL = "https://github.com/ARMSX2/ARMSX2/tree/3.0.5"
const val ARMSX2_LIBRETRO_SOURCE_URL = "https://github.com/ARMSX2/ARMSX2/tree/6a76ea30835cffca5dfb48db3e3da322c29988e5"

internal fun openPs2ApkDownload(
    url: String,
    appName: String,
    packageNames: List<String>,
    openInBrowser: (String) -> Unit,
    enqueueDownload: (String, String) -> Unit
) {
    if ("com.armsx2" in packageNames) {
        openInBrowser(url)
    } else {
        enqueueDownload(url, appName)
    }
}

@Serializable
data class StorageDirConfig(
    val romsDir: String = "roms",
    val biosDir: String = "bios",
    val savesDir: String = "saves",
    val statesDir: String = "states",
    val logsDir: String = "logs"
)

@Serializable
data class BiosRequirement(
    val filename: String,
    val required: Boolean = true,
    val md5: String = "",
    val description: String = ""
)

@Serializable
data class AndroidRuntimeSpec(
    val engine: String = "unsupported",
    val core: String = "",
    val fallbackCore: String = "",
    val coreLibrary: String = "",
    val fallbackCoreLibrary: String = "",
    val packagedInApk: Boolean = false,
    val visibleByDefault: Boolean = false,
    val appName: String = "",
    val packageNames: List<String> = emptyList(),
    val activityClass: String = "",
    val installUrl: String = "",
    val r2ApkUrl: String = ""
)

@Serializable
data class WindowsRuntimeSpec(
    val engine: String = "unsupported",
    val core: String = "",
    val emulatorId: String = "",
    val appName: String = ""
)

@Serializable
data class SystemRuntimeSpec(
    val name: String,
    val aliases: List<String> = emptyList(),
    val storageFolder: String = "",
    val extensions: List<String> = emptyList(),
    val extractArchives: Boolean = true,
    val archiveExtensions: List<String> = listOf(".zip", ".7z", ".rar"),
    val android: AndroidRuntimeSpec = AndroidRuntimeSpec(),
    val androidAlternative: AndroidRuntimeSpec? = null,
    val androidAlternatives: Map<String, AndroidRuntimeSpec> = emptyMap(),
    val windows: WindowsRuntimeSpec = WindowsRuntimeSpec(),
    val bios: List<BiosRequirement> = emptyList()
)

@Serializable
data class SystemsRuntimeManifest(
    val schemaVersion: Int = 1,
    val storage: StorageDirConfig = StorageDirConfig(),
    val systems: Map<String, SystemRuntimeSpec> = emptyMap()
)

enum class AndroidEngineType {
    LIBRETRO,
    STANDALONE_INTENT,
    UNSUPPORTED
}

enum class Ps2Emulator(val label: String) {
    LRPS2("LRPS2 integrado"),
    NETHERSX2("NetherSX2"),
    ARMSX2("ARMSX2 externo"),
    ARMSX2_LIBRETRO("ARMSX2 Libretro (experimental)");

    fun resolve(runtime: ResolvedSystemRuntime): ResolvedSystemRuntime? = when (this) {
        LRPS2 -> runtime
        NETHERSX2 -> runtime.withAndroidAlternative()
        ARMSX2 -> runtime.withAndroidAlternative("armsx2")
        ARMSX2_LIBRETRO -> runtime.withAndroidAlternative("armsx2_libretro")
    }

    companion object {
        fun fromPreference(value: String?, legacyExternal: Boolean, supportsArmsx2: Boolean): Ps2Emulator =
            if (value == null) {
                when {
                    legacyExternal -> NETHERSX2
                    supportsArmsx2 -> ARMSX2_LIBRETRO
                    else -> LRPS2
                }
            } else {
                entries.firstOrNull { it.name == value }
                    ?: throw IllegalStateException("Emulador PS2 desconocido: $value")
            }
    }
}

data class ResolvedSystemRuntime(
    val canonicalId: String,
    val spec: SystemRuntimeSpec
) {
    fun withAndroidAlternative(): ResolvedSystemRuntime? {
        val alternative = spec.androidAlternative ?: return null
        val resolved = copy(spec = spec.copy(android = alternative))
        return resolved.takeIf { it.isExternalOnAndroid }
    }

    fun withAndroidAlternative(id: String): ResolvedSystemRuntime? {
        val alternative = spec.androidAlternatives[id] ?: return null
        return copy(spec = spec.copy(android = alternative)).takeIf { it.isSupportedOnAndroid }
    }

    val name: String
        get() = spec.name

    val storageFolder: String
        get() = spec.storageFolder.ifBlank { canonicalId }

    val engineType: AndroidEngineType
        get() = when (spec.android.engine.lowercase()) {
            "libretro" -> AndroidEngineType.LIBRETRO
            "standalone_intent" -> AndroidEngineType.STANDALONE_INTENT
            else -> AndroidEngineType.UNSUPPORTED
        }

    val isIntegratedOnAndroid: Boolean
        get() = engineType == AndroidEngineType.LIBRETRO &&
            spec.android.packagedInApk &&
            spec.android.coreLibrary.isNotBlank()

    val isExternalOnAndroid: Boolean
        get() = engineType == AndroidEngineType.STANDALONE_INTENT &&
            spec.android.packageNames.isNotEmpty()

    val isSupportedOnAndroid: Boolean
        get() = isIntegratedOnAndroid || isExternalOnAndroid

    val normalizedExtensions: List<String> = spec.extensions.map { normalizeExt(it) }
    val normalizedArchiveExtensions: List<String> = spec.archiveExtensions.map { normalizeExt(it) }

    val runtimeBadgeLabel: String
        get() = when (engineType) {
            AndroidEngineType.LIBRETRO -> "Libretro · ${spec.android.core}"
            AndroidEngineType.STANDALONE_INTENT -> "Externo · ${spec.android.appName.ifBlank { "App dedicada" }}"
            AndroidEngineType.UNSUPPORTED -> "Solo PC"
        }

    fun isArchiveFile(filename: String): Boolean {
        val ext = extractExtension(filename)
        return ext.isNotEmpty() && ext in normalizedArchiveExtensions
    }

    fun shouldExtractArchive(filename: String): Boolean {
        return spec.extractArchives && isArchiveFile(filename)
    }

    fun isSupportedRomExtension(filename: String): Boolean {
        val ext = extractExtension(filename)
        return ext.isNotEmpty() && ext in normalizedExtensions
    }

    fun isRecognizedFile(filename: String): Boolean {
        return isSupportedRomExtension(filename) || isArchiveFile(filename)
    }

    fun extensionPriority(filename: String): Int {
        val ext = extractExtension(filename)
        val idx = normalizedExtensions.indexOf(ext)
        return if (idx >= 0) idx else Int.MAX_VALUE
    }

    companion object {
        fun normalizeExt(ext: String): String {
            val cleaned = ext.trim().lowercase()
            return if (cleaned.isEmpty() || cleaned.startsWith(".")) cleaned else ".$cleaned"
        }

        fun extractExtension(filename: String): String {
            val base = filename.substringAfterLast('/').substringAfterLast('\\')
            val dot = base.lastIndexOf('.')
            if (dot <= 0 || dot == base.lastIndex) return ""
            return base.substring(dot).lowercase()
        }
    }
}
