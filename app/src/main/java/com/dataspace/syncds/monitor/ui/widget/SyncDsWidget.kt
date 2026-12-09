package com.dataspace.syncds.monitor.ui.widget

import android.content.Context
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
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.data.repository.DashboardSnapshot
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import com.dataspace.syncds.monitor.ui.components.formatBytes
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun repository(): MonitorRepository
}

class SyncDsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SyncDsWidget()
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        SyncDsWidget().update(context, glanceId)
    }
}

class SyncDsWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java).repository()
        val snap = runCatching { repo.fetchDashboard() }.getOrNull()
        provideContent {
            WidgetContent(snap)
        }
    }

    @Composable
    private fun WidgetContent(snap: DashboardSnapshot?) {
        val bg = ColorProvider(Color(0xFF14171C))
        val textPrimary = ColorProvider(Color(0xFFF1F3F5))
        val textMuted = ColorProvider(Color(0xFF939CA8))
        val accent = ColorProvider(Color(0xFF3B82F6))

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bg)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = snap?.serverName ?: "Sync DS",
                    style = TextStyle(color = textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    text = when (snap?.pathKind) {
                        PathKind.LAN -> "LAN"
                        PathKind.WAN -> "WAN"
                        null -> "--"
                    },
                    style = TextStyle(color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                )
            }
            Spacer(modifier = GlanceModifier.height(6.dp))
            Text(
                text = if (snap != null) "الصحة ${snap.healthScore}% · الأجهزة ${snap.connectedDevices}/${snap.totalDevices}" else "غير متصل",
                style = TextStyle(color = textMuted, fontSize = 12.sp),
            )
            if (snap != null) {
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    text = "↓ ${formatBytes(snap.inBytesTotal)}  ↑ ${formatBytes(snap.outBytesTotal)}",
                    style = TextStyle(color = textMuted, fontSize = 11.sp),
                )
            }
            Spacer(modifier = GlanceModifier.height(8.dp))
            Text(
                text = "تحديث ↻",
                style = TextStyle(color = accent, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>()),
            )
        }
    }
}
