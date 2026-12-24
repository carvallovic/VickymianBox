package com.vickymianbox.rommanager.ui

import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vickymianbox.rommanager.ui.theme.RetroAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vickymianbox.rommanager.BuildConfig
import com.vickymianbox.rommanager.accounts.AccountsAdminDialog
import com.vickymianbox.rommanager.accounts.AccountsClient
import com.vickymianbox.rommanager.accounts.LicenseAccess
import com.vickymianbox.rommanager.data.ScreenScraperCredentials
import com.vickymianbox.rommanager.emulator.ARMSX2_SOURCE_URL
import com.vickymianbox.rommanager.emulator.ARMSX2_LIBRETRO_SOURCE_URL
import com.vickymianbox.rommanager.emulator.Ps2Emulator
import com.vickymianbox.rommanager.ui.theme.BgCard
import com.vickymianbox.rommanager.ui.theme.BgDeep
import com.vickymianbox.rommanager.ui.theme.BorderSubtle
import com.vickymianbox.rommanager.ui.theme.ErrorCoral
import com.vickymianbox.rommanager.ui.theme.NeonCyan
import com.vickymianbox.rommanager.ui.theme.NeonEmerald
import com.vickymianbox.rommanager.ui.theme.NeonMagenta
import com.vickymianbox.rommanager.ui.theme.TextPrimary
import com.vickymianbox.rommanager.ui.theme.TextSecondary
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    state: MainUiState,
    accountsClient: AccountsClient,
    accountAccess: LicenseAccess,
    onSignOut: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onPickDownloadFolder: () -> Unit,
    onResetDownloadFolder: () -> Unit,
    onPickLocalRomsFolder: () -> Unit,
    onResetLocalRomsFolder: () -> Unit,
    onScanLocalLibrary: () -> Unit,
    onClearRomCache: () -> Unit,
    onOpenBiosManager: () -> Unit,
    onOpenSwitchEmulator: () -> Unit,
    onInstallSwitchEmulator: () -> Unit,
    onAutoConfigureSwitch: (Boolean) -> Unit,
    onOpenSwitchDiagnostic: () -> Unit,
    onOpenWiiUEmulator: () -> Unit,
    onInstallWiiUEmulator: () -> Unit,
    onAutoConfigureWiiU: (Boolean) -> Unit,
    onOpenWiiUDiagnostic: () -> Unit,
    onSetPs2Emulator: (Ps2Emulator) -> Unit,
    onOpenPs2ExternalEmulator: () -> Unit,
    onInstallPs2ExternalEmulator: () -> Unit,
    onOpenControllerRemap: () -> Unit,
    onResetAllControllerMappings: () -> Unit,
    onToggleShowExternalEmulators: (Boolean) -> Unit,
    onToggleAnalytics: (Boolean) -> Unit,
    onSubmitBugReport: (String, String, String, (Boolean) -> Unit) -> Unit,
    onSaveArchive: (String, String, (Result<Unit>) -> Unit) -> Unit,
    onClearArchive: () -> Unit,
    onSaveScreenScraper: (ScreenScraperCredentials, (Result<Unit>) -> Unit) -> Unit,
    onClearScreenScraper: () -> Unit,
    onSaveTheGamesDbKey: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showArchiveDialog by remember { mutableStateOf(false) }
    var showScreenScraperDialog by remember { mutableStateOf(false) }
    var showTgdbDialog by remember { mutableStateOf(false) }
    var showSwitchSetupDialog by remember { mutableStateOf(false) }
    var showWiiUSetupDialog by remember { mutableStateOf(false) }
    var showPs2EmulatorDialog by remember { mutableStateOf(false) }
    var showBugReportDialog by remember { mutableStateOf(false) }
    var showAccountDetails by remember { mutableStateOf(false) }
    var showAccountsAdmin by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (isLandscape) 12.dp else 16.dp,
                vertical = if (isLandscape) 8.dp else 16.dp
            ),
        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp)
    ) {
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Ajustes", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Cuentas cifradas con Android Keystore · v${BuildConfig.VERSION_NAME}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        } else {
            Text("CONFIGURACIÓN", color = NeonMagenta, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text("Cuentas y descargas", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Todas las credenciales y claves se cifran localmente con Android Keystore.",
                color = TextSecondary,
                fontSize = 12.sp
            )
        }

        SettingsCard(
            title = "Actualizaciones automáticas",
            subtitle = if (state.update.available) {
                "Nueva versión v${state.update.latestVersion} disponible (actual: v${BuildConfig.VERSION_NAME})"
            } else {
                "Versión actual: v${BuildConfig.VERSION_NAME}"
            },
            subtitleColor = if (state.update.available) NeonEmerald else NeonCyan,
            description = "Consulta Cloudflare R2 y abre la descarga oficial en tu navegador sin permisos extra. Actualizar conserva tus cuentas cifradas, favoritos, carátulas y ROMs.",
            primaryLabel = if (state.update.available) "Actualizar a v${state.update.latestVersion}" else if (state.update.checking) "Buscando…" else "Buscar actualizaciones",
            onPrimary = {
                if (state.update.available) onOpenUpdateDialog() else onCheckForUpdate()
            }
        )

        SettingsCard(
            title = "Configuración de la cuenta",
            subtitle = accountsClient.currentUser?.email.orEmpty(),
            description = "Consulta los datos de tu cuenta y la sesión de este dispositivo.",
            primaryLabel = "Ver cuenta",
            onPrimary = { showAccountDetails = true }
        )

        SettingsCard(
            title = "Carpeta de descargas",
            subtitle = state.downloadFolderDisplay,
            description = "Elige una carpeta en memoria interna o tarjeta microSD para guardar tus ROMs en estructura modular roms/<consola>/.",
            primaryLabel = "Elegir carpeta",
            onPrimary = onPickDownloadFolder,
            secondaryLabel = if (state.downloadFolderDisplay.startsWith("Carpeta personalizada")) "Usar predeterminada" else null,
            onSecondary = onResetDownloadFolder
        )

        SettingsCard(
            title = "Biblioteca local de ROMs (opcional)",
            subtitle = "${state.localRomsFolderDisplay} · ${state.localRoms.size} detectados",
            subtitleColor = if (state.localRoms.isNotEmpty()) NeonEmerald else NeonCyan,
            description = "Escanea una carpeta existente con subcarpetas por consola (roms/snes/, roms/gba/, etc.) para activar ▶ Jugar en tus ROMs locales.",
            primaryLabel = if (state.localScanBusy) "Escaneando…" else "Escanear ahora",
            onPrimary = onScanLocalLibrary,
            secondaryLabel = if (state.localRomsFolderConfigured) "Quitar carpeta" else "Elegir carpeta",
            onSecondary = if (state.localRomsFolderConfigured) onResetLocalRomsFolder else onPickLocalRomsFolder
        )

        val extractedReadyCount = state.localRoms.count { it.hasReadyExtractedRom() }
        SettingsCard(
            title = "ROMs descomprimidos y caché (.zip / .7z / .rar)",
            subtitle = if (state.romCacheSizeBytes > 0L) {
                buildString {
                    append("Uso actual: ${formatBytesEs(state.romCacheSizeBytes)}")
                    if (extractedReadyCount > 0) {
                        append(" · $extractedReadyCount ${if (extractedReadyCount == 1) "juego listo" else "juegos listos"}")
                    }
                }
            } else {
                "Sin archivos descomprimidos ni caché"
            },
            subtitleColor = if (extractedReadyCount > 0) NeonEmerald else NeonCyan,
            description = "Los juegos en .zip, .7z y .rar se descomprimen una sola vez en almacenamiento permanente para arrancar al instante en siguientes ejecuciones. Usa este botón solo si quieres liberar espacio.",
            primaryLabel = "Limpiar descomprimidos y caché",
            onPrimary = onClearRomCache
        )

        val switchEmu = state.switchEmulatorInstalled
        val switchReady = switchEmu != null && state.switchAutoConfigured
        SettingsCard(
            title = "Nintendo Switch (Eden / Citron / Sudachi)",
            subtitle = when {
                switchReady -> "Listo: ${switchEmu!!.displayName} · Claves, Firmware 22.5.0, Turnip, ROMs y Español"
                switchEmu != null -> "${switchEmu.displayName} instalado · Falta completar configuración automática"
                else -> "Falta instalar Eden (APK directo desde tu R2)"
            },
            subtitleColor = when {
                switchReady -> NeonEmerald
                switchEmu != null -> NeonCyan
                else -> NeonMagenta
            },
            description = when {
                switchReady -> "Todo listo: VickymianBox instaló prod.keys, title.keys, Firmware 22.5.0, driver GPU Mesa Turnip (en Adreno/Snapdragon), carpeta de ROMs por defecto e idioma Español dentro de ${switchEmu!!.displayName}. Solo toca ▶ Jugar en Mis juegos."
                switchEmu != null -> "Toca «Configurar automáticamente» y autoriza 1 sola vez la carpeta raíz de ${switchEmu.displayName}: VickymianBox instalará claves, Firmware 22.5.0, driver GPU Mesa Turnip (en Adreno), carpeta de ROMs e idioma Español sin pasos manuales."
                else -> "Instala Eden desde tu R2 en 1 toque; al volver, VickymianBox configurará automáticamente prod.keys, title.keys, Firmware 22.5.0, driver GPU Mesa Turnip, carpeta de ROMs e idioma Español."
            },
            primaryLabel = when {
                switchReady -> "Abrir ${switchEmu!!.displayName}"
                switchEmu != null -> "Configurar automáticamente"
                else -> "Instalar Eden (23,8 MB)"
            },
            onPrimary = when {
                switchReady -> onOpenSwitchEmulator
                switchEmu != null -> { { onAutoConfigureSwitch(false) } }
                else -> onInstallSwitchEmulator
            },
            secondaryLabel = when {
                switchReady -> "Re-configurar"
                switchEmu != null -> "Abrir ${switchEmu.displayName}"
                else -> "Archivos R2 manuales"
            },
            onSecondary = when {
                switchReady -> { { onAutoConfigureSwitch(true) } }
                switchEmu != null -> onOpenSwitchEmulator
                else -> { { showSwitchSetupDialog = true } }
            },
            tertiaryLabel = if (switchEmu != null) "Diagnóstico / Log" else null,
            onTertiary = if (switchEmu != null) onOpenSwitchDiagnostic else null
        )

        val wiiuEmu = state.wiiuEmulatorInstalled
        val wiiuReady = wiiuEmu != null && state.wiiuAutoConfigured
        SettingsCard(
            title = "Nintendo Wii U (Cemu)",
            subtitle = when {
                wiiuReady -> "Listo: ${wiiuEmu!!.displayName} · keys.txt, Turnip, controles posicionales y Español"
                wiiuEmu != null -> "${wiiuEmu.displayName} instalado · Falta completar configuración automática"
                else -> "Falta instalar Cemu (APK directo desde tu R2)"
            },
            subtitleColor = when {
                wiiuReady -> NeonEmerald
                wiiuEmu != null -> NeonCyan
                else -> NeonMagenta
            },
            description = when {
                wiiuReady -> "Todo listo: VickymianBox instaló keys.txt, otp.bin, seeprom.bin, shareddata.bin, driver GPU Mesa Turnip (en Adreno/Snapdragon), perfil posicional Wii U GamePad e idioma Español dentro de ${wiiuEmu!!.displayName}. Para el menú, abre Cemu → Ajustes → Entrada → Hotkeys → Toggle menu y mantén pulsado el botón físico durante 1,5 segundos."
                wiiuEmu != null -> "Toca «Configurar automáticamente» y autoriza 1 sola vez la carpeta raíz de ${wiiuEmu.displayName}: VickymianBox instalará keys.txt, otp.bin, seeprom.bin, shareddata.bin, Mesa Turnip (en Adreno), controles posicionales e idioma Español sin pasos manuales."
                else -> "Instala Cemu desde tu R2 en 1 toque; al volver, VickymianBox configurará automáticamente keys.txt, otp.bin, seeprom.bin, shareddata.bin, Mesa Turnip, controles posicionales e idioma Español."
            },
            primaryLabel = when {
                wiiuReady -> "Abrir ${wiiuEmu!!.displayName}"
                wiiuEmu != null -> "Configurar automáticamente"
                else -> "Instalar Cemu (31,6 MB)"
            },
            onPrimary = when {
                wiiuReady -> onOpenWiiUEmulator
                wiiuEmu != null -> { { onAutoConfigureWiiU(false) } }
                else -> onInstallWiiUEmulator
            },
            secondaryLabel = when {
                wiiuReady -> "Re-configurar"
                wiiuEmu != null -> "Abrir ${wiiuEmu.displayName}"
                else -> "Archivos R2 manuales"
            },
            onSecondary = when {
                wiiuReady -> { { onAutoConfigureWiiU(true) } }
                wiiuEmu != null -> onOpenWiiUEmulator
                else -> { { showWiiUSetupDialog = true } }
            },
            tertiaryLabel = if (wiiuEmu != null) "Diagnóstico / Log" else null,
            onTertiary = if (wiiuEmu != null) onOpenWiiUDiagnostic else null
        )

        SettingsCard(
            title = "PlayStation 2",
            subtitle = "Seleccionado: ${state.ps2Emulator.label}",
            description = when (state.ps2Emulator) {
                Ps2Emulator.LRPS2 -> "LRPS2 funciona dentro de VickymianBox. También puedes elegir un emulador externo."
                Ps2Emulator.NETHERSX2 -> "Instala y abre NetherSX2; completa su asistente con tu BIOS y configura el mando en Ajustes de mandos → Puerto 1."
                Ps2Emulator.ARMSX2 -> "Instala y abre ARMSX2. En su asistente importa tu BIOS desde «BIOS PS2 - VickymianBox», autoriza la carpeta y elige una carpeta de juegos. Si no aparece ninguna BIOS, impórtala primero en el Gestor de BIOS. Comprueba el mando en ARMSX2; sus partidas y controles son independientes de LRPS2."
                Ps2Emulator.ARMSX2_LIBRETRO -> "Emulador integrado predeterminado. Usa la BIOS PS2 del Gestor de BIOS y OpenGL; requiere Android 9 o superior. Puedes elegir e instalar NetherSX2 opcionalmente. Las partidas son independientes entre emuladores."
            },
            primaryLabel = "Elegir emulador",
            onPrimary = { showPs2EmulatorDialog = true },
            secondaryLabel = when {
                state.ps2Emulator == Ps2Emulator.LRPS2 || state.ps2Emulator == Ps2Emulator.ARMSX2_LIBRETRO -> null
                state.ps2ExternalEmulatorInstalled != null -> "Abrir ${state.ps2Emulator.label}"
                else -> "Descargar ${state.ps2Emulator.label}"
            },
            onSecondary = if (state.ps2ExternalEmulatorInstalled != null) onOpenPs2ExternalEmulator else onInstallPs2ExternalEmulator,
            tertiaryLabel = if (state.ps2Emulator == Ps2Emulator.ARMSX2 || state.ps2Emulator == Ps2Emulator.ARMSX2_LIBRETRO) "Fuente y licencia ARMSX2" else null,
            onTertiary = when (state.ps2Emulator) {
                Ps2Emulator.ARMSX2 -> { { onOpenExternalUrl(ARMSX2_SOURCE_URL) } }
                Ps2Emulator.ARMSX2_LIBRETRO -> { { onOpenExternalUrl(ARMSX2_LIBRETRO_SOURCE_URL) } }
                else -> null
            }
        )

        val totalBios = state.biosSummaries.sumOf { it.items.size }
        val readyBios = state.biosSummaries.sumOf { summary -> summary.items.count { it.isReady } }
        val requiredMissing = state.biosSummaries.sumOf { summary -> summary.items.count { it.requirement.required && !it.isReady } }
        SettingsCard(
            title = "Gestor y validador de BIOS",
            subtitle = "$readyBios de $totalBios BIOS listas" + if (requiredMissing > 0) " · $requiredMissing requeridas faltantes" else " · Requeridas completas",
            subtitleColor = if (requiredMissing == 0) NeonEmerald else NeonCyan,
            description = "Descarga automáticamente BIOS desde tu manifiesto R2 (con verificación SHA-256/MD5) o impórtalas manualmente hacia bios/<consola>/.",
            primaryLabel = "Gestionar BIOS",
            onPrimary = onOpenBiosManager
        )

        val customProfilesCount = state.controllerMapping.consoleOverrides.size +
            if (state.controllerMapping.globalBindings.isNotEmpty()) 1 else 0
        val gamepadSubtitle = buildString {
            if (state.connectedGamepads.isNotEmpty()) {
                append("Conectado: ${state.connectedGamepads.joinToString(", ") { it.name }}")
            } else {
                append("Sin mando conectado · Mapeo posicional original activo")
            }
            if (customProfilesCount > 0) {
                append(" · $customProfilesCount perfil(es) personalizado(s)")
            }
        }
        SettingsCard(
            title = "Mandos físicos y remapeo",
            subtitle = gamepadSubtitle,
            subtitleColor = if (state.connectedGamepads.isNotEmpty()) NeonEmerald else NeonCyan,
            description = "Mapea los botones según su posición física en la consola original (no por el nombre impreso en mandos Xbox/PS). Permite remapear cualquier botón globalmente o por consola.",
            primaryLabel = "Remapear mando",
            onPrimary = onOpenControllerRemap,
            secondaryLabel = if (customProfilesCount > 0) "Restablecer todo" else null,
            onSecondary = onResetAllControllerMappings
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = BgCard,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Consolas externas adicionales", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.showExternalEmulators) "Visible: PS Vita (Vita3K)" else "Oculta: PS Vita (Switch, Wii U y consolas integradas siempre activas)",
                        color = if (state.showExternalEmulators) NeonCyan else NeonEmerald,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Todas las consolas integradas (PS2, GameCube, Wii, 3DS, Saturn, 32X, Dreamcast, PSP, N64, NDS, PS1, Arcade y 2D), Nintendo Switch y Nintendo Wii U ya están visibles. Activa esto solo si también usas Vita3K.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = state.showExternalEmulators,
                    onCheckedChange = onToggleShowExternalEmulators,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF041320),
                        checkedTrackColor = NeonCyan
                    )
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = BgCard,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Estadísticas anónimas de uso", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.analyticsEnabled) "Activadas (envío por HTTPS)" else "Desactivadas",
                        color = if (state.analyticsEnabled) NeonEmerald else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Envía estadísticas de uso y diagnósticos automáticos de errores, con dispositivo, consola y juego cuando estén disponibles. No recopila IP ni identificadores persistentes.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = state.analyticsEnabled,
                    onCheckedChange = onToggleAnalytics,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF052418),
                        checkedTrackColor = NeonEmerald
                    )
                )
            }
        }

        SettingsCard(
            title = "Reportar un problema",
            subtitle = "Envío manual",
            description = "Describe un error e indica la consola y el juego. El envío incluye el modelo del dispositivo y la versión de la app.",
            primaryLabel = "Enviar reporte",
            onPrimary = { showBugReportDialog = true }
        )

        SettingsCard(
            title = "Archive.org",
            subtitle = if (state.archiveConfigured) "Conectado (${state.archiveEmail})" else "No configurado (opcional)",
            subtitleColor = if (state.archiveConfigured) NeonEmerald else TextSecondary,
            description = "Solo necesario para enlaces restringidos de Archive.org. Las cookies se envían únicamente por HTTPS a archive.org.",
            primaryLabel = if (state.archiveConfigured) "Actualizar cuenta" else "Conectar cuenta",
            onPrimary = { showArchiveDialog = true },
            secondaryLabel = if (state.archiveConfigured) "Desvincular" else null,
            onSecondary = onClearArchive,
            tertiaryLabel = "Crear cuenta gratis",
            onTertiary = { onOpenExternalUrl(ARCHIVE_SIGNUP_URL) }
        )

        SettingsCard(
            title = "ScreenScraper (2.ª opción automática)",
            subtitle = if (state.screenScraperConfigured) "Configurado (Dev ID: ${state.screenScraperDevId})" else "No configurado (opcional)",
            subtitleColor = if (state.screenScraperConfigured) NeonEmerald else TextSecondary,
            description = "Si no hay portada en Cloudflare R2, se consulta ScreenScraper automáticamente.",
            primaryLabel = if (state.screenScraperConfigured) "Actualizar credenciales" else "Configurar",
            onPrimary = { showScreenScraperDialog = true },
            secondaryLabel = if (state.screenScraperConfigured) "Desvincular" else null,
            onSecondary = onClearScreenScraper,
            tertiaryLabel = "Crear cuenta gratis",
            onTertiary = { onOpenExternalUrl(SCREENSCRAPER_SIGNUP_URL) }
        )

        SettingsCard(
            title = "TheGamesDB (búsqueda manual)",
            subtitle = if (state.theGamesDbConfigured) "API key guardada cifrada" else "No configurado (opcional)",
            subtitleColor = if (state.theGamesDbConfigured) NeonEmerald else TextSecondary,
            description = "Permite buscar portadas manualmente desde TheGamesDB usando tu API key gratuita.",
            primaryLabel = if (state.theGamesDbConfigured) "Cambiar API key" else "Configurar API key",
            onPrimary = { showTgdbDialog = true },
            secondaryLabel = if (state.theGamesDbConfigured) "Eliminar clave" else null,
            onSecondary = { onSaveTheGamesDbKey("") },
            tertiaryLabel = "Crear cuenta gratis",
            onTertiary = { onOpenExternalUrl(THEGAMESDB_SIGNUP_URL) }
        )

        Spacer(Modifier.height(6.dp))
        Text(
            text = "VickymianBox v${BuildConfig.VERSION_NAME} · Android",
            color = TextSecondary,
            fontSize = 11.sp
        )
    }

    if (showAccountDetails) {
        AccountDetailsDialog(
            client = accountsClient,
            access = accountAccess,
            onDismiss = { showAccountDetails = false },
            onSignOut = { showAccountDetails = false; onSignOut() },
            onAdmin = { showAccountDetails = false; showAccountsAdmin = true }
        )
    }

    if (showAccountsAdmin) {
        AccountsAdminDialog(accountsClient) { showAccountsAdmin = false }
    }

    if (showBugReportDialog) {
        BugReportDialog(
            onDismiss = { showBugReportDialog = false },
            onSubmit = onSubmitBugReport
        )
    }

    if (showArchiveDialog) {
        ArchiveDialog(
            initialEmail = state.archiveEmail,
            busy = state.settingsBusy,
            onDismiss = { showArchiveDialog = false },
            onCreateAccount = { onOpenExternalUrl(ARCHIVE_SIGNUP_URL) },
            onSave = { email, password, onError ->
                onSaveArchive(email, password) { result ->
                    if (result.isSuccess) showArchiveDialog = false
                    else onError(result.exceptionOrNull()?.message ?: "No se pudo conectar.")
                }
            }
        )
    }

    if (showScreenScraperDialog) {
        ScreenScraperDialog(
            initialDevId = state.screenScraperDevId,
            initialUser = state.screenScraperUsername,
            busy = state.settingsBusy,
            onDismiss = { showScreenScraperDialog = false },
            onCreateAccount = { onOpenExternalUrl(SCREENSCRAPER_SIGNUP_URL) },
            onSave = { creds, onError ->
                onSaveScreenScraper(creds) { result ->
                    if (result.isSuccess) showScreenScraperDialog = false
                    else onError(result.exceptionOrNull()?.message ?: "No se pudo verificar ScreenScraper.")
                }
            }
        )
    }

    if (showTgdbDialog) {
        TheGamesDbDialog(
            onDismiss = { showTgdbDialog = false },
            onCreateAccount = { onOpenExternalUrl(THEGAMESDB_SIGNUP_URL) },
            onSave = { key ->
                onSaveTheGamesDbKey(key)
                showTgdbDialog = false
            }
        )
    }

    if (showPs2EmulatorDialog) {
        AlertDialog(
            onDismissRequest = { showPs2EmulatorDialog = false },
            title = { Text("Emulador de PlayStation 2") },
            text = {
                Column {
                    Ps2Emulator.entries.forEach { emulator ->
                        TextButton(onClick = {
                            onSetPs2Emulator(emulator)
                            showPs2EmulatorDialog = false
                        }) {
                            Text(emulator.label + if (emulator == state.ps2Emulator) " ✓" else "")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPs2EmulatorDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showSwitchSetupDialog) {
        AlertDialog(
            onDismissRequest = { showSwitchSetupDialog = false },
            containerColor = BgCard,
            title = {
                Column {
                    Text("NINTENDO SWITCH · CLOUDFLARE R2", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Archivos de configuración Switch", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Descarga estos archivos directo a la carpeta Descargas de tu Android para seleccionarlos fácilmente desde Eden:",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onInstallSwitchEmulator,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("1. Descargar Eden APK (23,8 MB)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/prod.keys") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("2. Descargar prod.keys", color = NeonCyan, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/title.keys") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("3. Descargar title.keys (opcional)", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/firmware.zip") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("4. Descargar Firmware 22.5.0.zip (325 MB)", color = NeonCyan, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/turnip_driver.zip") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("5. Descargar Mesa Turnip v26.0.0-R8 (3,3 MB)", color = NeonEmerald, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSwitchSetupDialog = false }) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        )
    }

    if (showWiiUSetupDialog) {
        AlertDialog(
            onDismissRequest = { showWiiUSetupDialog = false },
            containerColor = BgCard,
            title = {
                Column {
                    Text("NINTENDO WII U · CLOUDFLARE R2", color = NeonMagenta, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Archivos de configuración Wii U", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Descarga estos archivos directo a tu Android si prefieres instalar Cemu o las claves manualmente:",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onInstallWiiUEmulator,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color(0xFF052418))
                    ) {
                        Text("1. Descargar Cemu APK (31,6 MB)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/keys.txt") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("2. Descargar keys.txt (439 KB)", color = NeonCyan, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/otp.bin") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("3. Descargar otp.bin (1 KB)", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/seeprom.bin") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("4. Descargar seeprom.bin (512 B)", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/Wii%20U/shareddata.bin") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("5. Descargar shareddata.bin (32 MB)", color = NeonCyan, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onOpenExternalUrl("https://pub-e9749ef4f3cc4f61b25e73a026b3d9b5.r2.dev/bios/switch/turnip_driver.zip") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("6. Descargar Mesa Turnip v26.0.0-R8 (3,3 MB)", color = NeonEmerald, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWiiUSetupDialog = false }) {
                    Text("Cerrar", color = TextSecondary)
                }
            }
        )
    }
}

private const val ARCHIVE_SIGNUP_URL = "https://archive.org/signup"
private const val SCREENSCRAPER_SIGNUP_URL = "https://www.screenscraper.fr/membreinscription.php"
private const val THEGAMESDB_SIGNUP_URL = "https://thegamesdb.net/register.php"

@Composable
private fun BugReportDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, (Boolean) -> Unit) -> Unit
) {
    var console by remember { mutableStateOf("") }
    var game by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("Reportar un problema") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (sent) {
                    Text("Reporte enviado. Gracias por ayudarnos a mejorar.")
                } else {
                    Text("Se enviarán el dispositivo, la versión y los datos escritos aquí, incluso si las estadísticas están desactivadas. No incluyas contraseñas ni datos personales.")
                    OutlinedTextField(
                        value = console, onValueChange = { console = it.take(64) },
                        label = { Text("Consola (obligatorio)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !sending
                    )
                    OutlinedTextField(
                        value = game, onValueChange = { game = it.take(120) },
                        label = { Text("Juego (obligatorio)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !sending
                    )
                    OutlinedTextField(
                        value = description, onValueChange = { description = it.take(2000) },
                        label = { Text("Descripción (obligatorio)") },
                        modifier = Modifier.fillMaxWidth(), enabled = !sending, minLines = 3
                    )
                    if (error) Text("No se pudo enviar. Comprueba tu conexión e inténtalo nuevamente.", color = ErrorCoral)
                }
            }
        },
        confirmButton = {
            if (sent) {
                TextButton(onClick = onDismiss) { Text("Cerrar") }
            } else {
                TextButton(
                    enabled = !sending && console.isNotBlank() && game.isNotBlank() && description.isNotBlank(),
                    onClick = {
                        sending = true
                        error = false
                        onSubmit(console, game, description) { success ->
                            sending = false
                            sent = success
                            error = !success
                        }
                    }
                ) { Text(if (sending) "Enviando…" else "Enviar") }
            }
        },
        dismissButton = {
            if (!sent) TextButton(onClick = onDismiss, enabled = !sending) { Text("Cancelar") }
        }
    )
}

@Composable
private fun AccountDetailsDialog(
    client: AccountsClient,
    access: LicenseAccess,
    onDismiss: () -> Unit,
    onSignOut: () -> Unit,
    onAdmin: () -> Unit
) {
    val user = client.currentUser
    val name = if (access.owner) "Vickymian" else user?.displayName?.takeIf { it.isNotBlank() } ?: "No configurado"
    val device = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifBlank { "Android" }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = { Text(if (access.trial) "Prueba gratuita" else "Mi cuenta", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!access.trial) {
                    Text("Usuario: $name", color = TextPrimary)
                    Text("Correo: ${user?.email.orEmpty()}", color = TextPrimary)
                    Text("Correo verificado: ${if (user?.isEmailVerified == true) "Sí" else "No"}", color = TextSecondary)
                }
                Text("Dispositivo: $device", color = TextSecondary)
                if (!access.trial) Text("Recuérdame: ${if (client.isSessionRemembered) "Activado" else "Desactivado"}", color = TextSecondary)
                Text(
                    if (access.owner) "Propietario · acceso sin límite de dispositivos ni vencimiento sin conexión."
                    else "Acceso sin conexión hasta: ${access.expiresAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "No disponible"}",
                    color = NeonCyan
                )
                if (access.owner) TextButton(onClick = onAdmin) { Text("Administrar usuarios") }
                TextButton(onClick = onSignOut) {
                    Text(if (access.trial) "Iniciar sesión o crear cuenta" else "Cerrar sesión", color = ErrorCoral)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    subtitleColor: Color = NeonCyan,
    description: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = BgCard,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = subtitleColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(description, color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onPrimary,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
                ) {
                    Text(primaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    OutlinedButton(onClick = onSecondary, border = BorderStroke(1.dp, BorderSubtle)) {
                        Text(secondaryLabel, color = TextPrimary, fontSize = 12.sp)
                    }
                }
                if (tertiaryLabel != null && onTertiary != null) {
                    OutlinedButton(onClick = onTertiary, border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.65f))) {
                        Text(tertiaryLabel, color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveDialog(
    initialEmail: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreateAccount: () -> Unit,
    onSave: (String, String, (String) -> Unit) -> Unit
) {
    var email by remember { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = { Text("Conectar Archive.org", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Correo") }, singleLine = true)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Contraseña") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                TextButton(onClick = onCreateAccount) {
                    Text("Crear cuenta gratis", color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (error.isNotEmpty()) Text(error, color = ErrorCoral, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(email, password) { error = it } },
                enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text(if (busy) "Verificando…" else "Conectar y cifrar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
        }
    )
}

@Composable
private fun ScreenScraperDialog(
    initialDevId: String,
    initialUser: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreateAccount: () -> Unit,
    onSave: (ScreenScraperCredentials, (String) -> Unit) -> Unit
) {
    var devId by remember { mutableStateOf(initialDevId) }
    var devPass by remember { mutableStateOf("") }
    var user by remember { mutableStateOf(initialUser) }
    var userPass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = { Text("Configurar ScreenScraper", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = devId, onValueChange = { devId = it }, label = { Text("Dev ID") }, singleLine = true)
                OutlinedTextField(
                    value = devPass,
                    onValueChange = { devPass = it },
                    label = { Text("Dev Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Usuario (opcional)") }, singleLine = true)
                OutlinedTextField(
                    value = userPass,
                    onValueChange = { userPass = it },
                    label = { Text("Contraseña usuario (opcional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                TextButton(onClick = onCreateAccount) {
                    Text("Crear cuenta gratis", color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (error.isNotEmpty()) Text(error, color = ErrorCoral, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(ScreenScraperCredentials(devId, devPass, user, userPass)) { error = it }
                },
                enabled = !busy && devId.isNotBlank() && devPass.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text(if (busy) "Verificando…" else "Guardar cifrado", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
        }
    )
}

@Composable
private fun TheGamesDbDialog(
    onDismiss: () -> Unit,
    onCreateAccount: () -> Unit,
    onSave: (String) -> Unit
) {
    var apiKey by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgCard,
        title = { Text("API key de TheGamesDB", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                TextButton(onClick = onCreateAccount) {
                    Text("Crear cuenta gratis", color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(apiKey) },
                enabled = apiKey.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041320))
            ) {
                Text("Guardar clave", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
        }
    )
}
