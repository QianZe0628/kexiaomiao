package cn.edu.haust.campusassistant.feature.home

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.core.location.LocationListenerCompat
import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

@Stable
internal class HomeSheetMotion(
    private val height: Float,
    private val scope: CoroutineScope,
    initiallyOpen: Boolean,
) {
    var offset by mutableFloatStateOf(if (initiallyOpen) 0f else height)
        private set
    private var settling: Job? = null

    fun drag(delta: Float): Float {
        settling?.cancel()
        settling = null
        val before = offset
        offset = (offset + delta).coerceIn(0f, height)
        return offset - before
    }

    fun settle(open: Boolean, velocity: Float) {
        settling?.cancel()
        val target = if (open) 0f else height
        if (target == offset) return
        settling = scope.launch {
            animate(offset, target, velocity.coerceIn(-height * 4f, height * 4f),
                spring(dampingRatio = 0.91f, stiffness = Spring.StiffnessMediumLow),
            ) { value, _ -> offset = value.coerceIn(0f, height) }
        }
    }
}

internal fun shouldOpenDrawer(
    wasOpen: Boolean,
    offset: Float,
    height: Float,
    velocity: Float,
    density: Float,
): Boolean {
    val flick = 540f * density
    if (velocity > flick) return false
    if (velocity < -flick) return true
    return if (wasOpen) offset < minOf(108f * density, height * 0.19f)
    else height - offset >= minOf(76f * density, height * 0.14f)
}

internal fun campusForRoom(room: String, fallback: MapCampusId): MapCampusId = when {
    "西苑" in room -> MapCampusId.XIYUAN
    "开元" in room || "公教" in room || "工科" in room -> MapCampusId.KAIYUAN
    else -> fallback
}

private val roomSuffix = Regex("""[-－—\s]\s*\d{2,4}.*$""")
internal fun resolveRoom(room: String, places: List<CampusBuildingPoi>): CampusBuildingPoi? {
    val building = room.trim().replace(roomSuffix, "")
    if (building.isBlank() || "景华" in building) return null
    return CampusMapCatalog.matchBuilding(
        building,
        places.filter { it.category in roomCategories }.sortedByDescending { it.name.length },
    )
}
private val roomCategories = setOf("teaching", "lab", "library", "sports", "admin")

private fun Location.recent(maxSeconds: Long): Boolean =
    (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) in 0L..(maxSeconds * 1_000_000_000L) &&
        latitude.isFinite() && longitude.isFinite() && (!hasAccuracy() || accuracy <= 500f)

/** One explicit tap, at most one short foreground fix. No background listener or stored position. */
@SuppressLint("MissingPermission")
internal suspend fun locateCampus(context: Context): Location? {
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
        .filter { it != LocationManager.PASSIVE_PROVIDER }
    if (providers.isEmpty()) return null
    val cached = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .filter { it.recent(120) }.minByOrNull { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
    if (cached != null && cached.recent(20)) return cached

    return withTimeoutOrNull(5_000L) {
        suspendCancellableCoroutine<Location?> { continuation ->
            val listener = object : LocationListenerCompat {
                override fun onLocationChanged(location: Location) {
                    if (!location.recent(30) || !continuation.isActive) return
                    runCatching { manager.removeUpdates(this) }
                    continuation.resume(location)
                }
            }
            val active = providers.count {
                runCatching { manager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }.isSuccess
            }
            continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
            if (active == 0 && continuation.isActive) continuation.resume(null)
        }
    } ?: cached?.takeIf { it.recent(120) }
}

internal fun compactExamCountdown(full: String): String = when {
    "天 " in full -> full.substringBefore(" 天") + "天后"
    "小时 " in full -> full.substringBefore(" 小时") + "小时后"
    else -> full.replace(" ", "")
}
