package com.vickymianbox.rommanager.emulator

import kotlinx.serialization.Serializable

@Serializable
data class PlayerVideoSettings(
    val fpsMonitorEnabled: Boolean = false,
    val resolutionByConsole: Map<String, String> = emptyMap(),
    val aspectRatioByConsole: Map<String, String> = emptyMap(),
    val ndsScreenLayout: String = "TOP_BOTTOM",
    val citraScreenLayout: String = "TOP_BOTTOM"
) {
    fun resolutionPresetIdFor(consoleId: String): String? {
        val key = consoleId.trim().lowercase()
        return resolutionByConsole[key]
    }

    fun withFpsMonitor(enabled: Boolean): PlayerVideoSettings {
        return copy(fpsMonitorEnabled = enabled)
    }

    fun withConsoleResolution(consoleId: String, presetId: String): PlayerVideoSettings {
        val key = consoleId.trim().lowercase()
        if (key.isBlank()) return this
        val next = resolutionByConsole.toMutableMap()
        next[key] = presetId
        return copy(resolutionByConsole = next)
    }

    fun aspectRatioFor(consoleId: String): AspectRatioOption {
        val key = consoleId.trim().lowercase()
        return AspectRatioOption.fromId(aspectRatioByConsole[key])
    }

    fun withConsoleAspectRatio(consoleId: String, option: AspectRatioOption): PlayerVideoSettings {
        val key = consoleId.trim().lowercase()
        if (key.isBlank()) return this
        val next = aspectRatioByConsole.toMutableMap()
        next[key] = option.id
        return copy(aspectRatioByConsole = next)
    }
}

enum class AspectRatioOption(val id: String, val label: String, val nativeRatio: Float) {
    ORIGINAL("original", "Original", 0f),
    FOUR_THREE("4:3", "4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", "16:9", 16f / 9f),
    FULLSCREEN("fullscreen", "Pantalla", -1f);

    companion object {
        fun fromId(id: String?): AspectRatioOption =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

data class ResolutionPreset(
    val id: String,
    val label: String,
    val detail: String,
    val variables: List<Pair<String, String>>
)

data class CoreResolutionProfile(
    val coreKey: String,
    val displayName: String,
    val requiresRestart: Boolean,
    val defaultPresetId: String,
    val presets: List<ResolutionPreset>
) {
    fun resolvePreset(presetId: String?): ResolutionPreset {
        if (!presetId.isNullOrBlank()) {
            presets.firstOrNull { it.id.equals(presetId, ignoreCase = true) }?.let { return it }
        }
        return presets.firstOrNull { it.id == defaultPresetId } ?: presets.first()
    }
}

/**
 * Perfiles verificados de resolución interna para todos los cores Libretro de PSX en adelante
 * (PS1, N64, Saturn, Dreamcast/NAOMI, PSP, 3DS, PS2, GameCube y Wii).
 *
 * Todas las claves y valores fueron validados contra los binarios `.so` empaquetados en el APK.
 */
object CoreResolutionRegistry {

    fun supportsAspectRatio(coreLibrary: String): Boolean {
        val core = coreLibrary.lowercase()
        return !core.contains("melonds") && !core.contains("citra") && profileForCore(core) != null
    }

    private val PSX_PROFILE = CoreResolutionProfile(
        coreKey = "pcsx_rearmed",
        displayName = "PlayStation (PS1)",
        requiresRestart = false,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "Nativa (240p)",
                variables = listOf(
                    "pcsx_rearmed_neon_enhancement_enable" to "disabled",
                    "pcsx_rearmed_neon_enhancement_no_main" to "disabled"
                )
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x",
                detail = "Mejorada NEON (2x)",
                variables = listOf(
                    "pcsx_rearmed_neon_enhancement_enable" to "enabled",
                    "pcsx_rearmed_neon_enhancement_no_main" to "disabled"
                )
            )
        )
    )

    private val N64_PROFILE = CoreResolutionProfile(
        coreKey = "mupen64plus_next_gles3",
        displayName = "Nintendo 64",
        requiresRestart = true,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "640×480 (Nativa)",
                variables = listOf(
                    "mupen64plus-43screensize" to "640x480",
                    "mupen64plus-169screensize" to "640x360"
                )
            ),
            ResolutionPreset(
                id = "720p",
                label = "720p",
                detail = "960×720 (HD)",
                variables = listOf(
                    "mupen64plus-43screensize" to "960x720",
                    "mupen64plus-169screensize" to "1280x720"
                )
            ),
            ResolutionPreset(
                id = "960p",
                label = "960p",
                detail = "1280×960 (2x)",
                variables = listOf(
                    "mupen64plus-43screensize" to "1280x960",
                    "mupen64plus-169screensize" to "1366x768"
                )
            ),
            ResolutionPreset(
                id = "1080p",
                label = "1080p",
                detail = "1440×1080 (Full HD)",
                variables = listOf(
                    "mupen64plus-43screensize" to "1440x1080",
                    "mupen64plus-169screensize" to "1920x1080"
                )
            ),
            ResolutionPreset(
                id = "1200p",
                label = "1200p",
                detail = "1600×1200 (UXGA)",
                variables = listOf(
                    "mupen64plus-43screensize" to "1600x1200",
                    "mupen64plus-169screensize" to "1920x1080"
                )
            ),
            ResolutionPreset(
                id = "2k",
                label = "2K",
                detail = "1920×1440 / 2560×1440 (2K)",
                variables = listOf(
                    "mupen64plus-43screensize" to "1920x1440",
                    "mupen64plus-169screensize" to "2560x1440"
                )
            )
        )
    )

    private val SATURN_PROFILE = CoreResolutionProfile(
        coreKey = "yabasanshiro",
        displayName = "Sega Saturn",
        requiresRestart = true,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "Original",
                variables = listOf("yabasanshiro_resolution_mode" to "original")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x",
                detail = "2x Nativa",
                variables = listOf("yabasanshiro_resolution_mode" to "2x")
            ),
            ResolutionPreset(
                id = "720p",
                label = "720p",
                detail = "HD 720p",
                variables = listOf("yabasanshiro_resolution_mode" to "720p")
            ),
            ResolutionPreset(
                id = "1080p",
                label = "1080p",
                detail = "Full HD 1080p",
                variables = listOf("yabasanshiro_resolution_mode" to "1080p")
            ),
            ResolutionPreset(
                id = "2k",
                label = "4x · 2K",
                detail = "4x (~2K)",
                variables = listOf("yabasanshiro_resolution_mode" to "4x")
            )
        )
    )

    private val FLYCAST_PROFILE = CoreResolutionProfile(
        coreKey = "flycast",
        displayName = "Dreamcast / NAOMI",
        requiresRestart = false,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "640×480 (Nativa)",
                variables = listOf("reicast_internal_resolution" to "640x480")
            ),
            ResolutionPreset(
                id = "720p",
                label = "720p",
                detail = "960×720 (HD)",
                variables = listOf("reicast_internal_resolution" to "960x720")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x",
                detail = "1280×960 (2x)",
                variables = listOf("reicast_internal_resolution" to "1280x960")
            ),
            ResolutionPreset(
                id = "1080p",
                label = "1080p",
                detail = "1440×1080 (Full HD)",
                variables = listOf("reicast_internal_resolution" to "1440x1080")
            ),
            ResolutionPreset(
                id = "3x",
                label = "3x · 2K",
                detail = "1920×1440 (2K)",
                variables = listOf("reicast_internal_resolution" to "1920x1440")
            ),
            ResolutionPreset(
                id = "4x",
                label = "4x · 2K+",
                detail = "2560×1920 (2K+)",
                variables = listOf("reicast_internal_resolution" to "2560x1920")
            )
        )
    )

    private val PPSSPP_PROFILE = CoreResolutionProfile(
        coreKey = "ppsspp",
        displayName = "PlayStation Portable",
        requiresRestart = false,
        defaultPresetId = "2x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "480×272 (Nativa)",
                variables = listOf("ppsspp_internal_resolution" to "480x272")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x",
                detail = "960×544 (2x)",
                variables = listOf("ppsspp_internal_resolution" to "960x544")
            ),
            ResolutionPreset(
                id = "3x",
                label = "3x",
                detail = "1440×816 (720p+)",
                variables = listOf("ppsspp_internal_resolution" to "1440x816")
            ),
            ResolutionPreset(
                id = "4x",
                label = "4x · 1080p",
                detail = "1920×1088 (1080p)",
                variables = listOf("ppsspp_internal_resolution" to "1920x1088")
            ),
            ResolutionPreset(
                id = "5x",
                label = "5x",
                detail = "2400×1360 (1360p)",
                variables = listOf("ppsspp_internal_resolution" to "2400x1360")
            ),
            ResolutionPreset(
                id = "6x",
                label = "6x · 2K",
                detail = "2880×1632 (2K+)",
                variables = listOf("ppsspp_internal_resolution" to "2880x1632")
            )
        )
    )

    private val CITRA_PROFILE = CoreResolutionProfile(
        coreKey = "citra",
        displayName = "Nintendo 3DS",
        requiresRestart = false,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "Nativa (240p)",
                variables = listOf("citra_resolution_factor" to "1x (Native)")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x",
                detail = "2x (480p)",
                variables = listOf("citra_resolution_factor" to "2x")
            ),
            ResolutionPreset(
                id = "3x",
                label = "3x · 720p",
                detail = "3x (720p)",
                variables = listOf("citra_resolution_factor" to "3x")
            ),
            ResolutionPreset(
                id = "4x",
                label = "4x",
                detail = "4x (960p)",
                variables = listOf("citra_resolution_factor" to "4x")
            ),
            ResolutionPreset(
                id = "5x",
                label = "5x · 1080p",
                detail = "5x (1200p)",
                variables = listOf("citra_resolution_factor" to "5x")
            ),
            ResolutionPreset(
                id = "6x",
                label = "6x · 2K",
                detail = "6x (1440p · 2K)",
                variables = listOf("citra_resolution_factor" to "6x")
            )
        )
    )

    private val ARMSX2_PROFILE = CoreResolutionProfile(
        coreKey = "armsx2",
        displayName = "PlayStation 2 (ARMSX2)",
        requiresRestart = true,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset("1x", "1x", "Nativa (480p)", listOf("armsx2_upscale" to "1x")),
            ResolutionPreset("2x", "2x · 720p", "2x (720p)", listOf("armsx2_upscale" to "2x")),
            ResolutionPreset("3x", "3x · 1080p", "3x (1080p)", listOf("armsx2_upscale" to "3x")),
            ResolutionPreset("4x", "4x · 2K", "4x (1440p · 2K)", listOf("armsx2_upscale" to "4x"))
        )
    )

    private val PCSX2_PROFILE = CoreResolutionProfile(
        coreKey = "pcsx2",
        displayName = "PlayStation 2",
        requiresRestart = true,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "Nativa (480p)",
                variables = listOf("pcsx2_upscale_multiplier" to "1x (Native)")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x · 720p",
                detail = "2x (720p)",
                variables = listOf("pcsx2_upscale_multiplier" to "2x")
            ),
            ResolutionPreset(
                id = "3x",
                label = "3x · 1080p",
                detail = "3x (1080p)",
                variables = listOf("pcsx2_upscale_multiplier" to "3x")
            ),
            ResolutionPreset(
                id = "4x",
                label = "4x · 2K",
                detail = "4x (1440p · 2K)",
                variables = listOf("pcsx2_upscale_multiplier" to "4x")
            )
        )
    )

    private val PLAY_PS2_PROFILE = CoreResolutionProfile(
        coreKey = "play",
        displayName = "PlayStation 2 (Play!)",
        requiresRestart = true,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset("1x", "1x", "Nativa", listOf("play_res_multi" to "1x")),
            ResolutionPreset("2x", "2x · 720p", "2x (720p)", listOf("play_res_multi" to "2x")),
            ResolutionPreset("3x", "3x · 1080p", "3x (1080p)", listOf("play_res_multi" to "3x")),
            ResolutionPreset("4x", "4x · 2K", "4x (2K)", listOf("play_res_multi" to "4x"))
        )
    )

    private val DOLPHIN_PROFILE = CoreResolutionProfile(
        coreKey = "dolphin",
        displayName = "GameCube / Wii",
        requiresRestart = false,
        defaultPresetId = "1x",
        presets = listOf(
            ResolutionPreset(
                id = "1x",
                label = "1x",
                detail = "Nativa (640×528)",
                variables = listOf("dolphin_efb_scale" to "1")
            ),
            ResolutionPreset(
                id = "2x",
                label = "2x · 720p",
                detail = "2x (1280×1056 · 720p)",
                variables = listOf("dolphin_efb_scale" to "2")
            ),
            ResolutionPreset(
                id = "3x",
                label = "3x · 1080p",
                detail = "3x (1920×1584 · 1080p)",
                variables = listOf("dolphin_efb_scale" to "3")
            ),
            ResolutionPreset(
                id = "4x",
                label = "4x · 2K",
                detail = "4x (2560×2112 · 2K)",
                variables = listOf("dolphin_efb_scale" to "4")
            ),
            ResolutionPreset(
                id = "5x",
                label = "5x · 2K+",
                detail = "5x (3200×2640 · 2K+)",
                variables = listOf("dolphin_efb_scale" to "5")
            )
        )
    )

    fun profileForCore(coreLibrary: String): CoreResolutionProfile? {
        val core = coreLibrary.lowercase()
        return when {
            core.contains("pcsx_rearmed") -> PSX_PROFILE
            core.contains("mupen64plus") -> N64_PROFILE
            core.contains("yabasanshiro") -> SATURN_PROFILE
            core.contains("flycast") -> FLYCAST_PROFILE
            core.contains("ppsspp") -> PPSSPP_PROFILE
            core.contains("citra") -> CITRA_PROFILE
            core.contains("armsx2") -> ARMSX2_PROFILE
            core.contains("pcsx2") -> PCSX2_PROFILE
            core.contains("play") -> PLAY_PS2_PROFILE
            core.contains("dolphin") -> DOLPHIN_PROFILE
            else -> null
        }
    }
}

/**
 * Medidor liviano de FPS por ventana deslizante (sin asignaciones por frame).
 * Devuelve el FPS actualizado cada `windowNs` (por defecto 400 ms), o `null` mientras acumula muestras.
 */
class FpsMeter(private val windowNs: Long = 400_000_000L) {
    private var windowStartNs: Long = 0L
    private var framesInWindow: Int = 0

    fun reset() {
        windowStartNs = 0L
        framesInWindow = 0
    }

    fun onFrame(nowNs: Long): Float? {
        if (windowStartNs == 0L) {
            windowStartNs = nowNs
            framesInWindow = 0
            return null
        }
        framesInWindow++
        val elapsedNs = nowNs - windowStartNs
        if (elapsedNs >= windowNs) {
            val fps = (framesInWindow.toDouble() * 1_000_000_000.0 / elapsedNs.toDouble()).toFloat()
            windowStartNs = nowNs
            framesInWindow = 0
            return fps
        }
        return null
    }
}
