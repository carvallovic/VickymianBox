package com.vickymianbox.rommanager.ui

import java.util.Locale

fun formatBytesEs(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex += 1
    }
    return if (unitIndex == 0) {
        "${value.toLong()} B"
    } else {
        String.format(Locale("es"), "%.1f %s", value, units[unitIndex])
    }
}

fun formatDurationEs(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(1L)
    if (seconds < 60L) return "$seconds s"
    val minutes = seconds / 60L
    val remSec = seconds % 60L
    if (minutes < 60L) {
        return if (remSec > 0L) "$minutes min $remSec s" else "$minutes min"
    }
    val hours = minutes / 60L
    val remMin = minutes % 60L
    if (hours < 24L) {
        return if (remMin > 0L) "$hours h $remMin min" else "$hours h"
    }
    val days = hours / 24L
    val remHours = hours % 24L
    return if (remHours > 0L) "$days d $remHours h" else "$days d"
}

fun formatPlayersEs(players: String): String {
    val trimmed = players.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed == "1") "1 jugador" else "$trimmed jugadores"
}

fun consoleIconAssetUri(consoleId: String): String {
    val aliases = mapOf("gameboy" to "gb", "genesis" to "megadrive", "ps1" to "psx")
    val resolved = aliases[consoleId.lowercase()] ?: consoleId.lowercase()
    return "file:///android_asset/consolas/$resolved.webp"
}
