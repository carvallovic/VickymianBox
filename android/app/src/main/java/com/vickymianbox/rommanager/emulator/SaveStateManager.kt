package com.vickymianbox.rommanager.emulator

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SaveStateSlotInfo(
    val slot: Int,
    val stateFile: File,
    val thumbnailFile: File,
    val exists: Boolean,
    val sizeBytes: Long,
    val updatedAtMs: Long
)

/**
 * Gestiona partidas nativas (.srm), save states con miniatura y logs por sesión
 * siguiendo el esquema modular compatible entre PC y Android:
 * - saves/<consola>/<rom>.srm
 * - states/<consola>/<rom>.slot<N>.state + .png
 * - logs/session-<consola>-<fecha>.log
 */
class SaveStateManager(
    val savesDir: File,
    val statesDir: File,
    val logsDir: File,
    romFilename: String
) {
    val romBaseKey: String = sanitizeRomKey(romFilename)

    init {
        savesDir.mkdirs()
        statesDir.mkdirs()
        logsDir.mkdirs()
    }

    fun srmFile(): File = File(savesDir, "$romBaseKey.srm")

    fun stateFile(slot: Int): File = File(statesDir, "$romBaseKey.slot$slot.state")

    fun thumbnailFile(slot: Int): File = File(statesDir, "$romBaseKey.slot$slot.png")

    fun readSrmBytes(): ByteArray? {
        val file = srmFile()
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun writeSrmBytes(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        return writeAtomic(srmFile(), bytes)
    }

    fun writeStateSlot(slot: Int, stateBytes: ByteArray, thumbnailPng: ByteArray? = null): SaveStateSlotInfo {
        require(slot in 1..MAX_SLOTS) { "Slot inválido: $slot" }
        require(stateBytes.isNotEmpty()) { "El estado serializado está vacío." }
        val state = stateFile(slot)
        val thumb = thumbnailFile(slot)
        if (!writeAtomic(state, stateBytes)) {
            throw IllegalStateException("No se pudo guardar el estado en ${state.name}.")
        }
        if (thumbnailPng != null && thumbnailPng.isNotEmpty()) {
            writeAtomic(thumb, thumbnailPng)
        }
        return getSlotInfo(slot)
    }

    fun readStateSlot(slot: Int): ByteArray? {
        require(slot in 1..MAX_SLOTS) { "Slot inválido: $slot" }
        val file = stateFile(slot)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun getSlotInfo(slot: Int): SaveStateSlotInfo {
        val state = stateFile(slot)
        val thumb = thumbnailFile(slot)
        val exists = state.exists() && state.isFile && state.length() > 0L
        return SaveStateSlotInfo(
            slot = slot,
            stateFile = state,
            thumbnailFile = thumb,
            exists = exists,
            sizeBytes = if (exists) state.length() else 0L,
            updatedAtMs = if (exists) state.lastModified() else 0L
        )
    }

    fun listSlots(): List<SaveStateSlotInfo> = (1..MAX_SLOTS).map { getSlotInfo(it) }

    fun createSessionLogFile(consoleId: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safeConsole = VickymianStorageLayout.sanitizeSegment(consoleId)
        return File(logsDir, "session-$safeConsole-$stamp.log")
    }

    private fun writeAtomic(target: File, data: ByteArray): Boolean {
        return runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        const val MAX_SLOTS = 4

        fun sanitizeRomKey(romFilename: String): String {
            val base = romFilename.substringAfterLast('/').substringAfterLast('\\')
            val dot = base.lastIndexOf('.')
            val stem = if (dot > 0) base.substring(0, dot) else base
            val cleaned = stem.replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), "_").trim().trim('.')
            return cleaned.ifEmpty { "rom" }
        }
    }
}
