package com.audiocraft.studio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class GenerationService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "OmniCraft Studio"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Generating in background..."
                acquireWakeLock()
                val notif = buildProgressNotification(title, text, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(ONGOING_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(ONGOING_ID, notif)
                }
            }
            ACTION_PROGRESS -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "OmniCraft Studio"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Generating..."
                val pct = intent.getIntExtra(EXTRA_PROGRESS, 0)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(ONGOING_ID, buildProgressNotification(title, text, pct))
            }
            ACTION_COMPLETE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Generation Ready!"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Your file is ready in OmniCraft Studio."
                val notifyUser = intent.getBooleanExtra(EXTRA_NOTIFY, true)
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (notifyUser) {
                    postReadyNotification(this, title, text)
                }
                stopSelf()
            }
            ACTION_STOP -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OmniCraftStudio::GenerationWakeLock").apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun buildProgressNotification(title: String, text: String, progress: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setContentIntent(openIntent)
            .build()
    }

    companion object {
        const val CHANNEL_PROGRESS = "omnicraft_progress"
        const val CHANNEL_READY = "omnicraft_ready"
        private const val ONGOING_ID = 7001
        private const val READY_ID = 7002

        const val ACTION_START = "com.audiocraft.studio.GEN_START"
        const val ACTION_PROGRESS = "com.audiocraft.studio.GEN_PROGRESS"
        const val ACTION_COMPLETE = "com.audiocraft.studio.GEN_COMPLETE"
        const val ACTION_STOP = "com.audiocraft.studio.GEN_STOP"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_PROGRESS = "extra_progress"
        const val EXTRA_NOTIFY = "extra_notify"

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val progChannel = NotificationChannel(
                    CHANNEL_PROGRESS,
                    "Background Generation",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while OmniCraft Studio generates audio or video in the background."
                }
                val readyChannel = NotificationChannel(
                    CHANNEL_READY,
                    "Completed Audio & Video Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts you when your audio or video is finished and ready."
                }
                nm.createNotificationChannel(progChannel)
                nm.createNotificationChannel(readyChannel)
            }
        }

        fun start(context: Context, title: String, text: String) {
            val i = Intent(context, GenerationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun updateProgress(context: Context, title: String, text: String, progress: Int) {
            val i = Intent(context, GenerationService::class.java).apply {
                action = ACTION_PROGRESS
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_PROGRESS, progress)
            }
            context.startService(i)
        }

        fun complete(context: Context, title: String, text: String, notifyUser: Boolean) {
            val i = Intent(context, GenerationService::class.java).apply {
                action = ACTION_COMPLETE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_NOTIFY, notifyUser)
            }
            context.startService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, GenerationService::class.java).apply {
                action = ACTION_STOP
            })
        }

        fun postReadyNotification(context: Context, title: String, body: String) {
            ensureChannels(context)
            val openIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_READY)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(READY_ID, notif)
        }
    }
}