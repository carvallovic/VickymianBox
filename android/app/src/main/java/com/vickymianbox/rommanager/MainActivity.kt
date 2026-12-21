package com.vickymianbox.rommanager

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.emulator.RomLaunchPlan
import com.vickymianbox.rommanager.player.PlayerActivity
import com.vickymianbox.rommanager.ui.MainViewModel
import com.vickymianbox.rommanager.ui.VickymianBoxApp
import com.vickymianbox.rommanager.ui.theme.VickymianBoxTheme
import com.vickymianbox.rommanager.update.UpdateRepository

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.setDownloadFolderUri(uri)
        }
    }

    private val localRomsFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.setLocalRomsFolderUri(uri)
        }
    }

    private val biosFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.completeImportBios(uri)
    }

    private val downloadFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        }
        viewModel.confirmDownloadWithFolder(uri)
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        setContent {
            VickymianBoxTheme {
                VickymianBoxApp(
                    viewModel = viewModel,
                    onPickDownloadFolder = { folderPicker.launch(null) },
                    onPickLocalRomsFolder = { localRomsFolderPicker.launch(null) },
                    onPickBiosFile = { biosFilePicker.launch(arrayOf("*/*")) },
                    onPickFolderForDownload = { initialUri -> downloadFolderPicker.launch(initialUri) },
                    onOpenDownloadFolder = ::openDownloadFolder,
                    onLaunchLibretroPlayer = ::launchLibretroPlayer,
                    onOpenExternalUrl = ::openExternalBrowserUrl,
                    onOpenUpdateUrl = ::openUpdateUrlInBrowser
                )
            }
        }
    }

    private fun launchLibretroPlayer(plan: RomLaunchPlan) {
        val app = application as VickymianBoxApplication
        val coreLib = plan.runtime?.spec?.android?.coreLibrary.orEmpty()
        if (coreLib.isBlank()) {
            Toast.makeText(this, "Esta consola no tiene un core Libretro asignado.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = PlayerActivity.createIntent(
            context = this,
            romPath = plan.prepared.romFile.absolutePath,
            consoleId = plan.entry.consoleId,
            gameTitle = plan.entry.title,
            coreLibrary = coreLib,
            fallbackCoreLibrary = plan.runtime?.spec?.android?.fallbackCoreLibrary.orEmpty(),
            biosDir = plan.biosDir.absolutePath,
            savesDir = plan.savesDir.absolutePath,
            statesDir = plan.statesDir.absolutePath,
            logsDir = app.storageLayout.logsDir.absolutePath
        )
        startActivity(intent)
    }

    private fun openExternalBrowserUrl(url: String) {
        if (!url.startsWith("https://")) return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { err ->
            Toast.makeText(this, "No se pudo abrir el enlace: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openUpdateUrlInBrowser(url: String) {
        val app = application as VickymianBoxApplication
        val result = runCatching {
            UpdateRepository.validateTrustedHttpsUrl(url, app.updateRepository.trustedHost())
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(browserIntent)
        }
        result.onFailure { err ->
            Toast.makeText(
                this,
                "No se pudo abrir la descarga en el navegador: ${err.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openDownloadFolder(record: DownloadRecord) {
        val app = application as VickymianBoxApplication
        val savedTreeUri = record.targetTreeUri.ifBlank { app.prefsStore.getDownloadTreeUri().orEmpty() }

        val candidateIntents = buildList {
            // 1. Si el usuario eligió una carpeta SAF personalizada, abrir exactamente ese árbol
            if (!savedTreeUri.isNullOrBlank()) {
                val treeUri = Uri.parse(savedTreeUri)
                val docUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri)
                    )
                }.getOrDefault(treeUri)
                add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }

            // 2. Carpeta predeterminada Descargas/VickymianBox en DocumentsUI / gestor de archivos
            val defaultFolderUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download/VickymianBox"
            )
            add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(defaultFolderUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })

            // 3. Fallback universal: abrir la app de Descargas del sistema
            add(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }

        for (intent in candidateIntents) {
            val launched = runCatching {
                startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }

        val location = record.destinationDisplay.ifBlank { "Descargas/VickymianBox" }
        Toast.makeText(this, "Guardado en: $location", Toast.LENGTH_LONG).show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
