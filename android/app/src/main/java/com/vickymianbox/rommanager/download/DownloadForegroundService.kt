package com.vickymianbox.rommanager.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.vickymianbox.rommanager.MainActivity
import com.vickymianbox.rommanager.R
import com.vickymianbox.rommanager.VickymianBoxApplication
import com.vickymianbox.rommanager.data.DownloadRecord
import com.vickymianbox.rommanager.data.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as VickymianBoxApplication
        val initialActive = app.downloadRepository.downloads.value.filter { it.isActive }
        val notification = buildNotification(initialActive)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                val nm = getSystemService(NotificationManager::class.java)
                app.downloadRepository.downloads.collectLatest { list ->
                    val active = list.filter { it.isActive }
                    if (active.isEmpty()) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        nm.notify(NOTIFICATION_ID, buildNotification(active))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Descargas de juegos",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Muestra el progreso de las descargas activas en segundo plano."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(active: List<DownloadRecord>): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val primary = active.firstOrNull { it.status == DownloadStatus.DOWNLOADING } ?: active.firstOrNull()
        val title = when {
            primary == null -> "Preparando descarga…"
            active.size == 1 -> primary.name
            else -> "${primary.name} (+${active.size - 1} más)"
        }
        val text = if (primary != null) {
            val parts = buildList {
                add("${formatBytesShort(primary.downloadedBytes)} / ${if (primary.totalBytes > 0) formatBytesShort(primary.totalBytes) else "?"}")
                if (primary.stalled) {
                    add("Esperando servidor…")
                } else {
                    if (primary.downloadSpeed > 0) add("${formatBytesShort(primary.downloadSpeed)}/s")
                    primary.etaSeconds?.takeIf { it > 0 }?.let { add("~${formatEtaShort(it)}") }
                }
            }
            parts.joinToString(" · ")
        } else {
            "Descargando en segundo plano"
        }

        val indeterminate = primary == null || primary.totalBytes <= 0L
        val progress = primary?.progressPercent ?: 0

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "vickymianbox_downloads"
        private const val NOTIFICATION_ID = 4201

        private fun formatBytesShort(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB")
            var value = bytes.toDouble()
            var idx = 0
            while (value >= 1024.0 && idx < units.lastIndex) {
                value /= 1024.0
                idx += 1
            }
            return if (idx == 0) "${value.toLong()} B" else "%.1f %s".format(value, units[idx])
        }

        private fun formatEtaShort(totalSec: Long): String {
            val s = totalSec.coerceAtLeast(1L)
            if (s < 60L) return "${s}s"
            val m = s / 60L
            val rs = s % 60L
            if (m < 60L) return if (rs > 0) "${m}m ${rs}s" else "${m}m"
            val h = m / 60L
            val rm = m % 60L
            return if (rm > 0) "${h}h ${rm}m" else "${h}h"
        }
    }
}
