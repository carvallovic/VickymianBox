package com.vickymianbox.rommanager.emulator

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

sealed class StandaloneLaunchResult {
    data class Launched(val appName: String, val packageName: String) : StandaloneLaunchResult()
    data class NotInstalled(
        val appName: String,
        val installUrl: String,
        val candidatePackages: List<String>
    ) : StandaloneLaunchResult()
    data class Failed(val message: String) : StandaloneLaunchResult()
}

object StandaloneEmulatorLauncher {
    fun findInstalledPackage(context: Context, spec: AndroidRuntimeSpec): String? {
        val pm = context.packageManager
        for (pkg in spec.packageNames) {
            if (isPackageInstalled(pm, pkg)) return pkg
        }
        return null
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

    fun buildCandidateIntents(
        context: Context,
        romFile: File,
        originalSourceUri: String,
        spec: AndroidRuntimeSpec,
        installedPackage: String
    ): List<Intent> {
        val shareUri: Uri = if (originalSourceUri.startsWith("content://") && romFile.parentFile?.name?.length != 24) {
            Uri.parse(originalSourceUri)
        } else {
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", romFile)
            }.getOrElse { Uri.fromFile(romFile) }
        }
        runCatching {
            context.grantUriPermission(installedPackage, shareUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val intents = mutableListOf<Intent>()
        val launchTargetStr = if (shareUri.scheme == "content") shareUri.toString() else romFile.absolutePath

        if (spec.activityClass.isNotBlank()) {
            val explicit = Intent(Intent.ACTION_VIEW).apply {
                component = ComponentName(installedPackage, spec.activityClass)
                setDataAndType(shareUri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                if (installedPackage.startsWith("org.dolphinemu.")) {
                    putExtra("AutoStartFile", launchTargetStr)
                } else if (installedPackage.startsWith("xyz.aethersx2.")) {
                    putExtra("bootPath", launchTargetStr)
                }
            }
            intents.add(explicit)
        }

        intents.add(
            Intent(Intent.ACTION_VIEW).apply {
                `package` = installedPackage
                setDataAndType(shareUri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        context.packageManager.getLaunchIntentForPackage(installedPackage)?.let { fallbackLaunch ->
            fallbackLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intents.add(fallbackLaunch)
        }

        return intents
    }

    fun launch(context: Context, plan: RomLaunchPlan): StandaloneLaunchResult {
        val runtime = plan.runtime
            ?: return StandaloneLaunchResult.Failed("Consola sin configuración standalone en systems-runtime.json.")
        val spec = runtime.spec.android
        val appName = spec.appName.ifBlank { "Emulador externo" }
        val installedPkg = findInstalledPackage(context, spec)
            ?: return StandaloneLaunchResult.NotInstalled(
                appName = appName,
                installUrl = spec.installUrl,
                candidatePackages = spec.packageNames
            )

        val candidates = buildCandidateIntents(
            context = context,
            romFile = plan.prepared.romFile,
            originalSourceUri = plan.entry.sourceUri,
            spec = spec,
            installedPackage = installedPkg
        )

        var lastError: Throwable? = null
        for (intent in candidates) {
            val ok = runCatching {
                context.startActivity(intent)
                true
            }.onFailure { lastError = it }.getOrDefault(false)
            if (ok) {
                return StandaloneLaunchResult.Launched(appName = appName, packageName = installedPkg)
            }
        }

        return StandaloneLaunchResult.Failed(
            "No se pudo abrir $appName ($installedPkg): ${lastError?.message ?: "Intent no aceptado."}"
        )
    }
}
