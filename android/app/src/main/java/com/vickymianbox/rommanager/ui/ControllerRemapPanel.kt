package com.vickymianbox.rommanager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vickymianbox.rommanager.emulator.ConnectedGamepadInfo
import com.vickymianbox.rommanager.emulator.ConsoleRemapScope
import com.vickymianbox.rommanager.emulator.ControllerMappingConfig
import com.vickymianbox.rommanager.emulator.ControllerMappingHelper
import com.vickymianbox.rommanager.emulator.ControllerPreset
import com.vickymianbox.rommanager.emulator.RetroButton
import com.vickymianbox.rommanager.emulator.UNBOUND_KEYCODE
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgCardElevated
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonAmber
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary

@Composable
fun ControllerRemapOverlay(
    config: ControllerMappingConfig,
    connectedGamepads: List<ConnectedGamepadInfo>,
    scopes: List<ConsoleRemapScope>,
    selectedScopeId: String?,
    capturingButton: RetroButton?,
    statusMessage: String,
    onSelectScope: (String?) -> Unit,
    onStartCapture: (RetroButton) -> Unit,
    onCancelCapture: () -> Unit,
    onUnbindButton: (RetroButton) -> Unit,
    onApplyPreset: (ControllerPreset) -> Unit,
    onResetScope: () -> Unit,
    onClose: () -> Unit
) {
    val effectiveBindings = config.effectiveBindings(selectedScopeId)
    val buttons = ControllerMappingHelper.buttonsForScope(selectedScopeId)
    val hasScopeOverride = selectedScopeId != null && config.hasConsoleOverride(selectedScopeId)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.80f))
            .clickable(onClick = {
                if (capturingButton != null) onCancelCapture() else onClose()
            }),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 720.dp)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(24.dp),
            color = BgCard,
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "MANDOS FÍSICOS · POSICIÓN ORIGINAL",
                            color = NeonMagenta,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            "Remapeo de botones",
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = {
                        if (capturingButton != null) onCancelCapture()
                        onClose()
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = TextSecondary)
                    }
                }

                // Estado de mandos conectados
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (connectedGamepads.isNotEmpty()) Color(0xFF0E2522) else BgCardElevated,
                    border = BorderStroke(
                        1.dp,
                        if (connectedGamepads.isNotEmpty()) NeonEmerald.copy(alpha = 0.55f) else BorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Gamepad,
                            contentDescription = null,
                            tint = if (connectedGamepads.isNotEmpty()) NeonEmerald else NeonAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (connectedGamepads.isNotEmpty()) {
                                    "Mando conectado: ${connectedGamepads.joinToString(", ") { it.name }}"
                                } else {
                                    "Sin mando físico detectado"
                                },
                                color = if (connectedGamepads.isNotEmpty()) NeonEmerald else NeonAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Por defecto cada botón se asigna según su posición física en la consola original (no por la letra impresa). Toca cualquier fila para reasignarlo.",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Selector de perfil (Global o por consola)
                if (scopes.size > 1) {
                    Text("PERFIL A CONFIGURAR", color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(scopes) { scope ->
                            val selected = scope.id == selectedScopeId
                            val customized = scope.id != null && config.hasConsoleOverride(scope.id)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) NeonCyan.copy(alpha = 0.2f) else BgCardElevated,
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        selected -> NeonCyan
                                        customized -> NeonEmerald.copy(alpha = 0.65f)
                                        else -> BorderSubtle
                                    }
                                ),
                                modifier = Modifier.clickable {
                                    if (capturingButton != null) onCancelCapture()
                                    onSelectScope(scope.id)
                                }
                            ) {
                                Text(
                                    text = if (customized) "${scope.label} •" else scope.label,
                                    color = when {
                                        selected -> NeonCyan
                                        customized -> NeonEmerald
                                        else -> TextPrimary
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = if (selected || customized) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Ajustes rápidos (presets + restablecer)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (capturingButton != null) onCancelCapture()
                            onApplyPreset(ControllerPreset.POSITIONAL_STANDARD)
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                    ) {
                        Text("Posicional (Xbox/PS)", color = NeonCyan, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            if (capturingButton != null) onCancelCapture()
                            onApplyPreset(ControllerPreset.NINTENDO_SWAPPED)
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text("Invertir A↔B / X↔Y", color = TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (selectedScopeId != null) {
                    Text(
                        text = if (hasScopeOverride) {
                            "Esta consola tiene un remapeo personalizado. Pulsa Restablecer para volver a heredar el perfil Global."
                        } else {
                            "Heredando el perfil Global. Al cambiar cualquier botón se creará un ajuste propio para esta consola."
                        },
                        color = if (hasScopeOverride) NeonEmerald else TextSecondary,
                        fontSize = 11.sp
                    )
                }

                if (statusMessage.isNotBlank()) {
                    Text(statusMessage, color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                // Banner activo de captura de botón físico
                if (capturingButton != null) {
                    val (label, _) = capturingButton.labelForConsole(selectedScopeId)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF2B200E),
                        border = BorderStroke(1.5.dp, NeonAmber),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ESPERANDO PULSACIÓN EN TU MANDO…",
                                color = NeonAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Presiona ahora el botón o gatillo físico para asignar a: $label",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onUnbindButton(capturingButton) }) {
                                    Text("Dejar sin asignar", color = ErrorCoral, fontSize = 12.sp)
                                }
                                TextButton(onClick = onCancelCapture) {
                                    Text("Cancelar", color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Lista interactiva de botones
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    buttons.forEach { button ->
                        val (title, hint) = button.labelForConsole(selectedScopeId)
                        val assignedKey = effectiveBindings[button] ?: UNBOUND_KEYCODE
                        val isCapturing = capturingButton == button
                        val physicalLabel = ControllerMappingHelper.formatPhysicalKeyLabel(assignedKey)

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCapturing) NeonAmber.copy(alpha = 0.16f) else BgCardElevated,
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isCapturing -> NeonAmber
                                    button.isSpecialAction -> NeonMagenta.copy(alpha = 0.35f)
                                    else -> BorderSubtle
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isCapturing) onCancelCapture() else onStartCapture(button)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        color = if (isCapturing) NeonAmber else TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = hint,
                                        color = TextSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isCapturing) NeonAmber else BgDeep,
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isCapturing -> NeonAmber
                                            assignedKey == UNBOUND_KEYCODE -> BorderSubtle
                                            else -> NeonCyan.copy(alpha = 0.5f)
                                        }
                                    )
                                ) {
                                    Text(
                                        text = if (isCapturing) "Pulsa botón…" else physicalLabel,
                                        color = when {
                                            isCapturing -> Color.Black
                                            assignedKey == UNBOUND_KEYCODE -> TextSecondary
                                            else -> NeonCyan
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (capturingButton != null) onCancelCapture()
                            onResetScope()
                        },
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (selectedScopeId == null) "Restablecer Global" else "Usar Global",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = {
                            if (capturingButton != null) onCancelCapture()
                            onClose()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                    ) {
                        Text("Listo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
