package com.vickymianbox.rommanager

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.ui.MainViewModel
import com.vickymianbox.rommanager.ui.VickymianBoxApp
import com.vickymianbox.rommanager.ui.theme.VickymianBoxTheme
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            viewModel.setDownloadFolderUri(uri)
        }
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
                    onPickFolderForDownload = { initialUri -> downloadFolderPicker.launch(initialUri) },
                    onOpenDownloadFolder = ::openDownloadFolder,
                    onInstallUpdateApk = ::installUpdateApk
                )
            }
        }
    }

    private fun installUpdateApk(apkPath: String) {
        val apkFile = File(apkPath)
        if (!apkFile.exists()) {
            Toast.makeText(this, "No se encontró el archivo APK descargado.", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                this,
                "Habilita 'Instalar apps desconocidas' para VickymianBox y vuelve a pulsar Instalar.",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(settingsIntent) }
            return
        }

        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(installIntent) }.onFailure { err ->
            Toast.makeText(this, "No se pudo abrir el instalador: ${err.message}", Toast.LENGTH_LONG).show()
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
