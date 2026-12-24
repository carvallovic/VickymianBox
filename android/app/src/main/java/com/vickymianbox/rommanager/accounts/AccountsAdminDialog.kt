package com.vickymianbox.rommanager.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.vickymianbox.rommanager.ui.theme.RetroAlertDialog as AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun AccountsAdminDialog(client: AccountsClient, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(ManagedAccounts(emptyList(), emptyList())) }
    var selected by remember { mutableStateOf<ManagedAccount?>(null) }
    var limit by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("0") }
    var suspended by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ManagedDevice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    suspend fun reload() {
        data = client.managedAccounts()
        selected = selected?.let { previous -> data.accounts.find { it.uid == previous.uid } }
    }

    LaunchedEffect(client) {
        busy = true
        try {
            reload()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "No se pudieron cargar las cuentas."
        } finally {
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Administrar suscripciones") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (message.isNotBlank()) Text(message)
                val account = selected
                if (account == null) {
                    if (data.accounts.isEmpty() && !busy) Text("Todavía no hay cuentas registradas.")
                    data.accounts.forEach { item ->
                        TextButton(enabled = !busy, onClick = {
                            selected = item
                            limit = item.deviceLimit.toString()
                            days = "0"
                            suspended = item.suspended != 0
                            message = ""
                        }) { Text("${item.email} · ${item.deviceCount}/${item.deviceLimit} dispositivos") }
                    }
                } else {
                    Text(account.email)
                    Text("Vencimiento: ${DateFormat.getDateTimeInstance().format(Date(account.expiresAt))}")
                    OutlinedTextField(
                        value = limit, onValueChange = { limit = it.filter(Char::isDigit).take(4) },
                        label = { Text("Máximo de dispositivos") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy
                    )
                    OutlinedTextField(
                        value = days, onValueChange = { days = it.filter(Char::isDigit).take(4) },
                        label = { Text("Agregar días (0 conserva el vencimiento)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Suspendida", modifier = Modifier.padding(top = 12.dp))
                        Switch(checked = suspended, onCheckedChange = { suspended = it }, enabled = !busy)
                    }
                    TextButton(
                        enabled = !busy && (limit.toIntOrNull() ?: 0) in 1..1000 &&
                            (days.toIntOrNull() ?: -1) in 0..3650,
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    val addDays = days.toInt()
                                    val expiration = if (addDays == 0) account.expiresAt else
                                        maxOf(System.currentTimeMillis(), account.expiresAt) + addDays * 86_400_000L
                                    client.updateAccount(account.uid, expiration, limit.toInt(), suspended)
                                    reload()
                                    days = "0"
                                    message = "Suscripción actualizada."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    message = e.message ?: "No se pudo actualizar la suscripción."
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    ) { Text("Guardar cambios") }
                    Text("Dispositivos:")
                    data.devices.filter { it.uid == account.uid }.forEach { device ->
                        TextButton(enabled = !busy, onClick = { removing = device }) {
                            Text("Quitar ${device.label}")
                        }
                    }
                    TextButton(enabled = !busy, onClick = { selected = null; message = "" }) {
                        Text("Volver a cuentas")
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cerrar") } }
    )
    val device = removing
    if (device != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) removing = null },
            title = { Text("Quitar dispositivo") },
            text = { Text("Se liberará un espacio para otro dispositivo. La licencia sin conexión existente puede seguir vigente hasta su vencimiento.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        try {
                            client.removeDevice(device.uid, device.fingerprint)
                            reload()
                            removing = null
                            message = "Dispositivo eliminado."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = e.message ?: "No se pudo quitar el dispositivo."
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Quitar") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { removing = null }) { Text("Cancelar") } }
        )
    }
}
