package com.dataspace.syncds.monitor.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dataspace.syncds.monitor.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(NotificationManager::class.java) ?: return
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_OFFLINE,
                    "Offline Devices",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "Alerts when a Sync DS peer disconnects." },
                NotificationChannel(
                    CHANNEL_CONFLICTS,
                    "File Conflicts",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "Alerts when .sync-conflict files appear." },
                NotificationChannel(
                    CHANNEL_HEALTH,
                    "Health Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "Alerts when Sync Health drops below threshold." },
            )
            channels.forEach { mgr.createNotificationChannel(it) }
        }
    }

    fun showAlert(
        serverId: String,
        alertType: String,
        serverName: String,
        title: String,
        message: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannels()
        val channelId = when (alertType) {
            "OFFLINE_DEVICE" -> CHANNEL_OFFLINE
            "NEW_CONFLICT" -> CHANNEL_CONFLICTS
            else -> CHANNEL_HEALTH
        }
        val targetRoute = when (alertType) {
            "OFFLINE_DEVICE" -> "devices"
            else -> "issues"
        }
        val notifId = (serverId + ":" + alertType).hashCode()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ROUTE, targetRoute)
        }
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("$serverName: $title")
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(pi)

        when (alertType) {
            "HEALTH_DROP" -> {
                builder.addAction(
                    android.R.drawable.ic_menu_manage,
                    "إصلاح الكل",
                    actionPendingIntent(NotificationActionReceiver.ACTION_FIX_ALL, serverId, notifId),
                )
            }
            "OFFLINE_DEVICE" -> {
                builder.addAction(
                    android.R.drawable.ic_popup_sync,
                    "مزامنة عاجلة",
                    actionPendingIntent(NotificationActionReceiver.ACTION_URGENT_PING, serverId, notifId),
                )
            }
            "NEW_CONFLICT" -> {
                builder.addAction(
                    android.R.drawable.ic_menu_view,
                    "تأكيد القراءة",
                    actionPendingIntent(NotificationActionReceiver.ACTION_ACK_ALERTS, serverId, notifId),
                )
            }
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    private fun actionPendingIntent(action: String, serverId: String, notifId: Int): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_SERVER_ID, serverId)
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            (action + ":" + notifId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_OFFLINE = "offline_devices"
        const val CHANNEL_CONFLICTS = "conflicts"
        const val CHANNEL_HEALTH = "health_alerts"
        const val EXTRA_ROUTE = "extra_route"
    }
}
