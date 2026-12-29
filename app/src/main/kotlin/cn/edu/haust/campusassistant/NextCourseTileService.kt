package cn.edu.haust.campusassistant

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import cn.edu.haust.campusassistant.core.shortcuts.AppShortcutsManager
import cn.edu.haust.campusassistant.core.tiles.TileSnapshotReader
import cn.edu.haust.campusassistant.core.tiles.TileSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NextCourseTileService : CampusTileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile(TileSnapshotReader.noCourseSnapshot) { TileSnapshotReader.readNextCourseTileSummary(this) }
    }

    override fun onClick() = openRoute(AppShortcutsManager.ROUTE_SCHEDULE, 36_001)
}

abstract class CampusTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null

    internal fun refreshTile(fallback: TileSummary, read: () -> TileSummary) {
        refresh?.cancel()
        refresh = scope.launch {
            val summary = if (isLocked) fallback else withContext(Dispatchers.IO) {
                runCatching { read() }.getOrDefault(fallback)
            }
            val visible = if (isLocked) fallback else summary
            qsTile?.apply {
                label = visible.label
                if (Build.VERSION.SDK_INT >= 29) subtitle = visible.subtitle
                state = if (visible.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                updateTile()
            }
        }
    }

    internal fun openRoute(route: String, requestCode: Int) {
        val open = Runnable {
            val intent = AppShortcutsManager.routeIntent(this, route, action = Intent.ACTION_MAIN)
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(this, requestCode, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }

    override fun onStopListening() {
        refresh?.cancel()
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
