package cn.edu.haust.campusassistant.data

import cn.edu.haust.campusassistant.core.network.SchoolAuthService
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.scraper.classrooms.ClassroomApiPayload
import cn.edu.haust.scraper.classrooms.ClassroomDayResult
import cn.edu.haust.scraper.classrooms.ClassroomMeta
import cn.edu.haust.scraper.classrooms.ClassroomParser
import cn.edu.haust.scraper.classrooms.RawClassroomRecord
import cn.edu.haust.scraper.model.ScrapeResult
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class ClassroomRepository @Inject constructor(
    okHttpClient: OkHttpClient,
    private val authService: SchoolAuthService,
) {
    private val classroomClient = okHttpClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .build()
    private val metaCache = ConcurrentHashMap<String, ClassroomMeta>()
    private val dayCache = ConcurrentHashMap<String, ClassroomDayResult>()

    suspend fun fetchMeta(requestedCampus: String? = null, force: Boolean = false): ScrapeResult<ClassroomMeta> =
        withContext(Dispatchers.IO) {
            val cacheKey = requestedCampus ?: "__default__"
            val now = System.currentTimeMillis()
            if (!force) {
                metaCache[cacheKey]?.takeIf { now - it.fetchedAtEpochMs < META_TTL_MS }?.let {
                    return@withContext ScrapeResult.TrustedData(it, it.fetchedAtEpochMs, "cache")
                }
            }

            val campusesRes = apiGet("/api/idleclassroom/campus")
            val campusesEl = when (campusesRes) {
                is ClassroomApiPayload.Ok -> campusesRes.data
                is ClassroomApiPayload.AuthError -> return@withContext ScrapeResult.AuthExpired("classrooms", campusesRes.message)
                is ClassroomApiPayload.Failure -> return@withContext ScrapeResult.NetworkOrParseError("classrooms", campusesRes.message)
            }
            val campuses = ClassroomParser.parseStringList(campusesEl)
            if (campuses.isEmpty()) {
                return@withContext ScrapeResult.TrustedEmpty(now, "no_campuses")
            }

            val campus = requestedCampus?.takeIf { it in campuses }
                ?: campuses.firstOrNull { it.contains("开元") }
                ?: campuses.first()
            val encCampus = URLEncoder.encode(campus, "UTF-8").replace("+", "%20")

            val (buildingsRes, weeksRes) = coroutineScope {
                val b = async { apiGet("/api/idleclassroom/building/$encCampus") }
                val w = async { apiGet("/api/idleclassroom/week/$encCampus") }
                b.await() to w.await()
            }
            val buildingsEl = when (buildingsRes) {
                is ClassroomApiPayload.Ok -> buildingsRes.data
                is ClassroomApiPayload.AuthError -> return@withContext ScrapeResult.AuthExpired("classrooms", buildingsRes.message)
                is ClassroomApiPayload.Failure -> return@withContext ScrapeResult.NetworkOrParseError("classrooms", buildingsRes.message)
            }
            val weeksEl = when (weeksRes) {
                is ClassroomApiPayload.Ok -> weeksRes.data
                is ClassroomApiPayload.AuthError -> return@withContext ScrapeResult.AuthExpired("classrooms", weeksRes.message)
                is ClassroomApiPayload.Failure -> return@withContext ScrapeResult.NetworkOrParseError("classrooms", weeksRes.message)
            }

            val meta = ClassroomMeta(
                fetchedAtEpochMs = System.currentTimeMillis(),
                campus = campus,
                campuses = campuses,
                buildings = ClassroomParser.sortBuildings(ClassroomParser.parseStringList(buildingsEl)),
                weeks = ClassroomParser.parseWeeks(weeksEl),
            )
            metaCache[cacheKey] = meta
            ScrapeResult.TrustedData(meta, meta.fetchedAtEpochMs)
        }

    suspend fun fetchFreeDay(
        campus: String,
        building: String,
        dateIso: String,
        weekOfSemester: String,
        startDateOfWeek: String,
        endDateOfWeek: String,
        weekday: Int,
        force: Boolean = false,
    ): ScrapeResult<ClassroomDayResult> = withContext(Dispatchers.IO) {
        val key = "$campus|$building|$dateIso"
        val now = System.currentTimeMillis()
        if (!force) {
            dayCache[key]?.takeIf { now - it.fetchedAtEpochMs < DAY_TTL_MS }?.let {
                return@withContext ScrapeResult.TrustedData(it, it.fetchedAtEpochMs, "cache")
            }
        }

        // Ensure token exists once before 5-slot concurrent fanout
        if (authService.obtainCasIdToken(false).isNullOrBlank()) {
            return@withContext ScrapeResult.AuthExpired("classrooms", "需要登录后才能查询空闲教室（请开启记住密码后重新登录）")
        }

        val slotResults = coroutineScope {
            ClassroomParser.SLOTS.map { slot ->
                async {
                    fetchSlotRecords(
                        campus = campus,
                        building = building,
                        weekOfSemester = weekOfSemester,
                        weekday = weekday,
                        startDateOfWeek = startDateOfWeek,
                        endDateOfWeek = endDateOfWeek,
                        startUnit = slot.startUnit,
                        endUnit = slot.endUnit,
                    )
                }
            }.awaitAll()
        }

        val slotLists = mutableListOf<List<RawClassroomRecord>>()
        for (res in slotResults) {
            when (res) {
                is ClassroomApiPayload.Ok -> slotLists += res.data
                is ClassroomApiPayload.AuthError -> return@withContext ScrapeResult.AuthExpired("classrooms", res.message)
                is ClassroomApiPayload.Failure -> return@withContext ScrapeResult.NetworkOrParseError("classrooms", res.message)
            }
        }

        val rooms = ClassroomParser.mergeDaySlots(slotLists, campus, building)
        val result = ClassroomDayResult(
            fetchedAtEpochMs = System.currentTimeMillis(),
            campus = campus,
            building = building,
            date = dateIso,
            weekOfSemester = weekOfSemester,
            weekday = weekday,
            rooms = rooms,
        )
        if (dayCache.size >= 32) {
            dayCache.entries.minByOrNull { it.value.fetchedAtEpochMs }?.key?.let { dayCache.remove(it) }
        }
        dayCache[key] = result
        if (rooms.isEmpty()) {
            ScrapeResult.TrustedEmpty(result.fetchedAtEpochMs, "no_free_rooms")
        } else {
            ScrapeResult.TrustedData(result, result.fetchedAtEpochMs)
        }
    }

    private suspend fun fetchSlotRecords(
        campus: String,
        building: String,
        weekOfSemester: String,
        weekday: Int,
        startDateOfWeek: String,
        endDateOfWeek: String,
        startUnit: Int,
        endUnit: Int,
    ): ClassroomApiPayload<List<RawClassroomRecord>> {
        suspend fun fetchPage(page: Int): ClassroomApiPayload<Pair<List<RawClassroomRecord>, Int>> {
            fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
            val qs = "current=$page&size=200" +
                "&campus=${enc(campus)}&building=${enc(building)}" +
                "&roomType=-2&classroom=-2&seatCode=-2" +
                "&weekOfSemester=${enc(weekOfSemester)}&weekday=$weekday" +
                "&startUnit=$startUnit&endUnit=$endUnit" +
                "&startDateOfWeek=${enc(startDateOfWeek)}&endDateOfWeek=${enc(endDateOfWeek)}"
            return when (val resp = apiGet("/api/idleclassroom/detail?$qs")) {
                is ClassroomApiPayload.Ok -> ClassroomApiPayload.Ok(ClassroomParser.parseDetailPage(resp.data))
                is ClassroomApiPayload.AuthError -> resp
                is ClassroomApiPayload.Failure -> resp
            }
        }

        val first = fetchPage(1)
        val (firstRecords, totalPages) = when (first) {
            is ClassroomApiPayload.Ok -> first.data
            is ClassroomApiPayload.AuthError -> return first
            is ClassroomApiPayload.Failure -> return first
        }
        if (totalPages <= 1) return ClassroomApiPayload.Ok(firstRecords)

        val all = firstRecords.toMutableList()
        val rest = coroutineScope {
            (2..totalPages).map { p -> async { fetchPage(p) } }.awaitAll()
        }
        for (item in rest) {
            when (item) {
                is ClassroomApiPayload.Ok -> all += item.data.first
                is ClassroomApiPayload.AuthError -> return item
                is ClassroomApiPayload.Failure -> return item
            }
        }
        return ClassroomApiPayload.Ok(all)
    }

    private suspend fun apiGet(pathWithQuery: String): ClassroomApiPayload<JsonElement> {
        val token = authService.obtainCasIdToken(false)
            ?: return ClassroomApiPayload.AuthError("需要登录后才能查询空闲教室（请开启记住密码后登录）")
        val first = rawGet(pathWithQuery, token)
        if (first is ClassroomApiPayload.AuthError) {
            val refreshed = authService.obtainCasIdToken(forceRefresh = true)
                ?: return ClassroomApiPayload.AuthError("空闲教室认证已过期，请重新登录")
            return rawGet(pathWithQuery, refreshed)
        }
        return first
    }

    private fun rawGet(pathWithQuery: String, token: String): ClassroomApiPayload<JsonElement> {
        val request = Request.Builder()
            .url(ClassroomParser.ORIGIN + pathWithQuery)
            .header("X-Id-Token", token)
            .header("Accept", "application/json")
            .header("User-Agent", SchoolHttpClient.USER_AGENT)
            .get()
            .build()
        return try {
            classroomClient.newCall(request).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return ClassroomApiPayload.AuthError("空闲教室认证已过期（HTTP ${resp.code}）")
                }
                if (resp.code !in 200..299) {
                    return ClassroomApiPayload.Failure("空闲教室接口请求失败（HTTP ${resp.code}）")
                }
                ClassroomParser.unwrapEnvelope(resp.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            ClassroomApiPayload.Failure("空闲教室网络连接失败：${e.message ?: "请检查网络"}")
        }
    }

    fun clearCache() {
        metaCache.clear()
        dayCache.clear()
    }

    private companion object {
        const val META_TTL_MS = 12L * 3600_000L
        const val DAY_TTL_MS = 5L * 60_000L
    }
}
