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
