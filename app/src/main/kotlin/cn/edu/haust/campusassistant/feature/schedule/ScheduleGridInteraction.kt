package cn.edu.haust.campusassistant.feature.schedule

import cn.edu.haust.scraper.eams.CourseItem
import kotlin.math.roundToInt

/**
 * 周课表网格里的连续时间槽位（星期 1..7，节次 1..periodCount）。
 */
internal data class GridSlot(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
) {
    val span: Int get() = (endPeriod - startPeriod + 1).coerceAtLeast(1)
}

/**
 * 计算长按拖动课程卡片后的吸附目标槽位，保持原课程跨节数并安全限制在网格边界内。
 */
internal fun computeDraggedSlot(
    originalDay: Int,
    originalStartPeriod: Int,
    span: Int,
    dragOffsetX: Float,
    dragOffsetY: Float,
    columnWidthPx: Float,
    periodHeightPx: Float,
    dayCount: Int,
    periodCount: Int,
): GridSlot {
    val safeSpan = span.coerceIn(1, periodCount.coerceAtLeast(1))
    val safeDays = dayCount.coerceAtLeast(1)
    val safePeriods = periodCount.coerceAtLeast(1)
    if (columnWidthPx <= 0f || periodHeightPx <= 0f) {
        val day = originalDay.coerceIn(1, safeDays)
        val start = originalStartPeriod.coerceIn(1, (safePeriods - safeSpan + 1).coerceAtLeast(1))
        return GridSlot(day, start, start + safeSpan - 1)
    }
    val dayDelta = (dragOffsetX / columnWidthPx).roundToInt()
    val periodDelta = (dragOffsetY / periodHeightPx).roundToInt()
    val targetDay = (originalDay + dayDelta).coerceIn(1, safeDays)
    val maxStart = (safePeriods - safeSpan + 1).coerceAtLeast(1)
    val targetStart = (originalStartPeriod + periodDelta).coerceIn(1, maxStart)
    return GridSlot(
        dayOfWeek = targetDay,
        startPeriod = targetStart,
        endPeriod = targetStart + safeSpan - 1,
    )
}

/**
 * 计算点击/长按空白网格后的目标槽位。
 * - 忽略左侧节次栏及越界区域；
 * - 若该格子已有课程，返回 null（不与点击课程冲突）；
 * - 智能默认时长：若下一节同样为空闲且未超节次上限，默认 2 节，否则 1 节。
 */
internal fun computeTappedEmptySlot(
    tapX: Float,
    tapY: Float,
    gutterPx: Float,
    columnWidthPx: Float,
    periodHeightPx: Float,
    dayCount: Int,
    periodCount: Int,
    courses: List<CourseItem>,
): GridSlot? {
    if (tapX < gutterPx || tapY < 0f || columnWidthPx <= 0f || periodHeightPx <= 0f) return null
    val day = ((tapX - gutterPx) / columnWidthPx).toInt() + 1
    val period = (tapY / periodHeightPx).toInt() + 1
    if (day !in 1..dayCount || period !in 1..periodCount) return null

    val occupied = courses.any { it.dayOfWeek == day && period in it.startPeriod..it.endPeriod }
    if (occupied) return null

    val nextOccupied = period >= periodCount ||
        courses.any { it.dayOfWeek == day && (period + 1) in it.startPeriod..it.endPeriod }
    val endPeriod = if (nextOccupied) period else period + 1
    return GridSlot(dayOfWeek = day, startPeriod = period, endPeriod = endPeriod)
}

/**
 * 将拖拽调课结果写入本地 `ScheduleEdits`：
 * - 官方课程写入 `overrides`（键保持原课程 `slotKey()`，不破坏原始身份）；
 * - 自定义日程原地更新 `custom` 列表中的坐标。
 */
internal fun applyCourseReschedule(
    edits: ScheduleEdits,
    originals: Map<CourseItem, CourseItem>,
    course: CourseItem,
    target: GridSlot,
): ScheduleEdits {
    val moved = course.copy(
        dayOfWeek = target.dayOfWeek,
        startPeriod = target.startPeriod,
        endPeriod = target.endPeriod,
    )
    val original = originals[course]
    return if (original != null) {
        edits.copy(overrides = edits.overrides + (original.slotKey() to moved))
    } else {
        edits.copy(custom = edits.custom.map { if (it.id == course.id) moved else it })
    }
}
