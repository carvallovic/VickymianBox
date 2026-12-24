package com.vickymianbox.rommanager.accounts

import android.content.res.Configuration
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.vickymianbox.rommanager.ui.theme.RetroAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.vickymianbox.rommanager.R
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BgSidebar
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class AccountsGateState : ViewModel() {
    var access by mutableStateOf<LicenseAccess?>(null)
    var welcomePending by mutableStateOf(false)
    var premiumPromptPending by mutableStateOf(false)
    var initialized = false
    var launchGeneration by mutableStateOf(0)
        private set

    fun lockForLauncher() {
        if (access == null) return
        access = null
        welcomePending = false
        premiumPromptPending = false
        initialized = false
        launchGeneration++
    }
}

internal fun registrationValidationError(
    name: String, email: String, password: String, confirmation: String, alreadyCreated: Boolean
): String? = when {
    name.trim().isEmpty() || name.trim().length > 100 -> "Introduce un nombre de usuario válido."
    email.isBlank() -> "Introduce tu correo electrónico."
    !alreadyCreated && password.length < 6 -> "La contraseña debe tener al menos 6 caracteres."
    !alreadyCreated && password != confirmation -> "Las contraseñas no coinciden."
    else -> null
}

internal fun loginErrorMessage(error: Exception): String = when (error) {
    is FirebaseAuthException -> when (error.errorCode) {
        "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS", "ERROR_WRONG_PASSWORD",
        "ERROR_USER_NOT_FOUND" -> "El correo o la contraseña son incorrectos."
        "ERROR_INVALID_EMAIL" -> "Introduce un correo electrónico válido."
        "ERROR_USER_DISABLED" -> "Esta cuenta está desactivada. Contacta al administrador."
        "ERROR_TOO_MANY_REQUESTS" -> "Demasiados intentos. Espera un momento y vuelve a intentarlo."
        else -> "No se pudo iniciar sesión. Inténtalo nuevamente."
    }
    is FirebaseTooManyRequestsException -> "Demasiados intentos. Espera un momento y vuelve a intentarlo."
    is FirebaseNetworkException -> "No se pudo conectar. Comprueba tu conexión e inténtalo nuevamente."
    is AccountsBackendException -> error.message ?: "No se pudo validar la suscripción."
    else -> when (error.message) {
        "Se necesita conexión para validar esta cuenta por primera vez.",
        "La licencia sin conexión ha vencido.",
        "La fecha del dispositivo cambió. Conéctate para verificar la suscripción.",
        "La licencia no corresponde a esta cuenta y dispositivo.",
        "La licencia no tiene una firma válida.",
        "La fecha de la licencia no es válida." -> error.message.orEmpty()
        else -> "No se pudo validar la cuenta. Inténtalo nuevamente."
    }
}

@Composable
fun AccountsGate(gate: AccountsGateState, content: @Composable (AccountsClient, LicenseAccess, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val client = remember { AccountsClient(context) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var resetMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var verifyEmail by rememberSaveable { mutableStateOf(false) }
    var loginError by rememberSaveable { mutableStateOf<String?>(null) }
    var email by rememberSaveable { mutableStateOf(client.currentUser?.email.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var remembered by remember { mutableStateOf(client.isSessionRemembered) }
    var useRemembered by remember { mutableStateOf(client.isSessionRemembered) }
    var initialized by remember { mutableStateOf(gate.initialized) }
    var registering by rememberSaveable { mutableStateOf(false) }
    var registrationCreated by rememberSaveable { mutableStateOf(false) }
    var registrationConfirmationVisible by rememberSaveable { mutableStateOf(false) }
    var registrationName by rememberSaveable { mutableStateOf("") }
    var registrationEmail by rememberSaveable { mutableStateOf("") }
    var registrationPassword by remember { mutableStateOf("") }
    var registrationConfirmation by remember { mutableStateOf("") }

    fun openRegistration() {
        registrationEmail = email
        registrationName = ""
        registrationPassword = ""
        registrationConfirmation = ""
        registrationCreated = false
        registering = true
        verifyEmail = false
        status = ""
    }

    suspend fun refreshAccess(showWelcome: Boolean = false) {
        busy = true
        status = ""
        verifyEmail = false
        try {
            val validated = try {
                client.cachedOwnerAccess() ?: client.activate()
            } catch (e: AccountsBackendException) {
                if (e.status in 400..499) {
                    client.invalidateLicense()
                    throw e
                }
                client.cachedAccess()
            } catch (e: FirebaseNetworkException) {
                client.cachedAccess()
            } catch (e: IOException) {
                client.cachedAccess()
            }
            client.rememberSession(remembered)
            if (showWelcome) gate.welcomePending = true
            gate.access = validated
        } catch (e: EmailNotVerified) {
            gate.access = null
            verifyEmail = true
            useRemembered = false
            loginError = "Debes confirmar tu correo electrónico antes de usar la aplicación. " +
                "Revisa tu bandeja de entrada y la carpeta de spam."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            gate.access = null
            Log.w("AccountsGate", "No se pudo validar la cuenta", e)
            loginError = loginErrorMessage(e)
        } finally {
            busy = false
        }
    }

    LaunchedEffect(client, gate.launchGeneration) {
        if (!gate.initialized) {
            initialized = false
            try {
                if (client.currentUser != null && !client.isSessionRemembered) client.signOut()
                remembered = client.isSessionRemembered
                useRemembered = client.isSessionRemembered
                email = client.currentUser?.email ?: email
                password = ""
                status = ""
                verifyEmail = false
                if (!client.isSessionRemembered && client.shouldResumeTrial) {
                    try {
                        gate.access = client.openTrial()
                        gate.premiumPromptPending = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("AccountsGate", "No se pudo retomar la prueba", e)
                        if (e is AccountsBackendException && e.status == 403) client.stopResumingTrial()
                        loginError = e.message ?: "No se pudo retomar la prueba gratuita."
                    }
                }
                gate.initialized = true
                initialized = true
            } catch (e: Exception) {
                status = e.message ?: "No se pudo limpiar la sesión anterior."
            }
        }
    }
    LaunchedEffect(gate.access) {
        while (gate.access != null) {
            delay(60_000L)
            try {
                if (gate.access?.trial == true) client.cachedTrialAccess() else client.cachedAccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gate.access?.trial == true) {
                    Log.w("AccountsGate", "La prueba gratuita ya no es válida", e)
                    gate.access = null
                    gate.premiumPromptPending = false
                    loginError = "La prueba gratuita venció o la fecha del dispositivo cambió. " +
                        "Crea una cuenta o inicia sesión para continuar."
                } else {
                    refreshAccess()
                }
            }
        }
    }

    val authorized = gate.access
    if (authorized != null) {
        if (gate.welcomePending) {
            val onContinue = { gate.welcomePending = false }
            if (authorized.trial) TrialWelcomeScreen(landscape, onContinue)
            else WelcomeScreen(client.currentUser?.displayName.orEmpty(), landscape, onContinue)
            return
        }
        val signOut = {
            try {
                client.signOut()
                status = "Sesión cerrada."
            } catch (e: Exception) {
                status = e.message ?: "No se pudo cerrar la sesión."
            }
            gate.access = null
            gate.premiumPromptPending = false
            remembered = false
            useRemembered = false
            password = ""
        }
        content(client, authorized, signOut)
        if (gate.premiumPromptPending && authorized.trial) {
            PremiumDialog(null, onRegister = signOut, onDismiss = { gate.premiumPromptPending = false })
        }
        return
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDeep, BgSidebar, BgDeep)))
            .systemBarsPadding().imePadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(if (landscape) 8.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = if (landscape) 850.dp else 480.dp),
                shape = RoundedCornerShape(24.dp),
                color = BgCard,
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = if (landscape) 18.dp else 24.dp,
                        vertical = if (landscape) 8.dp else 22.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (landscape) 24.dp else 0.dp)
                ) {
                    if (landscape) {
                        Box(Modifier.weight(0.9f)) {
                            AccountHeader(useRemembered, email, registering = registering, showTrial = true)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1.1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (landscape) 2.dp else 12.dp)
                    ) {
                        if (!landscape) AccountHeader(useRemembered, email, registering = registering)

                        if (registering) {
                            OutlinedTextField(
                                value = registrationName,
                                onValueChange = { registrationName = it.take(100) },
                                label = { Text("Nombre de usuario") }, singleLine = true,
                                enabled = initialized && !busy, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                            )
                            OutlinedTextField(
                                value = registrationEmail, onValueChange = { registrationEmail = it },
                                label = { Text("Correo electrónico") }, singleLine = true,
                                enabled = initialized && !busy && !registrationCreated, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
                            )
                            if (!registrationCreated) {
                                OutlinedTextField(
                                    value = registrationPassword, onValueChange = { registrationPassword = it },
                                    label = { Text("Contraseña") }, singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    enabled = initialized && !busy, modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next)
                                )
                                OutlinedTextField(
                                    value = registrationConfirmation, onValueChange = { registrationConfirmation = it },
                                    label = { Text("Confirmar contraseña") }, singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    enabled = initialized && !busy, modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
                                )
                            }
                            Button(
                                modifier = Modifier.fillMaxWidth(), enabled = initialized && !busy,
                                onClick = {
                                    val validation = registrationValidationError(
                                        registrationName, registrationEmail, registrationPassword,
                                        registrationConfirmation, registrationCreated
                                    )
                                    if (validation != null) {
                                        status = validation
                                    } else {
                                        scope.launch {
                                            busy = true
                                            status = ""
                                            try {
                                                if (!registrationCreated) {
                                                    client.register(registrationEmail, registrationPassword)
                                                    registrationCreated = true
                                                    registrationPassword = ""
                                                    registrationConfirmation = ""
                                                }
                                                client.completeRegistration(registrationName)
                                                val cleanupError = try {
                                                    client.signOut()
                                                    null
                                                } catch (e: IOException) {
                                                    e.message ?: "No se pudo limpiar la sesión temporal."
                                                }
                                                email = registrationEmail.trim()
                                                password = ""
                                                registering = false
                                                registrationCreated = false
                                                useRemembered = false
                                                remembered = false
                                                status = if (cleanupError != null) {
                                                    "Cuenta creada y correo enviado, pero $cleanupError"
                                                } else ""
                                                registrationConfirmationVisible = true
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                status = if (registrationCreated) {
                                                    "La cuenta ya se creó, pero no se pudo completar el registro: " +
                                                        "${e.message ?: "error de conexión"}. Pulsa Reintentar."
                                                } else e.message ?: "No se pudo crear la cuenta."
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                }
                            ) { Text(if (busy) "Procesando…" else if (registrationCreated) "Reintentar" else "Crear cuenta") }
                            TextButton(enabled = !busy, onClick = {
                                if (registrationCreated) {
                                    try {
                                        client.signOut()
                                        useRemembered = false
                                        remembered = false
                                        email = registrationEmail.trim()
                                        status = "La cuenta ya existe. Inicia sesión para solicitar la verificación; " +
                                            "es posible que el nombre no se haya guardado."
                                        registering = false
                                        registrationCreated = false
                                    } catch (e: IOException) {
                                        status = e.message ?: "No se pudo limpiar la sesión temporal."
                                    }
                                } else {
                                    registering = false
                                    status = ""
                                }
                                registrationPassword = ""
                                registrationConfirmation = ""
                            }) { Text("Volver al inicio de sesión") }
                        } else if (useRemembered) {
                            Button(
                                modifier = Modifier.fillMaxWidth(), enabled = initialized && !busy,
                                onClick = { scope.launch { refreshAccess(showWelcome = true) } }
                            ) { Text(if (busy) "Validando…" else "Continuar") }
                            TextButton(enabled = !busy, onClick = {
                                try {
                                    client.signOut()
                                    useRemembered = false
                                    remembered = false
                                    status = ""
                                } catch (e: Exception) {
                                    status = e.message ?: "No se pudo eliminar la sesión guardada."
                                }
                            }) { Text("Usar otra cuenta") }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(), enabled = initialized && !busy,
                                onClick = ::openRegistration
                            ) { Text("Crear cuenta") }
                        } else {
                            OutlinedTextField(
                                value = email, onValueChange = { email = it }, label = { Text("Correo electrónico") },
                                singleLine = true, enabled = initialized && !busy, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
                            )
                            OutlinedTextField(
                                value = password, onValueChange = { password = it }, label = { Text("Contraseña") },
                                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                enabled = initialized && !busy, modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable(enabled = initialized && !busy) {
                                    remembered = !remembered
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = remembered, onCheckedChange = { remembered = it }, enabled = initialized && !busy)
                                Column {
                                    Text("Recuérdame", color = TextPrimary, fontWeight = FontWeight.Medium)
                                    Text("Accede sin contraseña en este dispositivo.", color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                enabled = initialized && !busy && email.isNotBlank() && password.isNotEmpty(),
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        verifyEmail = false
                                        status = ""
                                        try {
                                            client.signIn(email, password)
                                            password = ""
                                            refreshAccess(showWelcome = true)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Log.w("AccountsGate", "No se pudo iniciar sesión", e)
                                            loginError = loginErrorMessage(e)
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            ) { Text(if (busy) "Procesando…" else "Iniciar sesión") }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                enabled = initialized && !busy,
                                onClick = ::openRegistration
                            ) { Text("Crear cuenta") }
                            TextButton(enabled = initialized && !busy && email.isNotBlank(), onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        client.resetPassword(email)
                                        resetMessage = "Si la cuenta existe, recibirás instrucciones para recuperar tu contraseña."
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        resetMessage = e.message ?: "No se pudo solicitar la recuperación."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text("¿Olvidaste tu contraseña?") }
                        }

                        if (!registering) {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(), enabled = initialized && !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            val access = client.openTrial()
                                            client.signOut()
                                            remembered = false
                                            useRemembered = false
                                            gate.welcomePending = true
                                            gate.access = access
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Log.w("AccountsGate", "No se pudo iniciar la prueba", e)
                                            loginError = when (e) {
                                                is AccountsBackendException -> e.message
                                                is IOException -> "No se pudo conectar. Comprueba tu conexión e inténtalo nuevamente."
                                                else -> e.message ?: "No se pudo iniciar la prueba gratuita."
                                            }
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            ) { Text("Prueba gratuita de 3 días") }
                        }

                        if (status.isNotBlank()) {
                            Text(status, color = TextPrimary, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                        if (verifyEmail) {
                            TextButton(enabled = !busy, onClick = { scope.launch { refreshAccess(showWelcome = true) } }) {
                                Text("Ya verifiqué mi correo", color = NeonCyan)
                            }
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        client.sendVerification()
                                        status = "Enviamos un correo de verificación."
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        status = e.message ?: "No se pudo enviar la verificación."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text("Enviar correo de verificación") }
                        }
                    }
                }
            }

        }
    }
    if (registrationConfirmationVisible) {
        AlertDialog(
            onDismissRequest = { registrationConfirmationVisible = false },
            title = { Text("Confirma tu correo") },
            text = { Text("Enviamos un correo de confirmación. Debes confirmar tu correo para poder usar la aplicación.") },
            confirmButton = {
                TextButton(onClick = { registrationConfirmationVisible = false }) { Text("Entendido") }
            }
        )
    }
    resetMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { resetMessage = null },
            title = { Text("Recuperar contraseña", fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { resetMessage = null }) { Text("Entendido", color = NeonCyan) } },
            containerColor = BgCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            shape = RoundedCornerShape(24.dp)
        )
    }
    loginError?.let { message ->
        AlertDialog(
            onDismissRequest = { loginError = null },
            title = { Text("No se pudo iniciar sesión", fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { loginError = null }) { Text("Entendido", color = NeonCyan) }
            },
            containerColor = BgCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            shape = RoundedCornerShape(24.dp)
        )
    }
}

@Composable
private fun WelcomeScreen(name: String, landscape: Boolean, onContinue: () -> Unit) {
    val player = name.trim().ifEmpty { "jugador" }
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDeep, BgSidebar, BgDeep)))
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                shape = RoundedCornerShape(24.dp),
                color = BgCard,
                border = BorderStroke(1.dp, NeonCyan)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = if (landscape) 12.dp else 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 14.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo_vickymianbox),
                        contentDescription = "VickymianBox",
                        modifier = Modifier.fillMaxWidth().height(if (landscape) 80.dp else 135.dp)
                    )
                    Text("✦ ACCESO CONCEDIDO ✦", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "¡La aventura comienza, $player!", color = TextPrimary,
                        fontSize = if (landscape) 22.sp else 26.sp, fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "Prepárate para vivir la mejor experiencia retro y moderna que tendrás. " +
                            "¡Miles de mundos te están esperando!",
                        color = TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center
                    )
                    Text(
                        "TU PRÓXIMA GRAN PARTIDA COMIENZA AQUÍ",
                        color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                        Text("¡VAMOS A JUGAR! →", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrialWelcomeScreen(landscape: Boolean, onContinue: () -> Unit) {
    val gold = Color(0xFFFFBE3B)
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDeep, BgSidebar, BgDeep)))
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                shape = RoundedCornerShape(24.dp),
                color = BgCard,
                border = BorderStroke(1.dp, gold)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = if (landscape) 12.dp else 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 14.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo_vickymianbox),
                        contentDescription = "VickymianBox",
                        modifier = Modifier.fillMaxWidth().height(if (landscape) 70.dp else 120.dp)
                    )
                    Text("✦ PRUEBA GRATUITA · 3 DÍAS ✦", color = gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "¡Bienvenido a tu prueba gratuita!", color = TextPrimary,
                        fontSize = if (landscape) 21.sp else 25.sp, fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "Disfruta de las consolas retro durante 3 días, sin registrarte.",
                        color = TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center
                    )
                    Text(
                        "🔒 PS2, GameCube, Dreamcast y consolas superiores están bloqueadas.",
                        color = gold, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                    Text(
                        "SOLO LAS CUENTAS REGISTRADAS DESBLOQUEAN TODO",
                        color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                        Text("¡JUGAR RETRO! →", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountHeader(useRemembered: Boolean, email: String, registering: Boolean, showTrial: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painter = painterResource(R.drawable.logo_vickymianbox),
            contentDescription = "VickymianBox",
            modifier = Modifier.fillMaxWidth().height(135.dp)
        )
        Text(
            if (registering) "Crea tu cuenta" else if (useRemembered) "Bienvenido de nuevo" else "Tu biblioteca te espera",
            color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            if (registering) "Completa tus datos para registrarte."
            else if (useRemembered) email else "Inicia sesión o crea una cuenta para continuar.",
            color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center
        )
        if (showTrial && !useRemembered && !registering) {
            Text(
                "Prueba gratuita de 3 días · 1 dispositivo",
                color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center
            )
        }
    }
}
