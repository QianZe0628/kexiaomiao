package cn.edu.haust.campusassistant.data

import cn.edu.haust.scraper.chargers.ChargerCore
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
enum class ChargeTrackEventName {
    @SerialName("app_launch") APP_LAUNCH,
    @SerialName("page_view") PAGE_VIEW,
    @SerialName("campus_switch") CAMPUS_SWITCH,
    @SerialName("map_view") MAP_VIEW,
    @SerialName("station_view") STATION_VIEW,
    @SerialName("pile_view") PILE_VIEW,
    @SerialName("search") SEARCH,
    @SerialName("favorite_add") FAVORITE_ADD,
    @SerialName("favorite_remove") FAVORITE_REMOVE,
    @SerialName("provider_jump") PROVIDER_JUMP,
    @SerialName("notify_subscribe") NOTIFY_SUBSCRIBE,
}

@Serializable
data class ChargeTrackEvent internal constructor(
    val id: String, val name: ChargeTrackEventName, val at: Long,
    val page: String? = null, val campus: String? = null, val provider: String? = null, val stationId: String? = null,
    val props: Map<String, JsonPrimitive>? = null,
)
@Serializable
data class ChargeTrackBatchPayload internal constructor(
    val deviceId: String, val events: List<ChargeTrackEvent>, val device: String = "android",
    val source: String = "kexiaomiao-android",
)
@Serializable
enum class ChargeAdStage {
    @SerialName("served") SERVED,
    @SerialName("viewed") VIEWED,
    @SerialName("clicked") CLICKED,
}
@Serializable
data class ChargeAdVisit(val campaignId: Long, val slot: Int, val visitId: String, val stage: ChargeAdStage)

internal class ChargeHttpFailure(val status: Int, val code: String) : java.io.IOException("充电接口请求失败（HTTP $status）")

/** Call from the charging surface with trusted station/port identifiers, never with free-form search text. */
class ChargeTracker(
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    private val send: suspend (ChargeTrackBatchPayload) -> Boolean,
    private val stationKnown: (String, String) -> Boolean = { _, _ -> false },
    private val clock: () -> Long = System::currentTimeMillis,
    deviceId: String = newChargeVisitorId(),
) {
    private val deviceId = deviceId.takeIf(CHARGE_VISITOR_ID::matches) ?: newChargeVisitorId()
    private val queue = ArrayDeque<ChargeTrackEvent>()
    private val gate = Any()
    private val flushLock = Mutex()
    private val stopped = AtomicBoolean(false)
    private var timer: Job? = null
    private var draining: Job? = null
    private var revision = 0L

    fun track(
        name: ChargeTrackEventName, page: String? = null, campus: String? = null, provider: String? = null,
        stationId: String? = null, kind: String? = null, status: String? = null, resultCount: Int? = null,
    ) {
        if (!enabled() || stopped.get()) { clear(); return }
        val knownProvider = provider?.takeIf { it in ChargerCore.PROVIDER_ORDER }
        val knownStation = stationId?.takeIf { knownProvider != null && stationKnown(knownProvider, it) }
        val props = buildMap {
            if (name == ChargeTrackEventName.NOTIFY_SUBSCRIBE && kind in setOf("station", "port")) put("kind", JsonPrimitive(kind))
            if (name == ChargeTrackEventName.PILE_VIEW && status in setOf("AVAILABLE", "CHARGING", "OFFLINE", "UNKNOWN", "FAULT"))
                put("status", JsonPrimitive(status))
            if (name == ChargeTrackEventName.SEARCH && resultCount != null && resultCount >= 0) put("resultCount", JsonPrimitive(resultCount))
        }
        synchronized(gate) {
            if (!enabled() || stopped.get()) return
            if (queue.size == 80) queue.removeFirst()
            val now = clock()
            queue.addLast(ChargeTrackEvent("ev-${now.toString(36)}-${UUID.randomUUID().toString().replace("-", "").take(12)}", name, now,
                page?.takeIf { it in pages }, campus?.takeIf { it in setOf("kaiyuan", "xiyuan", "all") },
                knownProvider, knownStation, props.ifEmpty { null }))
            if (queue.size >= 20 && draining?.isActive != true) {
                timer?.cancel()
                timer = null
                scheduleFlush(immediate = true)
            } else if (draining?.isActive != true && timer?.isActive != true) {
                scheduleFlush(immediate = false)
            }
        }
    }

    private fun scheduleFlush(immediate: Boolean) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val current = coroutineContext[Job]
            if (!immediate) {
                delay(15_000)
                synchronized(gate) {
                    if (timer !== current) return@launch
                    timer = null
                    draining = current
                }
            }
            try {
                flush()
            } finally {
                synchronized(gate) {
                    if (draining === current) draining = null
                    if (current?.isCancelled != true && enabled() && !stopped.get() &&
                        queue.isNotEmpty() && draining == null && timer == null) {
                        scheduleFlush(immediate = false)
                    }
                }
            }
        }
        if (immediate) draining = job else timer = job
        job.start()
    }

    suspend fun flush(): Unit = flushLock.withLock {
        if (!enabled() || stopped.get()) { clear(); return@withLock }
        val (batch, version) = synchronized(gate) { queue.take(20) to revision }
        if (batch.isEmpty() || !enabled()) return@withLock
        try {
            if (send(ChargeTrackBatchPayload(deviceId, batch))) synchronized(gate) {
                if (version == revision) {
                    val sent = batch.mapTo(hashSetOf()) { it.id }
                    queue.removeAll { it.id in sent }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ChargeHttpFailure) {
            if (e.status in setOf(404, 405) || e.code == "DEVICE_REVOKED") {
                stopped.set(true)
                synchronized(gate) { revision++; queue.clear() }
            }
        } catch (_: Exception) {
            // An unavailable analytics endpoint does not affect charging features.
        }
    }

    fun clear() = synchronized(gate) {
        revision++
        timer?.cancel()
        draining?.cancel()
        timer = null
        draining = null
        queue.clear()
    }

    private companion object {
        val pages = setOf("app/home", "app/chargers", "app/station", "app/port", "app/map")
    }
}

internal val CHARGE_VISITOR_ID = Regex("""kxm-[a-f0-9]{24}""")
internal fun newChargeVisitorId() = "kxm-" + UUID.randomUUID().toString().replace("-", "").take(24)
