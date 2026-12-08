package com.dataspace.syncds.monitor.ui.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.dataspace.syncds.monitor.MainActivity
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import com.dataspace.syncds.monitor.ui.components.formatBytes
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

data class WidgetSnapshot(
    val serverName: String = "Sync DS",
    val healthScore: Int = 100,
    val onlineCount: Int = 0,
    val totalCount: Int = 0,
    val inBps: Long = 0L,
    val outBps: Long = 0L,
    val pathType: String = "LAN",
    val turboMode: String = "balanced",
)

object WidgetCache {
    private const val PREF = "syncds_widget_cache"

    fun save(context: Context, snap: WidgetSnapshot) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("serverName", snap.serverName)
            .putInt("healthScore", snap.healthScore)
            .putInt("onlineCount", snap.onlineCount)
            .putInt("totalCount", snap.totalCount)
            .putLong("inBps", snap.inBps)
            .putLong("outBps", snap.outBps)
            .putString("pathType", snap.pathType)
            .putString("turboMode", snap.turboMode)
            .apply()
    }

    fun load(context: Context): WidgetSnapshot {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return WidgetSnapshot(
            serverName = sp.getString("serverName", "Sync DS") ?: "Sync DS",
            healthScore = sp.getInt("healthScore", 0),
            onlineCount = sp.getInt("onlineCount", 0),
            totalCount = sp.getInt("totalCount", 0),
            inBps = sp.getLong("inBps", 0L),
            outBps = sp.getLong("outBps", 0L),
            pathType = sp.getString("pathType", "OFFLINE") ?: "OFFLINE",
            turboMode = sp.getString("turboMode", "balanced") ?: "balanced",
        )
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun repository(): MonitorRepository
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repo = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).repository()
        val srv = repo.getActiveServer() ?: return
        runCatching {
            val snap = repo.fetchDashboardSnapshot(srv)
            WidgetCache.save(
                context,
                WidgetSnapshot(
                    serverName = srv.name,
                    healthScore = snap.health.score,
                    onlineCount = snap.fleet.lanCount + snap.fleet.wanCount + snap.fleet.relayCount,
                    totalCount = snap.fleet.devices.size,
                    inBps = snap.connections.total.inbps,
                    outBps = snap.connections.total.outbps,
                    pathType = snap.activePathType.name,
                    turboMode = snap.turboMode.mode,
                ),
            )
        }
        SyncDsGlanceWidget().updateAll(context)
    }
}

class ToggleTurboWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repo = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).repository()
        val srv = repo.getActiveServer() ?: return
        val cur = WidgetCache.load(context)
        val nextMode = if (cur.turboMode == "turbo") "balanced" else "turbo"
        runCatching {
            repo.setTurboMode(srv, nextMode)
            WidgetCache.save(context, cur.copy(turboMode = nextMode))
        }
        SyncDsGlanceWidget().updateAll(context)
    }
}

class SyncDsGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetCache.load(context)
        provideContent {
            WidgetContent(context, snap)
        }
    }

    @Composable
    private fun WidgetContent(context: Context, snap: WidgetSnapshot) {
        val openApp = actionStartActivity(Intent(context, MainActivity::class.java))
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Color(0xFF0F172A))
                .cornerRadius(16.dp)
                .padding(12.dp)
                .clickable(openApp),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Text(
                    text = snap.serverName,
                    style = TextStyle(color = ColorProvider(Color.White), fontWeight = FontWeight.Bold, fontSize = 14.sp),
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    text = "${snap.pathType} • ${snap.healthScore}%",
                    style = TextStyle(
                        color = ColorProvider(if (snap.healthScore >= 75) Color(0xFF4ADE80) else Color(0xFFFBBF24)),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    ),
                )
            }
            Spacer(modifier = GlanceModifier.height(6.dp))
            Text(
                text = "Devices: ${snap.onlineCount}/${snap.totalCount}   ↓ ${formatBytes(snap.inBps)}/s   ↑ ${formatBytes(snap.outBps)}/s",
                style = TextStyle(color = ColorProvider(Color(0xFFCBD5E1)), fontSize = 11.sp),
            )
            Spacer(modifier = GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    text = "↻ Refresh",
                    modifier = GlanceModifier
                        .background(Color(0xFF1E293B))
                        .cornerRadius(8.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .clickable(actionRunCallback<RefreshWidgetAction>()),
                    style = TextStyle(color = ColorProvider(Color(0xFF38BDF8)), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Text(
                    text = if (snap.turboMode == "turbo") "⚡ Turbo: ON" else "⚡ Turbo: OFF",
                    modifier = GlanceModifier
                        .background(Color(if (snap.turboMode == "turbo") 0xFF0369A1 else 0xFF1E293B))
                        .cornerRadius(8.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .clickable(actionRunCallback<ToggleTurboWidgetAction>()),
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

class SyncDsGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SyncDsGlanceWidget()
}
