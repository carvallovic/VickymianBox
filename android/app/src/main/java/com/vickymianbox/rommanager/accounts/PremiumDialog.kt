package com.vickymianbox.rommanager.accounts

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import kotlinx.serialization.json.Json

/** Lista compartida con Windows en config/trial-locked-consoles.json. */
fun loadTrialLockedConsoles(context: Context): Set<String> = Json.decodeFromString<List<String>>(
    context.assets.open("trial-locked-consoles.json").bufferedReader().use { it.readText() }
).toSet()

@Composable
fun PremiumDialog(consoleName: String?, onRegister: () -> Unit, onDismiss: () -> Unit) {
    val intro = if (consoleName == null) "Tu prueba gratuita incluye las consolas retro."
    else "$consoleName está bloqueada en la prueba gratuita."
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = NeonCyan) },
        title = {
            Text(
                "¡Hazte premium y desbloquea toda la diversión!",
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
        },
        text = {
            Text(
                "$intro Con una cuenta registrada se habilitan PS2, GameCube, Dreamcast y todas las consolas superiores.",
                textAlign = TextAlign.Center
            )
        },
        confirmButton = { Button(onClick = onRegister) { Text("Crear cuenta o iniciar sesión") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Seguir con la prueba", color = NeonCyan) } },
        containerColor = BgCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(24.dp)
    )
}
