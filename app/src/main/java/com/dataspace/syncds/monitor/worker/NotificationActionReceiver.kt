package com.dataspace.syncds.monitor.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.dataspace.syncds.monitor.data.local.AlertHistoryDao
import com.dataspace.syncds.monitor.data.local.ServerProfileDao
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {

    @Inject lateinit var serverDao: ServerProfileDao
    @Inject lateinit var alertDao: AlertHistoryDao
    @Inject lateinit var repository: MonitorRepository

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val serverId = intent.getStringExtra(EXTRA_SERVER_ID).orEmpty()
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val srv = serverDao.getAllOnce().firstOrNull { it.id == serverId } ?: serverDao.getActive()
                when (action) {
                    ACTION_FIX_ALL -> if (srv != null) {
                        runCatching { repository.runConnectionDoctor(srv) }
                    }
                    ACTION_URGENT_PING -> if (srv != null) {
                        runCatching { repository.sendUrgentSyncPing(srv, "", "Urgent sync requested from notification") }
                    }
                    ACTION_ACK_ALERTS -> {
                        runCatching { alertDao.acknowledgeAll() }
                    }
                }
                if (notifId != 0) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIX_ALL = "com.dataspace.syncds.monitor.ACTION_FIX_ALL"
        const val ACTION_URGENT_PING = "com.dataspace.syncds.monitor.ACTION_URGENT_PING"
        const val ACTION_ACK_ALERTS = "com.dataspace.syncds.monitor.ACTION_ACK_ALERTS"
        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}
