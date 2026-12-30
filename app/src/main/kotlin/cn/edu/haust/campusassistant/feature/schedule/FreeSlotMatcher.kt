package cn.edu.haust.campusassistant.feature.schedule

import cn.edu.haust.scraper.eams.CourseItem
import java.util.Base64

data class DecodedScheduleMask(
    val week: Int,
    val label: String,
    /** 84 booleans indexed by (dayOfWeek - 1) * 12 + (period - 1), true = busy */
    val busyBits: BooleanArray,
    val code: String,
) {
    fun isBusy(dayOfWeek: Int, period: Int): Boolean {
        if (dayOfWeek !in 1..7 || period !in 1..12) return false
        return busyBits[(dayOfWeek - 1) * 12 + (period - 1)]
    }

    val busySlotCount: Int get() = busyBits.count { it }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedScheduleMask) return false
        return week == other.week && label == other.label && code == other.code && busyBits.contentEquals(other.busyBits)
    }

    override fun hashCode(): Int {
        var result = week
        result = 31 * result + label.hashCode()
        result = 31 * result + busyBits.contentHashCode()
        result = 31 * result + code.hashCode()
        return result
    }
}

data class CommonFreeBlock(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
) {
    val span: Int get() = endPeriod - startPeriod + 1
    val dayLabel: String
        get() = when (dayOfWeek) {
            1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"
            5 -> "周五"; 6 -> "周六"; else -> "周日"
        }
    val summary: String
        get() = when {
            startPeriod == 1 && endPeriod == 12 -> "$dayLabel 全天共同空闲"
            startPeriod == 1 && endPeriod == 4 -> "$dayLabel 上午共同空闲（1–4节）"
            startPeriod == 5 && endPeriod == 8 -> "$dayLabel 下午共同空闲（5–8节）"
            startPeriod == 9 && endPeriod == 12 -> "$dayLabel 晚间共同空闲（9–12节）"
            startPeriod == endPeriod -> "$dayLabel 第 $startPeriod 节"
            else -> "$dayLabel 第 $startPeriod–$endPeriod 节"
        }
}

data class CommonFreeResult(
    val participantCount: Int,
    /** 84 booleans indexed by (dayOfWeek - 1) * 12 + (period - 1), true = everyone is free */
    val freeMatrix: BooleanArray,
    val blocks: List<CommonFreeBlock>,
) {
    fun isAllFree(dayOfWeek: Int, period: Int): Boolean {
        if (dayOfWeek !in 1..7 || period !in 1..12) return false
        return freeMatrix[(dayOfWeek - 1) * 12 + (period - 1)]
    }

    val totalFreeSlots: Int get() = freeMatrix.count { it }
}

/**
 * 纯本机零隐私泄露拼课表引擎：
 * - 仅编码 7天×12节 = 84 bit 忙闲位图（11 字节 Base64URL），不含学号、姓名、课程名、教室；
 * - 生成短口令格式 `KXM1-W18-<15chars>`，支持从微信聊天整段文本中自动提取；
 * - 毫秒级按位或（OR）计算多人共同空闲时段。
 */
object FreeSlotMatcher {
    private const val DAYS = 7
    private const val PERIODS = 12
    private const val TOTAL_BITS = DAYS * PERIODS // 84
    private const val BYTE_LEN = 11 // ceil(84 / 8)
    private val codePattern = Regex("""KXM1-W(\d{1,2})-([A-Za-z0-9_-]{14,18})""")

    fun buildBusyMask(courses: List<CourseItem>, week: Int): BooleanArray {
        val bits = BooleanArray(TOTAL_BITS)
        courses.forEach { c ->
            if (c.dayOfWeek !in 1..DAYS) return@forEach
            if (c.weeks.isNotEmpty() && week !in c.weeks) return@forEach
            val s = c.startPeriod.coerceIn(1, PERIODS)
            val e = c.endPeriod.coerceIn(s, PERIODS)
            for (p in s..e) {
                bits[(c.dayOfWeek - 1) * PERIODS + (p - 1)] = true
            }
        }
        return bits
    }

    fun encodeWeekMask(courses: List<CourseItem>, week: Int): String {
        val safeWeek = week.coerceIn(1, 30)
        val bits = buildBusyMask(courses, safeWeek)
        val bytes = ByteArray(BYTE_LEN)
        for (i in 0 until TOTAL_BITS) {
            if (bits[i]) {
                val byteIdx = i / 8
                val bitIdx = i % 8
                bytes[byteIdx] = (bytes[byteIdx].toInt() or (1 shl bitIdx)).toByte()
            }
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return "KXM1-W$safeWeek-$encoded"
    }

    fun decodeWeekMask(rawText: String, label: String = "好友"): DecodedScheduleMask? {
        val match = codePattern.find(rawText.trim()) ?: return null
        val week = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..30 } ?: return null
        val payload = match.groupValues[2]
        val bytes = runCatching { Base64.getUrlDecoder().decode(payload) }.getOrNull() ?: return null
        if (bytes.size != BYTE_LEN) return null
        val bits = BooleanArray(TOTAL_BITS)
        for (i in 0 until TOTAL_BITS) {
            val byteIdx = i / 8
            val bitIdx = i % 8
            bits[i] = ((bytes[byteIdx].toInt() shr bitIdx) and 1) == 1
        }
        return DecodedScheduleMask(
            week = week,
            label = label.trim().ifBlank { "好友" }.take(10),
            busyBits = bits,
            code = match.value,
        )
    }

    fun computeCommonFree(masks: List<BooleanArray>, includeWeekend: Boolean = true): CommonFreeResult {
        val combinedBusy = BooleanArray(TOTAL_BITS)
        masks.forEach { m ->
            val len = minOf(m.size, TOTAL_BITS)
            for (i in 0 until len) {
                if (m[i]) combinedBusy[i] = true
            }
        }
        val freeMatrix = BooleanArray(TOTAL_BITS) { !combinedBusy[it] }
        val blocks = mutableListOf<CommonFreeBlock>()
        val maxDay = if (includeWeekend) 7 else 5
        for (day in 1..maxDay) {
            var p = 1
            while (p <= PERIODS) {
                if (!freeMatrix[(day - 1) * PERIODS + (p - 1)]) {
                    p++
                    continue
                }
                val start = p
                while (p <= PERIODS && freeMatrix[(day - 1) * PERIODS + (p - 1)]) {
                    p++
                }
                val end = p - 1
                // 合并至少 2 节连续空闲（或晚间/整段），避免零散 1 节噪声，同时保留单节若无连堂
                if (end - start + 1 >= 2) {
                    blocks += CommonFreeBlock(day, start, end)
                }
            }
        }
        return CommonFreeResult(
            participantCount = masks.size,
            freeMatrix = freeMatrix,
            blocks = blocks,
        )
    }
}
