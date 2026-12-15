package com.odaq.maps.navigation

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
import androidx.core.app.NotificationCompat
import com.odaq.maps.MainActivity
import com.odaq.maps.OdaqMapsApplication
import com.odaq.maps.R

/**
 * F21: Foreground Service keeping GPS tracking, Bluetooth/device voice guidance, lock-screen turn card,
 * and Android Live Updates / Samsung One UI Now Bar compatible ongoing status active in background.
 * - Uses START_NOT_STICKY and terminates cleanly if restarted without an active trip.
 * - ACTION_STOP directly ends the Application-scoped NavigationSessionController even when Activity is destroyed.
 * - Does not hold an unconditional 6-hour PARTIAL_WAKE_LOCK (FOREGROUND_SERVICE_TYPE_LOCATION manages location delivery).
 */
class NavigationForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? OdaqMapsApplication
        when (intent?.action) {
            ACTION_STOP -> {
                app?.navigationSession?.terminateSession(
                    reason = "notification_stop",
                    stopLocationCompletely = true
                )
                sendBroadcast(Intent(BROADCAST_STOP_NAV).setPackage(packageName))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_INSTRUCTION) ?: getString(R.string.nav_notification_title)
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty()
                promoteToForeground(buildNotification(title, subtitle))
                return START_NOT_STICKY
            }
            else -> {
                // Process restart with null/unknown intent: restore notification if an active trip exists, else stop cleanly
                val trip = app?.navigationSession?.activeTrip?.value
                if (trip != null) {
                    val instruction = trip.route.maneuvers.getOrNull(trip.currentManeuverIndex)?.instruction
                        ?: getString(R.string.nav_notification_title)
                    promoteToForeground(buildNotification(instruction, trip.destination.name))
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NavigationForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_odaq_mark)
            .setColor(0xFF055BFF.toInt())
            .setColorized(false)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSubText("ODAQ MAPS")
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.nav_stop_action), stopIntent)

        // Opt into Android 16+ Live Updates / Samsung One UI 7+ Now Bar promoted ongoing status when supported
        runCatching {
            val method = builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
            method.invoke(builder, true)
        }

        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.nav_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.nav_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "odaq_active_navigation"
        const val NOTIFICATION_ID = 4201
        const val ACTION_UPDATE = "com.odaq.maps.action.UPDATE_NAV"
        const val ACTION_STOP = "com.odaq.maps.action.STOP_NAV"
        const val BROADCAST_STOP_NAV = "com.odaq.maps.broadcast.STOP_NAV"
        const val EXTRA_INSTRUCTION = "extra_instruction"
        const val EXTRA_SUBTITLE = "extra_subtitle"

        fun updateNotification(context: Context, instruction: String, subtitle: String) {
            val intent = Intent(context, NavigationForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_INSTRUCTION, instruction)
                putExtra(EXTRA_SUBTITLE, subtitle)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stopService(context: Context) {
            runCatching {
                context.stopService(Intent(context, NavigationForegroundService::class.java))
            }
        }
    }
}
