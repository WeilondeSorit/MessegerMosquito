package com.example.mssgr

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
import android.os.ResultReceiver
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps the active VoIP call process in the foreground while the app UI is not visible. */
class CallForegroundService : Service() {
    private var activePartner = ""
    private var callWakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START && intent?.action != ACTION_ENABLE_MEDIA_PROJECTION) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        intent.getStringExtra(EXTRA_PARTNER)?.let { activePartner = it }
        acquireCallWakeLock()
        val notification = buildNotification(activePartner)

        val wantsMediaProjection = intent.action == ACTION_ENABLE_MEDIA_PROJECTION
        @Suppress("DEPRECATION")
        val ready = intent.getParcelableExtra<ResultReceiver>(EXTRA_READY)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val microphone = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                val projection = if (wantsMediaProjection)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
                startForeground(NOTIFICATION_ID, notification, microphone or projection)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            ready?.send(1, null)
        } catch (failure: RuntimeException) {
            if (!wantsMediaProjection) throw failure
            ready?.send(0, null)
        }

        // The current WebRTC session is held in memory. Do not revive a stale
        // notification without that session if Android has already killed the process.
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        callWakeLock?.let { wakeLock ->
            if (wakeLock.isHeld) wakeLock.release()
        }
        callWakeLock = null
        stopForeground(true)
        super.onDestroy()
    }

    private fun acquireCallWakeLock() {
        if (callWakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        callWakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Mosquito:ActiveCall"
        ).apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun buildNotification(partner: String): Notification {
        val openCallIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_SHOW_CALL
            putExtra(EXTRA_PARTNER, partner)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callDescription = if (partner.isBlank()) {
            "Звонок продолжается"
        } else {
            "Разговор с $partner"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Mosquito · активный звонок")
            .setContentText(callDescription)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Активный звонок",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Показывает, что звонок Mosquito продолжается в фоне"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_SHOW_CALL = "com.example.mssgr.action.SHOW_CALL"
        const val EXTRA_PARTNER = "com.example.mssgr.extra.CALL_PARTNER"

        private const val ACTION_START = "com.example.mssgr.action.START_CALL_SERVICE"
        private const val EXTRA_READY = "projectionReady"
        private const val ACTION_ENABLE_MEDIA_PROJECTION = "com.example.mssgr.action.ENABLE_MEDIA_PROJECTION"
        private const val CHANNEL_ID = "mosquito_active_call"
        private const val NOTIFICATION_ID = 7301

        fun start(context: Context, partner: String) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PARTNER, partner)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun enableMediaProjection(context: Context, onReady: (Boolean) -> Unit) {
            val callback = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: android.os.Bundle?) {
                    onReady(resultCode == 1)
                }
            }
            val request = Intent(context, CallForegroundService::class.java)
                .setAction(ACTION_ENABLE_MEDIA_PROJECTION)
                .putExtra(EXTRA_READY, callback)
            if (context.startService(request) == null) onReady(false)
        }

        fun stop(context: Context) {
            context.applicationContext.stopService(
                Intent(context.applicationContext, CallForegroundService::class.java)
            )
        }
    }
}
