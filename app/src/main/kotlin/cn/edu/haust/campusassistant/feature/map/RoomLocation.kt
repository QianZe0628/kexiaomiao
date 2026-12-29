package cn.edu.haust.campusassistant.feature.map

import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId

internal fun campusForRoom(room: String, fallback: MapCampusId): MapCampusId = when {
    "西苑" in room || "南院" in room || "北院" in room -> MapCampusId.XIYUAN
    "开元" in room || "公教" in room || "工科" in room || "文科" in room -> MapCampusId.KAIYUAN
    else -> fallback
}

private val roomSuffix = Regex("""[-－—\s]\s*\d{2,4}.*$""")
private val campusPrefix = Regex("""^(?:开元|西苑)(?:校区)?(?:南院|北院)?\s*""")
private val buildingNumber = Regex("""\d+""")
private val roomCategories = setOf("teaching", "lab", "library", "sports", "admin")

internal fun roomBuilding(room: String): String =
    room.trim().replace(campusPrefix, "").replace(roomSuffix, "").trim()

internal fun resolveRoom(room: String, places: List<CampusBuildingPoi>): CampusBuildingPoi? {
    val building = roomBuilding(room)
    if (building.isBlank() || "景华" in building) return null
    val number = buildingNumber.find(building)?.value
    // 西苑 1、10、11 号楼不能互相命中。无楼号的笼统名称只在结果唯一时定位。
    val matches = places.filter { poi ->
        poi.category in roomCategories && poi.name.isNotBlank() &&
            buildingNumber.find(poi.name)?.value == number &&
            CampusMapCatalog.matchBuilding(building, listOf(poi)) != null
    }
    return matches.firstOrNull { it.name == building } ?: matches.singleOrNull()
}

internal fun resolveMapHint(hint: String, places: List<CampusBuildingPoi>): CampusBuildingPoi? {
    places.firstOrNull { it.name == hint }?.let { return it }
    resolveRoom(hint, places)?.let { return it }
    if (roomSuffix.containsMatchIn(hint) || "景华" in hint) return null
    // Non-academic entries can still point to a charger, dormitory or dining hall.
    return CampusMapCatalog.matchBuilding(hint, places.filter { it.category !in roomCategories && it.name.isNotBlank() })
}
