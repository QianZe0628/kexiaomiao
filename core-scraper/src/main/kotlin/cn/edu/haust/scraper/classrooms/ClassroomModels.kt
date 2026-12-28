package cn.edu.haust.scraper.classrooms

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

@Serializable
data class ClassroomSlotDef(
    val index: Int,
    val label: String,
    val shortLabel: String,
    val startUnit: Int,
    val endUnit: Int,
    val startTime: String,
    val endTime: String,
    val endMinutes: Int,
)

@Serializable
data class ClassroomWeek(
    val weekOfSemester: String,
    val startDay: String,
    val endDay: String,
)

@Serializable
data class ClassroomMeta(
    val fetchedAtEpochMs: Long,
    val campus: String,
    val campuses: List<String>,
    val buildings: List<String>,
    val weeks: List<ClassroomWeek>,
)

@Serializable
data class RawClassroomRecord(
    val building: String = "",
    val classroom: String = "",
    val campus: String = "",
    val roomType: String = "",
    val seat: Int = 0,
)

@Serializable
data class ClassroomRoomStatus(
    val name: String,
    val compactName: String,
    val building: String,
    val campus: String,
    val roomType: String,
    val seat: Int,
    val floorOrder: Int,
    val floorLabel: String,
    val freeSlots: List<Boolean>, // size 5 corresponding to CLASSROOM_SLOTS
    val freeSpanSummary: String,
)

@Serializable
data class ClassroomDayResult(
    val fetchedAtEpochMs: Long,
    val campus: String,
    val building: String,
    val date: String,
    val weekOfSemester: String,
    val weekday: Int,
    val rooms: List<ClassroomRoomStatus>,
)

sealed interface ClassroomApiPayload<out T> {
    data class Ok<T>(val data: T) : ClassroomApiPayload<T>
    data class AuthError(val message: String) : ClassroomApiPayload<Nothing>
    data class Failure(val message: String) : ClassroomApiPayload<Nothing>
}

object ClassroomParser {
    const val ORIGIN = "https://idle-classroom.haust.edu.cn"
    private val campusZone = ZoneId.of("Asia/Shanghai")
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val json = Json { ignoreUnknownKeys = true }

    val SLOTS: List<ClassroomSlotDef> = listOf(
        ClassroomSlotDef(0, "第 1–2 节", "1–2", 1, 2, "08:00", "09:40", 9 * 60 + 40),
        ClassroomSlotDef(1, "第 3–4 节", "3–4", 3, 4, "10:10", "11:50", 11 * 60 + 50),
        ClassroomSlotDef(2, "第 5–6 节", "5–6", 5, 6, "14:00", "15:40", 15 * 60 + 40),
        ClassroomSlotDef(3, "第 7–8 节", "7–8", 7, 8, "16:00", "17:40", 17 * 60 + 40),
        ClassroomSlotDef(4, "第 9–10 节", "9–10", 9, 10, "19:00", "20:40", 20 * 60 + 40),
    )

    private val basementRegex = Regex("""B\d{2,3}|地下""", RegexOption.IGNORE_CASE)
    private val roomDigitsRegex = Regex("""(?:[-－—\s]|^|[A-Za-z\u4e00-\u9fa5])(\d{3,4})(?=\D*$)""")
    private val campusPrefixRegex = Regex("""^(?:开元|西苑|景华)""")
    private val buildingSuffixRegex = Regex("""(?:号楼|教学楼|楼)$""")
    private val roomSuffixRegex = Regex("""(?:多媒体|智慧教室|语音室|阶梯)\*?$""")
    private val trailingStarRegex = Regex("""\*+$""")
    private val leadingDashRegex = Regex("""^[-－—\s]+""")
    private val authMsgRegex = Regex("""token|登录|认证|失效|unauthorized""", RegexOption.IGNORE_CASE)
    private val digits10To13 = Regex("""^\d{10,13}$""")
    private val isoPrefix = Regex("""^\d{4}-\d{2}-\d{2}""")
    private val naturalNumRegex = Regex("""\d+""")

    fun getDefaultSlotIndex(hour: Int, minute: Int): Int {
        val mins = hour * 60 + minute
        return SLOTS.firstOrNull { mins < it.endMinutes - 10 }?.index ?: 0
    }

    fun normalizeApiDate(raw: JsonElement?): String {
        val prim = raw as? JsonPrimitive ?: return ""
        val asLong = prim.longOrNull
        if (asLong != null && !prim.isString) {
            val ms = if (asLong < 1_000_000_000_000L) asLong * 1000L else asLong
            return Instant.ofEpochMilli(ms).atZone(campusZone).toLocalDate().format(dateFormatter)
        }
        val text = prim.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return ""
        if (digits10To13.matches(text)) {
            val num = text.toLongOrNull() ?: return ""
            val ms = if (num < 1_000_000_000_000L) num * 1000L else num
            return Instant.ofEpochMilli(ms).atZone(campusZone).toLocalDate().format(dateFormatter)
        }
        if (isoPrefix.containsMatchIn(text)) return text.take(10)
        return ""
    }

    fun findWeekForDate(weeks: List<ClassroomWeek>, dateIso: String): ClassroomWeek? {
        if (weeks.isEmpty()) return null
        return weeks.firstOrNull { w ->
            w.startDay.isNotBlank() && w.endDay.isNotBlank() && dateIso >= w.startDay && dateIso <= w.endDay
        } ?: weeks.first()
    }

    fun weekdayOfDate(dateIso: String): Int = runCatching {
        LocalDate.parse(dateIso).dayOfWeek.value
    }.getOrDefault(1)

    fun extractFloor(classroom: String): Pair<Int, String> {
        val s = classroom.trim()
        if (basementRegex.containsMatchIn(s)) return 0 to "地下层"
        val match = roomDigitsRegex.find(s)
        if (match != null) {
            val digits = match.groupValues[1]
            val floor = if (digits.length == 4) digits.take(2).toIntOrNull() else digits.take(1).toIntOrNull()
            if (floor != null && floor in 1..20) return floor to "${floor} 楼"
        }
        return 99 to "其他教室"
    }

    fun compactRoomName(building: String, classroom: String): String {
        val b = building.trim()
        var c = classroom.trim()
        if (c.isEmpty()) return ""
        c = c.replace(campusPrefixRegex, "").trim()
        val bShort = b.replace(campusPrefixRegex, "").replace(buildingSuffixRegex, "").trim()
        when {
            b.isNotEmpty() && c.startsWith(b) -> {
                val rest = c.removePrefix(b).replace(leadingDashRegex, "").trim()
                if (rest.isNotEmpty()) c = rest
            }
            bShort.isNotEmpty() && c.startsWith(bShort) -> {
                val rest = c.removePrefix(bShort).replace(leadingDashRegex, "").trim()
                if (rest.isNotEmpty()) c = rest
            }
        }
        val cleaned = c.replace(roomSuffixRegex, "").replace(trailingStarRegex, "").trim()
        return cleaned.ifEmpty { c }
    }

    fun sortBuildings(buildings: List<String>): List<String> {
        fun rank(name: String): Int = when {
            name.contains("公教") -> 0
            name.contains("工科") -> 1
            name.contains("文科") -> 2
            name.contains("图书馆") -> 3
            name.contains("农医") || name.contains("农学") || name.contains("医学") -> 4
            else -> 5
        }
        fun numKey(name: String): Int = naturalNumRegex.find(name)?.value?.toIntOrNull() ?: Int.MAX_VALUE
        return buildings.distinct().sortedWith(compareBy<String>({ rank(it) }, { numKey(it) }, { it }))
    }

    fun unwrapEnvelope(rawJson: String): ClassroomApiPayload<JsonElement> {
        val element = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return ClassroomApiPayload.Failure("空闲教室返回数据解析失败")
        if (element is JsonArray) return ClassroomApiPayload.Ok(element)
        if (element is JsonObject) {
            val codeEl = element["code"] as? JsonPrimitive
            if (codeEl != null) {
                val code = codeEl.intOrNull ?: -1
                val msg = (element["msg"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["message"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                if (code == 0 || code == 200) {
                    val data = element["data"] ?: return ClassroomApiPayload.Failure("空闲教室数据为空")
                    return ClassroomApiPayload.Ok(data)
                }
                val isAuth = code == 401 || code == 403 || authMsgRegex.containsMatchIn(msg)
                return if (isAuth) {
                    ClassroomApiPayload.AuthError(msg.ifBlank { "空闲教室认证已过期" })
                } else {
                    ClassroomApiPayload.Failure(msg.ifBlank { "错误码 $code" })
                }
            }
            return ClassroomApiPayload.Ok(element)
        }
        return ClassroomApiPayload.Failure("空闲教室接口返回异常")
    }

    fun parseStringList(data: JsonElement): List<String> = (data as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
        .orEmpty()

    fun parseWeeks(data: JsonElement): List<ClassroomWeek> = (data as? JsonArray)
        ?.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val week = (obj["weekOfSemester"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val start = normalizeApiDate(obj["startDay"])
            val end = normalizeApiDate(obj["endDay"])
            if (week.isNotEmpty() && start.isNotEmpty() && end.isNotEmpty()) {
                ClassroomWeek(week, start, end)
            } else null
        }.orEmpty()

    fun parseDetailPage(data: JsonElement): Pair<List<RawClassroomRecord>, Int> {
        val obj = data as? JsonObject ?: return emptyList<RawClassroomRecord>() to 1
        val pages = (obj["pages"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, 6) ?: 1
        val records = (obj["records"] as? JsonArray)?.mapNotNull { el ->
            val row = el as? JsonObject ?: return@mapNotNull null
            val classroom = (row["classroom"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (classroom.isEmpty()) return@mapNotNull null
            RawClassroomRecord(
                building = (row["building"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                classroom = classroom,
                campus = (row["campus"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                roomType = (row["roomType"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                seat = (row["seat"] as? JsonPrimitive)?.intOrNull
                    ?: (row["seat"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    ?: 0,
            )
        }.orEmpty()
        return records to pages
    }

    fun mergeDaySlots(
        slotRecords: List<List<RawClassroomRecord>>,
        campus: String,
        building: String,
    ): List<ClassroomRoomStatus> {
        data class Acc(
            val name: String,
            val building: String,
            val campus: String,
            var roomType: String,
            var seat: Int,
            val free: BooleanArray = BooleanArray(SLOTS.size),
        )
        val map = LinkedHashMap<String, Acc>()
        slotRecords.forEachIndexed { slotIdx, records ->
            if (slotIdx >= SLOTS.size) return@forEachIndexed
            for (rec in records) {
                val key = rec.classroom.trim()
                if (key.isEmpty()) continue
                val acc = map.getOrPut(key) {
                    Acc(
                        name = key,
                        building = rec.building.ifBlank { building },
                        campus = rec.campus.ifBlank { campus },
                        roomType = rec.roomType,
                        seat = rec.seat,
                    )
                }
                if (acc.roomType.isBlank() && rec.roomType.isNotBlank()) acc.roomType = rec.roomType
                if (acc.seat <= 0 && rec.seat > 0) acc.seat = rec.seat
                acc.free[slotIdx] = true
            }
        }
        return map.values.map { acc ->
            val (floorOrder, floorLabel) = extractFloor(acc.name)
            val freeList = acc.free.toList()
            ClassroomRoomStatus(
                name = acc.name,
                compactName = compactRoomName(acc.building, acc.name),
                building = acc.building,
                campus = acc.campus,
                roomType = acc.roomType,
                seat = acc.seat,
                floorOrder = floorOrder,
                floorLabel = floorLabel,
                freeSlots = freeList,
                freeSpanSummary = buildFreeSpanSummary(freeList),
            )
        }.sortedWith(compareBy<ClassroomRoomStatus>({ it.floorOrder }, { it.compactName }, { it.name }))
    }

    fun buildFreeSpanSummary(freeSlots: List<Boolean>): String {
        val spans = mutableListOf<String>()
        var i = 0
        while (i < freeSlots.size && i < SLOTS.size) {
            if (!freeSlots[i]) {
                i++
                continue
            }
            val start = i
            while (i + 1 < freeSlots.size && i + 1 < SLOTS.size && freeSlots[i + 1]) i++
            val end = i
            spans += if (start == end) {
                "${SLOTS[start].startUnit}–${SLOTS[start].endUnit}节"
            } else {
                "${SLOTS[start].startUnit}–${SLOTS[end].endUnit}节连空"
            }
            i++
        }
        return if (spans.isEmpty()) "今日满课" else spans.joinToString(" · ")
    }
}
