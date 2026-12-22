package com.vickymianbox.rommanager.emulator

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Extrae recursos de sistema open-source empaquetados en assets (por ejemplo, la carpeta
 * oficial `dolphin-emu/Sys` para el core Libretro de GameCube) dentro del directorio de sistema
 * del core antes de iniciar la emulación.
 */
object CoreSystemAssetsExtractor {
    const val DOLPHIN_ASSET_NAME = "dolphin-sys.zip"
    private const val DOLPHIN_MARKER_RELATIVE = "dolphin-emu/Sys/codehandler.bin"
    private val CITRA_SYSDATA_FILES = listOf("aes_keys.txt", "boot9.bin", "otp.bin", "shared_font.bin", "seeddb.bin")
    private const val CITRA_NAND_FONT_SRC = "shared_font_00014002.app.romfs"
    private val CITRA_NAND_FONT_TARGETS = listOf(
        "Citra/nand/00000000000000000000000000000000/title/0004009b/00014002/content/00000000.app.romfs",
        "Citra/nand/00000000000000000000000000000000/title/0004009b/20014002/content/00000000.app.romfs"
    )
    private val FLYCAST_BIOS_FILES = listOf("dc_boot.bin", "dc_flash.bin", "naomi.zip", "awbios.zip")

    /**
     * Flycast busca las BIOS de Dreamcast/NAOMI dentro de `<systemDir>/dc/`.
     * Sincroniza automáticamente los archivos de `bios/<consola>/` hacia `<systemDir>/dc/`.
     */
    fun syncFlycastBios(biosDir: File): Int {
        if (!biosDir.exists() || !biosDir.isDirectory) return 0
        val dcDir = File(biosDir, "dc").apply { mkdirs() }
        var copied = 0
        for (name in FLYCAST_BIOS_FILES) {
            val src = File(biosDir, name)
            if (!src.exists() || !src.isFile || src.length() <= 0L) continue
            val dst = File(dcDir, name)
            if (!dst.exists() || dst.length() != src.length() || dst.lastModified() < src.lastModified()) {
                src.copyTo(dst, overwrite = true)
                copied++
            }
        }
        return copied
    }

    /**
     * Citra Libretro (con `citra_use_libretro_save_path = LibRetro Default`) lee sus claves
     * desde `<savesDir>/Citra/sysdata/` y la fuente oficial del sistema desde
     * `<savesDir>/Citra/nand/.../0004009b/00014002/content/00000000.app.romfs` (si falta el
     * archivo NAND, Citra usa su fuente HLE open-source sin tildes ni ñ).
     * También sincroniza la variante New 3DS (`20014002`) y una copia de respaldo bajo `<biosDir>/Citra/`.
     */
    fun syncCitraSysData(biosDir: File, savesDir: File): Int {
        if (!biosDir.exists() || !biosDir.isDirectory) return 0
        val targetRoots = listOf(savesDir, biosDir).distinctBy { it.absolutePath }
        var copied = 0
        for (root in targetRoots) {
            val sysDataDir = File(root, "Citra/sysdata").apply { mkdirs() }
            for (name in CITRA_SYSDATA_FILES) {
                val src = File(biosDir, name)
                if (!src.exists() || !src.isFile || src.length() <= 0L) continue
                val dst = File(sysDataDir, name)
                if (!dst.exists() || dst.length() != src.length() || dst.lastModified() < src.lastModified()) {
                    src.copyTo(dst, overwrite = true)
                    copied++
                }
            }
            val nandFontSrc = File(biosDir, CITRA_NAND_FONT_SRC)
            if (nandFontSrc.exists() && nandFontSrc.isFile && nandFontSrc.length() > 0L) {
                for (rel in CITRA_NAND_FONT_TARGETS) {
                    val nandFontDst = File(root, rel)
                    nandFontDst.parentFile?.mkdirs()
                    if (!nandFontDst.exists() ||
                        nandFontDst.length() != nandFontSrc.length() ||
                        nandFontDst.lastModified() < nandFontSrc.lastModified()
                    ) {
                        nandFontSrc.copyTo(nandFontDst, overwrite = true)
                        copied++
                    }
                }
            }
        }
        return copied
    }

    fun ensureCoreSystemAssets(context: Context, coreLibrary: String, systemDir: File): Boolean {
        if (!coreLibrary.contains("dolphin", ignoreCase = true)) {
            return false
        }
        val marker = File(systemDir, DOLPHIN_MARKER_RELATIVE)
        if (marker.exists() && marker.length() > 0L) {
            return false
        }
        val assetStream = runCatching { context.assets.open(DOLPHIN_ASSET_NAME) }.getOrNull()
            ?: return false
        assetStream.use { stream ->
            extractZipSafely(stream, systemDir)
        }
        return true
    }

    internal fun extractZipSafely(inputStream: InputStream, destDir: File) {
        destDir.mkdirs()
        val canonicalRoot = destDir.canonicalPath
        val prefix = if (canonicalRoot.endsWith(File.separator)) canonicalRoot else "$canonicalRoot${File.separator}"
        val buffer = ByteArray(32 * 1024)

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val safeName = entry.name.replace('\\', '/').trimStart('/')
                if (safeName.isNotBlank() && !safeName.contains("..")) {
                    val outFile = File(destDir, safeName)
                    val canonicalOut = outFile.canonicalPath
                    if (canonicalOut == canonicalRoot || canonicalOut.startsWith(prefix)) {
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                                while (true) {
                                    val read = zis.read(buffer)
                                    if (read <= 0) break
                                    bos.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
