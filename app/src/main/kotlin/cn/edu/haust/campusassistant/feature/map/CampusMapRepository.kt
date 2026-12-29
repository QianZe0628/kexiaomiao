package cn.edu.haust.campusassistant.feature.map

import android.content.Context
import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class LoadedCampusGeoData(
    val campusId: MapCampusId,
    val centerLng: Double,
    val centerLat: Double,
    val campusJson: String,
    val waterJson: String,
    val greenJson: String,
    val surfacesJson: String,
    val roadsJson: String,
    val buildingsJson: String,
    val roofsJson: String,
    val labelsJson: String,
    val pois: List<CampusBuildingPoi>,
)

@Singleton
class CampusMapRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cache = ConcurrentHashMap<MapCampusId, LoadedCampusGeoData>()

    suspend fun loadCampus(campusId: MapCampusId): LoadedCampusGeoData = withContext(Dispatchers.IO) {
        cache[campusId]?.let { return@withContext it }
        val raw = context.assets.open(campusId.assetFile).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val center = root.optJSONArray("center")
        val centerLng = center?.optDouble(0, 112.4178) ?: 112.4178
        val centerLat = center?.optDouble(1, 34.6025) ?: 34.6025

        val buildingsObj = root.optJSONObject("buildings") ?: emptyCollection()
        val features = buildingsObj.optJSONArray("features") ?: JSONArray()
        val inCampusBuildingFeatures = JSONArray()
        val inCampusIds = HashSet<String>()
        val pois = mutableListOf<CampusBuildingPoi>()
        val labelFeatures = JSONArray()

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val props = feat.optJSONObject("properties") ?: continue
            val isContext = props.optBoolean("context", false)
            if (isContext) continue

            val id = props.optString("id", "b-$i")
            inCampusBuildingFeatures.put(feat)
            if (id.isNotEmpty()) inCampusIds.add(id)

            val name = props.optString("name", "").trim()
            val centerArr = props.optJSONArray("center")
            val lng = centerArr?.optDouble(0) ?: continue
            val lat = centerArr.optDouble(1)
            val category = props.optString("category", "other")
            val height = props.optDouble("height", 14.0)
            if (name.isNotEmpty()) {
                pois += CampusBuildingPoi(
                    id = id,
                    name = name,
                    category = category,
                    height = height,
                    lng = lng,
                    lat = lat,
                    campusId = campusId,
                    desc = props.optString("desc", ""),
                    badge = props.optString("badge", ""),
                )
                labelFeatures.put(
                    JSONObject().apply {
                        put("type", "Feature")
                        put("geometry", JSONObject().apply {
                            put("type", "Point")
                            put("coordinates", JSONArray().put(lng).put(lat))
                        })
                        put("properties", JSONObject().apply {
                            put("id", id)
                            put("name", name)
                            put("category", category)
                        })
                    },
                )
            }
        }

        val roofsObj = root.optJSONObject("roofs") ?: emptyCollection()
        val roofFeatures = roofsObj.optJSONArray("features") ?: JSONArray()
        val inCampusRoofFeatures = JSONArray()
        for (i in 0 until roofFeatures.length()) {
            val feat = roofFeatures.optJSONObject(i) ?: continue
            val rid = feat.optJSONObject("properties")?.optString("id", "").orEmpty()
            if (rid in inCampusIds) {
                inCampusRoofFeatures.put(feat)
            }
        }

        val filteredBuildingsObj = JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", inCampusBuildingFeatures)
        }
        val filteredRoofsObj = JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", inCampusRoofFeatures)
        }

        val extras = when (campusId) {
            MapCampusId.KAIYUAN -> CampusMapCatalog.kaiyuanExtraPois
            MapCampusId.XIYUAN -> CampusMapCatalog.xiyuanExtraPois
        }
        val extrasByName = extras.associateBy { it.name }
        val unique = pois.map { building ->
            val extra = extrasByName[building.name]
            if (extra == null) building else building.copy(
                desc = building.desc.ifBlank { extra.desc }, badge = building.badge.ifBlank { extra.badge },
            )
        }
        val names = unique.mapTo(hashSetOf()) { it.name }

        val labelsObj = JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", labelFeatures)
        }

        val loaded = LoadedCampusGeoData(
            campusId = campusId,
            centerLng = centerLng,
            centerLat = centerLat,
            campusJson = (root.optJSONObject("campus") ?: emptyCollection()).toString(),
            waterJson = (root.optJSONObject("water") ?: emptyCollection()).toString(),
            greenJson = (root.optJSONObject("green") ?: emptyCollection()).toString(),
            surfacesJson = (root.optJSONObject("surfaces") ?: emptyCollection()).toString(),
            roadsJson = (root.optJSONObject("roads") ?: emptyCollection()).toString(),
            buildingsJson = filteredBuildingsObj.toString(),
            roofsJson = filteredRoofsObj.toString(),
            labelsJson = labelsObj.toString(),
            pois = (unique + extras.filterNot { it.name in names }).sortedBy { it.name },
        )
        cache.putIfAbsent(campusId, loaded) ?: loaded
    }

    private fun emptyCollection(): JSONObject = JSONObject().apply {
        put("type", "FeatureCollection")
        put("features", JSONArray())
    }
}
