package com.vickymianbox.rommanager.emulator

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class InstalledStandaloneEmulator(
    val packageName: String,
    val displayName: String
)

sealed class StandaloneLaunchResult {
    data class Launched(val appName: String, val packageName: String) : StandaloneLaunchResult()
    data class NotInstalled(
        val consoleId: String,
        val appName: String,
        val installUrl: String,
        val isFromR2: Boolean = false,
        val candidatePackages: List<String>
    ) : StandaloneLaunchResult()
    data class Failed(val message: String) : StandaloneLaunchResult()
}

object StandaloneEmulatorLauncher {
    private const val ACTION_NFC_TECH_DISCOVERED = "android.nfc.action.TECH_DISCOVERED"

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    fun findInstalledPackage(context: Context, spec: AndroidRuntimeSpec): String? {
        val pm = context.packageManager
        for (pkg in spec.packageNames) {
            if (isPackageInstalled(pm, pkg)) return pkg
        }
        return null
    }

    fun detectInstalledEmulator(context: Context, spec: AndroidRuntimeSpec): InstalledStandaloneEmulator? {
        val pkg = findInstalledPackage(context, spec) ?: return null
        return InstalledStandaloneEmulator(
            packageName = pkg,
            displayName = friendlyEmulatorName(pkg, fallback = spec.appName)
        )
    }

    fun openEmulatorApp(context: Context, packageName: String): Boolean {
        if (isYuzuFamilyPackage(packageName)) {
            RomStreamProvider.grantSwitchTreeAccess(context, packageName)
        }
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openEmulatorAppInfo(context: Context, packageName: String): Boolean {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Comprueba rápidamente si el APK del emulador fue alojado en tu Cloudflare R2 (`r2ApkUrl`);
     * si devuelve HTTP 200 lo usa como descarga directa en 1 toque, y si no cae al enlace oficial.
     */
    suspend fun resolveBestInstallUrl(spec: AndroidRuntimeSpec): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        val r2Url = spec.r2ApkUrl.trim()
        if (r2Url.startsWith("https://")) {
            val availableOnR2 = runCatching {
                val req = Request.Builder().url(r2Url).head().build()
                probeClient.newCall(req).execute().use { resp -> resp.isSuccessful }
            }.getOrDefault(false)
            if (availableOnR2) {
                return@withContext r2Url to true
            }
        }
        spec.installUrl to false
    }

    fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun friendlyEmulatorName(packageName: String, fallback: String = "Emulador externo"): String {
        val pkg = packageName.lowercase()
        return when {
            pkg.startsWith("dev.eden.") -> "Eden"
            pkg.startsWith("org.citron.") -> "Citron"
            pkg.startsWith("org.sudachi.") -> "Sudachi"
            pkg.startsWith("org.yuzu.") -> "Yuzu"
            pkg.startsWith("org.nyushu.") -> "Nyushu"
            pkg.startsWith("org.uzuy.") -> "Uzuy"
            pkg.startsWith("org.kenjinx.") -> "Kenji-NX"
            pkg.startsWith("info.cemu.") -> "Cemu"
            pkg.startsWith("org.vita3k.") -> "Vita3K"
            else -> fallback.ifBlank { packageName }
        }
    }

    internal fun isCemuPackage(packageName: String): Boolean {
        return packageName.lowercase().startsWith("info.cemu.")
    }

    internal fun launchFlags(flags: Int, isCemu: Boolean, hasActivityContext: Boolean): Int {
        return if (isCemu && hasActivityContext) flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() else flags
    }

    internal fun isYuzuFamilyPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return pkg.startsWith("dev.eden.") ||
            pkg.startsWith("org.citron.") ||
            pkg.startsWith("org.sudachi.") ||
            pkg.startsWith("org.yuzu.") ||
            pkg.startsWith("org.nyushu.") ||
            pkg.startsWith("org.uzuy.")
    }

    internal fun candidateActivityClasses(installedPackage: String, spec: AndroidRuntimeSpec): List<String> {
        val pkg = installedPackage.lowercase()
        val ordered = linkedSetOf<String>()
        when {
            pkg.startsWith("org.citron.") -> {
                ordered.add("org.citron.citron_emu.activities.EmulationActivity")
                ordered.add("org.citron.emu.activities.EmulationActivity")
                ordered.add("org.yuzu.yuzu_emu.activities.EmulationActivity")
            }
            pkg.startsWith("org.sudachi.") -> {
                ordered.add("org.sudachi.sudachi_emu.activities.EmulationActivity")
                ordered.add("org.yuzu.yuzu_emu.activities.EmulationActivity")
            }
            pkg.startsWith("org.kenjinx.") -> {
                ordered.add("org.kenjinx.android.MainActivity")
            }
            isCemuPackage(pkg) -> {
                ordered.add("info.cemu.cemu.emulation.EmulationActivity")
            }
            isYuzuFamilyPackage(pkg) -> {
                ordered.add("org.yuzu.yuzu_emu.activities.EmulationActivity")
            }
        }
        if (spec.activityClass.isNotBlank()) {
            ordered.add(spec.activityClass)
        }
        return ordered.toList()
    }

    fun buildCandidateIntents(
        context: Context,
        romFile: File,
        originalSourceUri: String,
        originalFilename: String,
        sizeBytes: Long,
        extractedFromArchive: Boolean,
        spec: AndroidRuntimeSpec,
        installedPackage: String
    ): List<Intent> {
        // Usar nuestro propio RomStreamProvider (zero-copy, solo lectura) tanto para SAF content://
        // como para archivos locales/extraídos: Android SIEMPRE permite otorgar FLAG_GRANT_READ_URI_PERMISSION
        // sobre nuestro propio ContentProvider, evitando el SecurityException de ExternalStorageProvider
        // que hacía que Eden mostrara «¡No hay ningún juego ejecutable presente!».
        val effectiveFilename = if (extractedFromArchive) {
            romFile.name
        } else {
            originalFilename.ifBlank { romFile.name }
        }
        val effectiveSourceUri = if (!extractedFromArchive && originalSourceUri.startsWith("content://")) {
            originalSourceUri
        } else {
            romFile.toURI().toString()
        }

        val shareUri: Uri = runCatching {
            RomStreamProvider.registerTarget(
                context = context,
                sourceUri = effectiveSourceUri,
                filename = effectiveFilename,
                sizeBytes = sizeBytes
            )
        }.getOrElse {
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", romFile)
            }.getOrElse { Uri.fromFile(romFile) }
        }

        runCatching {
            context.grantUriPermission(installedPackage, shareUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (isYuzuFamilyPackage(installedPackage)) {
            RomStreamProvider.grantSwitchTreeAccess(context, installedPackage)
        }

        val intents = mutableListOf<Intent>()
        val launchTargetStr = if (shareUri.scheme == "content") shareUri.toString() else romFile.absolutePath
        val activities = candidateActivityClasses(installedPackage, spec)
        val isSwitchYuzuFamily = isYuzuFamilyPackage(installedPackage)
        val isCemu = isCemuPackage(installedPackage)
        val sharedClip = ClipData.newRawUri(effectiveFilename, shareUri)

        for (activityClass in activities) {
            if (isCemu) {
                // Cemu Android: EmulationActivity lee intent.extras["info.cemu.cemu.LaunchPath"] o intent.data
                // con ACTION_VIEW + content:// URI que termina en .wua/.wux/.wud/.wuhb/.rpx/.iso/.elf
                intents.add(
                    Intent(Intent.ACTION_VIEW).apply {
                        component = ComponentName(installedPackage, activityClass)
                        setDataAndType(shareUri, "*/*")
                        putExtra("info.cemu.cemu.LaunchPath", launchTargetStr)
                        clipData = sharedClip
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
            if (isSwitchYuzuFamily || installedPackage == "com.armsx2") {
                // 1. ACTION_VIEW con data URI directo + ClipData (asegura propagación de FLAG_GRANT_READ_URI_PERMISSION)
                intents.add(
                    Intent(Intent.ACTION_VIEW).apply {
                        component = ComponentName(installedPackage, activityClass)
                        data = shareUri
                        clipData = sharedClip
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                // 2. Fallback NFC TECH_DISCOVERED usado por ES-DE / Daijishō para forks Yuzu/Sudachi/Eden
                if (isSwitchYuzuFamily) intents.add(
                    Intent(ACTION_NFC_TECH_DISCOVERED).apply {
                        component = ComponentName(installedPackage, activityClass)
                        data = shareUri
                        clipData = sharedClip
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }

            // 3. Explícito con data + mimeType "*/*" (compatible con Dolphin/AetherSX2/Vita3K/Kenji-NX)
            intents.add(
                Intent(Intent.ACTION_VIEW).apply {
                    component = ComponentName(installedPackage, activityClass)
                    setDataAndType(shareUri, "*/*")
                    clipData = sharedClip
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (installedPackage.startsWith("org.dolphinemu.")) {
                        putExtra("AutoStartFile", launchTargetStr)
                    } else if (installedPackage.startsWith("xyz.aethersx2.")) {
                        putExtra("bootPath", launchTargetStr)
                    }
                }
            )
        }

        // 4. Implícito restringido al paquete (sin mimeType y luego con "*/*")
        intents.add(
            Intent(Intent.ACTION_VIEW).apply {
                `package` = installedPackage
                data = shareUri
                clipData = sharedClip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        intents.add(
            Intent(Intent.ACTION_VIEW).apply {
                `package` = installedPackage
                setDataAndType(shareUri, "*/*")
                clipData = sharedClip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        // 5. Último recurso: abrir la app del emulador directamente
        if (!installedPackage.startsWith("xyz.aethersx2.") && installedPackage != "com.armsx2") {
            context.packageManager.getLaunchIntentForPackage(installedPackage)?.let { fallbackLaunch ->
                fallbackLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                intents.add(fallbackLaunch)
            }
        }

        return intents
    }

    suspend fun launch(context: Context, plan: RomLaunchPlan): StandaloneLaunchResult {
        val runtime = plan.runtime
            ?: return StandaloneLaunchResult.Failed("Consola sin configuración standalone en systems-runtime.json.")
        val spec = runtime.spec.android
        val appName = spec.appName.ifBlank { "Emulador externo" }
        val installedPkg = findInstalledPackage(context, spec)
        if (installedPkg == null) {
            val (bestUrl, isFromR2) = if (runtime.canonicalId == "ps2") {
                if (!spec.r2ApkUrl.startsWith("https://")) {
                    return StandaloneLaunchResult.Failed("No hay una descarga R2 válida configurada para $appName.")
                }
                spec.r2ApkUrl to true
            } else {
                resolveBestInstallUrl(spec)
            }
            return StandaloneLaunchResult.NotInstalled(
                consoleId = runtime.canonicalId,
                appName = appName,
                installUrl = bestUrl,
                isFromR2 = isFromR2,
                candidatePackages = spec.packageNames
            )
        }

        val friendlyName = friendlyEmulatorName(installedPkg, fallback = appName)
        val candidates = buildCandidateIntents(
            context = context,
            romFile = plan.prepared.romFile,
            originalSourceUri = plan.entry.sourceUri,
            originalFilename = plan.entry.filename,
            sizeBytes = plan.prepared.sizeBytes.takeIf { it > 0L } ?: plan.entry.sizeBytes,
            extractedFromArchive = plan.prepared.extractedFromArchive,
            spec = spec,
            installedPackage = installedPkg
        )

        val pm = context.packageManager
        // Priorizar intents que Android confirme que resuelven una Activity exportada del emulador
        val resolvable = candidates.filter { intent ->
            runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
        }
        val orderedToTry = if (resolvable.isNotEmpty()) resolvable else candidates

        var lastError: Throwable? = null
        for (intent in orderedToTry) {
            val ok = runCatching {
                intent.flags = launchFlags(intent.flags, isCemuPackage(installedPkg), context is Activity)
                context.startActivity(intent)
                true
            }.onFailure { lastError = it }.getOrDefault(false)
            if (ok) {
                return StandaloneLaunchResult.Launched(appName = friendlyName, packageName = installedPkg)
            }
        }

        return StandaloneLaunchResult.Failed(
            "No se pudo abrir $friendlyName ($installedPkg): ${lastError?.message ?: "Intent no aceptado."}"
        )
    }
}
