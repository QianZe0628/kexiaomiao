package cn.edu.haust.campusassistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cn.edu.haust.campusassistant.feature.chargers.ChargeLiveIslandController

class ChargeLiveActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ChargeLiveIslandController.ACTION_STOP_LIVE -> ChargeLiveIslandController.stop(context)
            ChargeLiveIslandController.ACTION_REFRESH_LIVE -> {
                if (ChargeLiveIslandController.loadTarget(context) != null) {
                    val svc = Intent(context, ChargeLiveIslandService::class.java)
                        .setAction(ChargeLiveIslandService.ACTION_REFRESH)
                    runCatching { ContextCompat.startForegroundService(context, svc) }
                }
            }
        }
    }
}
