package cn.edu.haust.campusassistant

import cn.edu.haust.campusassistant.core.shortcuts.AppShortcutsManager
import cn.edu.haust.campusassistant.core.tiles.TileSnapshotReader

class ChargerStatusTileService : CampusTileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile(TileSnapshotReader.noChargerSnapshot) { TileSnapshotReader.readChargerTileSummary(this) }
    }

    override fun onClick() = openRoute(AppShortcutsManager.ROUTE_CHARGERS, 36_002)
}
