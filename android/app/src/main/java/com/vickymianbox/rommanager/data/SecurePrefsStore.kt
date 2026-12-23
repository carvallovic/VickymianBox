package com.vickymianbox.rommanager.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.vickymianbox.rommanager.emulator.ControllerMappingConfig
import com.vickymianbox.rommanager.emulator.PlayerVideoSettings
import com.vickymianbox.rommanager.emulator.Ps2Emulator
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecurePrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("vickymianbox_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + encrypted.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(encrypted, 0, packed, 1 + iv.size, encrypted.size)
        return Base64.getEncoder().encodeToString(packed)
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val packed = Base64.getDecoder().decode(encoded)
            val ivLen = packed[0].toInt() and 0xff
            val iv = packed.copyOfRange(1, 1 + ivLen)
            val ciphertext = packed.copyOfRange(1 + ivLen, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun getTheGamesDbApiKey(): String {
        val raw = prefs.getString(KEY_TGDB, null) ?: return ""
        return decrypt(raw) ?: ""
    }

    fun saveTheGamesDbApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_TGDB).apply()
        } else {
            prefs.edit().putString(KEY_TGDB, encrypt(cleaned)).apply()
        }
    }

    fun getArchiveCredentials(): ArchiveCredentials? {
        val raw = prefs.getString(KEY_ARCHIVE, null) ?: return null
        val plain = decrypt(raw) ?: return null
        return runCatching { json.decodeFromString<ArchiveCredentials>(plain) }.getOrNull()
    }

    fun saveArchiveCredentials(credentials: ArchiveCredentials?) {
        if (credentials == null) {
            prefs.edit().remove(KEY_ARCHIVE).apply()
        } else {
            prefs.edit().putString(KEY_ARCHIVE, encrypt(json.encodeToString(credentials))).apply()
        }
    }

    fun getScreenScraperCredentials(): ScreenScraperCredentials? {
        val raw = prefs.getString(KEY_SCREENSCRAPER, null) ?: return null
        val plain = decrypt(raw) ?: return null
        return runCatching { json.decodeFromString<ScreenScraperCredentials>(plain) }.getOrNull()
    }

    fun saveScreenScraperCredentials(credentials: ScreenScraperCredentials?) {
        if (credentials == null) {
            prefs.edit().remove(KEY_SCREENSCRAPER).apply()
        } else {
            prefs.edit().putString(KEY_SCREENSCRAPER, encrypt(json.encodeToString(credentials))).apply()
        }
    }

    fun getFavorites(): Set<String> {
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return emptySet()
        return runCatching { json.decodeFromString<Set<String>>(raw) }.getOrDefault(emptySet())
    }

    fun saveFavorites(favorites: Set<String>) {
        prefs.edit().putString(KEY_FAVORITES, json.encodeToString(favorites)).apply()
    }

    fun getDownloadTreeUri(): String? = prefs.getString(KEY_DOWNLOAD_TREE_URI, null)

    fun saveDownloadTreeUri(uri: String?) {
        if (uri.isNullOrBlank()) {
            prefs.edit().remove(KEY_DOWNLOAD_TREE_URI).apply()
        } else {
            prefs.edit().putString(KEY_DOWNLOAD_TREE_URI, uri).apply()
        }
    }

    fun getLocalRomsTreeUri(): String? = prefs.getString(KEY_LOCAL_ROMS_TREE_URI, null)

    fun saveLocalRomsTreeUri(uri: String?) {
        if (uri.isNullOrBlank()) {
            prefs.edit().remove(KEY_LOCAL_ROMS_TREE_URI).apply()
        } else {
            prefs.edit().putString(KEY_LOCAL_ROMS_TREE_URI, uri).apply()
        }
    }

    fun getDownloadQueue(): List<DownloadRecord> {
        val raw = prefs.getString(KEY_DOWNLOADS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DownloadRecord>>(raw) }.getOrDefault(emptyList())
    }

    fun saveDownloadQueue(records: List<DownloadRecord>) {
        prefs.edit().putString(KEY_DOWNLOADS, json.encodeToString(records)).apply()
    }

    fun isAnalyticsEnabled(): Boolean = prefs.getBoolean(KEY_ANALYTICS_ENABLED, true)

    fun saveAnalyticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ANALYTICS_ENABLED, enabled).apply()
    }

    fun isShowExternalEmulatorsEnabled(): Boolean = prefs.getBoolean(KEY_SHOW_EXTERNAL_EMULATORS, false)

    fun saveShowExternalEmulatorsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_EXTERNAL_EMULATORS, enabled).apply()
    }

    fun getPs2Emulator(): Ps2Emulator = Ps2Emulator.fromPreference(
        prefs.getString(KEY_PS2_EMULATOR, null),
        prefs.getBoolean(KEY_PS2_EXTERNAL_EMULATOR, false),
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
    )

    fun savePs2Emulator(emulator: Ps2Emulator) {
        prefs.edit().putString(KEY_PS2_EMULATOR, emulator.name).apply()
    }

    fun getControllerMappingConfig(): ControllerMappingConfig {
        val raw = prefs.getString(KEY_CONTROLLER_MAPPING, null) ?: return ControllerMappingConfig()
        return runCatching { json.decodeFromString<ControllerMappingConfig>(raw) }
            .getOrDefault(ControllerMappingConfig())
    }

    fun saveControllerMappingConfig(config: ControllerMappingConfig) {
        prefs.edit().putString(KEY_CONTROLLER_MAPPING, json.encodeToString(config)).apply()
    }

    fun getPlayerVideoSettings(): PlayerVideoSettings {
        val raw = prefs.getString(KEY_PLAYER_VIDEO_SETTINGS, null) ?: return PlayerVideoSettings()
        return runCatching { json.decodeFromString<PlayerVideoSettings>(raw) }
            .getOrDefault(PlayerVideoSettings())
    }

    fun savePlayerVideoSettings(settings: PlayerVideoSettings) {
        prefs.edit().putString(KEY_PLAYER_VIDEO_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun getSwitchAutoConfigTreeUri(): String? = prefs.getString(KEY_SWITCH_AUTO_CONFIG_URI, null)

    fun saveSwitchAutoConfigTreeUri(uri: String?) {
        if (uri.isNullOrBlank()) {
            prefs.edit().remove(KEY_SWITCH_AUTO_CONFIG_URI).apply()
        } else {
            prefs.edit().putString(KEY_SWITCH_AUTO_CONFIG_URI, uri).apply()
        }
    }

    fun getSwitchAutoConfiguredPackage(): String? = prefs.getString(KEY_SWITCH_AUTO_CONFIG_PKG, null)

    fun saveSwitchAutoConfiguredPackage(packageName: String?) {
        if (packageName.isNullOrBlank()) {
            prefs.edit().remove(KEY_SWITCH_AUTO_CONFIG_PKG).remove(KEY_SWITCH_AUTO_CONFIG_VER).apply()
        } else {
            prefs.edit().putString(KEY_SWITCH_AUTO_CONFIG_PKG, packageName).apply()
        }
    }

    fun getSwitchAutoConfiguredVersion(): Int = prefs.getInt(KEY_SWITCH_AUTO_CONFIG_VER, 0)

    fun saveSwitchAutoConfiguredVersion(version: Int) {
        prefs.edit().putInt(KEY_SWITCH_AUTO_CONFIG_VER, version).apply()
    }

    fun getWiiUAutoConfigTreeUri(): String? = prefs.getString(KEY_WIIU_AUTO_CONFIG_URI, null)

    fun saveWiiUAutoConfigTreeUri(uri: String?) {
        if (uri.isNullOrBlank()) {
            prefs.edit().remove(KEY_WIIU_AUTO_CONFIG_URI).apply()
        } else {
            prefs.edit().putString(KEY_WIIU_AUTO_CONFIG_URI, uri).apply()
        }
    }

    fun getWiiUAutoConfiguredPackage(): String? = prefs.getString(KEY_WIIU_AUTO_CONFIG_PKG, null)

    fun saveWiiUAutoConfiguredPackage(packageName: String?) {
        if (packageName.isNullOrBlank()) {
            prefs.edit().remove(KEY_WIIU_AUTO_CONFIG_PKG).remove(KEY_WIIU_AUTO_CONFIG_VER).apply()
        } else {
            prefs.edit().putString(KEY_WIIU_AUTO_CONFIG_PKG, packageName).apply()
        }
    }

    fun getWiiUAutoConfiguredVersion(): Int = prefs.getInt(KEY_WIIU_AUTO_CONFIG_VER, 0)

    fun saveWiiUAutoConfiguredVersion(version: Int) {
        prefs.edit().putInt(KEY_WIIU_AUTO_CONFIG_VER, version).apply()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "vickymianbox_master_aes_key"
        private const val KEY_TGDB = "enc_tgdb_key"
        private const val KEY_ARCHIVE = "enc_archive_creds"
        private const val KEY_SCREENSCRAPER = "enc_screenscraper_creds"
        private const val KEY_FAVORITES = "favorites_json"
        private const val KEY_DOWNLOAD_TREE_URI = "download_tree_uri"
        private const val KEY_LOCAL_ROMS_TREE_URI = "local_roms_tree_uri"
        private const val KEY_DOWNLOADS = "downloads_queue_json"
        private const val KEY_ANALYTICS_ENABLED = "analytics_enabled"
        private const val KEY_SHOW_EXTERNAL_EMULATORS = "show_external_emulators"
        private const val KEY_PS2_EXTERNAL_EMULATOR = "ps2_external_emulator"
        private const val KEY_PS2_EMULATOR = "ps2_emulator"
        private const val KEY_CONTROLLER_MAPPING = "controller_mapping_json"
        private const val KEY_PLAYER_VIDEO_SETTINGS = "player_video_settings_json"
        private const val KEY_SWITCH_AUTO_CONFIG_URI = "switch_auto_config_uri"
        private const val KEY_SWITCH_AUTO_CONFIG_PKG = "switch_auto_config_pkg"
        private const val KEY_SWITCH_AUTO_CONFIG_VER = "switch_auto_config_ver"
        private const val KEY_WIIU_AUTO_CONFIG_URI = "wiiu_auto_config_uri"
        private const val KEY_WIIU_AUTO_CONFIG_PKG = "wiiu_auto_config_pkg"
        private const val KEY_WIIU_AUTO_CONFIG_VER = "wiiu_auto_config_ver"
    }
}
