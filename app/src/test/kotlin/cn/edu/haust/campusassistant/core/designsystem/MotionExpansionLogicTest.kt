package cn.edu.haust.campusassistant.core.designsystem

import cn.edu.haust.campusassistant.data.parseOpenMeteoWeather
import cn.edu.haust.campusassistant.feature.schedule.GridSlot
import cn.edu.haust.campusassistant.feature.schedule.ScheduleEdits
import cn.edu.haust.campusassistant.feature.schedule.applyCourseReschedule
import cn.edu.haust.campusassistant.feature.schedule.computeDraggedSlot
import cn.edu.haust.campusassistant.feature.schedule.computeTappedEmptySlot
import cn.edu.haust.campusassistant.feature.schedule.slotKey
import cn.edu.haust.scraper.eams.CourseItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionExpansionLogicTest {

    private fun sampleCourse(
        id: String = "c1",
        name: String = "材料力学C",
        day: Int = 2,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(14),
    ) = CourseItem(
        id = id,
        name = name,
        teacher = "教师",
        room = "公教5-202",
        dayOfWeek = day,
        startPeriod = start,
        endPeriod = end,
        weeks = weeks,
        weeksText = weeks.joinToString(","),
    )

    @Test
    fun computeDraggedSlotSnapsAndClampsWithinGrid() {
        // Move +2 days right and +2 periods down, keeping 2-period span
        assertEquals(
            GridSlot(dayOfWeek = 4, startPeriod = 3, endPeriod = 4),
            computeDraggedSlot(
                originalDay = 2,
                originalStartPeriod = 1,
                span = 2,
                dragOffsetX = 205f,
                dragOffsetY = 195f,
                columnWidthPx = 100f,
                periodHeightPx = 100f,
                dayCount = 5,
                periodCount = 10,
            ),
        )
        // Clamp past top-left edge
        assertEquals(
            GridSlot(dayOfWeek = 1, startPeriod = 1, endPeriod = 3),
            computeDraggedSlot(
                originalDay = 2,
                originalStartPeriod = 2,
                span = 3,
                dragOffsetX = -999f,
                dragOffsetY = -999f,
                columnWidthPx = 100f,
                periodHeightPx = 100f,
                dayCount = 5,
                periodCount = 10,
            ),
        )
        // Clamp past bottom-right edge preserving span
        assertEquals(
            GridSlot(dayOfWeek = 5, startPeriod = 8, endPeriod = 10),
            computeDraggedSlot(
                originalDay = 4,
                originalStartPeriod = 7,
                span = 3,
                dragOffsetX = 999f,
                dragOffsetY = 999f,
                columnWidthPx = 100f,
                periodHeightPx = 100f,
                dayCount = 5,
                periodCount = 10,
            ),
        )
    }

    @Test
    fun computeTappedEmptySlotIgnoresGutterAndOccupiedCellsAndUsesSmartSpan() {
        val existing = listOf(
            sampleCourse(id = "a", day = 2, start = 1, end = 2),
            sampleCourse(id = "b", day = 3, start = 4, end = 5),
        )
        // Gutter tap ignored
        assertNull(computeTappedEmptySlot(20f, 50f, 40f, 100f, 60f, 5, 10, existing))
        // Occupied cell ignored
        assertNull(computeTappedEmptySlot(160f, 70f, 40f, 100f, 60f, 5, 10, existing))
        // Empty cell with empty next period defaults to 2 periods
        assertEquals(
            GridSlot(dayOfWeek = 1, startPeriod = 1, endPeriod = 2),
            computeTappedEmptySlot(90f, 20f, 40f, 100f, 60f, 5, 10, existing),
        )
        // Empty period 3 right before occupied period 4 falls back to 1 period
        assertEquals(
            GridSlot(dayOfWeek = 3, startPeriod = 3, endPeriod = 3),
            computeTappedEmptySlot(290f, 150f, 40f, 100f, 60f, 5, 10, existing),
        )
        // Last period falls back to 1 period
        assertEquals(
            GridSlot(dayOfWeek = 5, startPeriod = 10, endPeriod = 10),
            computeTappedEmptySlot(490f, 570f, 40f, 100f, 60f, 5, 10, existing),
        )
    }

    @Test
    fun applyCourseRescheduleOverridesOfficialAndUpdatesCustomInPlace() {
        val official = sampleCourse(id = "off1", day = 2, start = 1, end = 2)
        val custom = sampleCourse(id = "local:1", name = "自习", day = 1, start = 5, end = 6)
        val originals = mapOf(official to official)
        val initial = ScheduleEdits(custom = listOf(custom))

        val movedOfficial = applyCourseReschedule(initial, originals, official, GridSlot(4, 3, 4))
        val override = movedOfficial.overrides[official.slotKey()]
        assertEquals(4, override?.dayOfWeek)
        assertEquals(3, override?.startPeriod)
        assertEquals(4, override?.endPeriod)

        val movedCustom = applyCourseReschedule(movedOfficial, originals, custom, GridSlot(5, 7, 8))
        assertEquals(1, movedCustom.custom.size)
        assertEquals(5, movedCustom.custom.single().dayOfWeek)
        assertEquals(7, movedCustom.custom.single().startPeriod)
        assertEquals(8, movedCustom.custom.single().endPeriod)
    }

    @Test
    fun gravityTiltClampsAndSmoothsAroundNaturalHoldingPitch() {
        val neutral = computeClampedGravityTilt(ax = 0f, ay = 4.5f, prevX = 0f, prevY = 0f, alpha = 0.5f)
        assertEquals(0f, neutral.x, 0.001f)
        assertEquals(0f, neutral.y, 0.001f)

        val clamped = computeClampedGravityTilt(ax = 99f, ay = -99f, prevX = 0f, prevY = 0f, alpha = 1f)
        assertEquals(1f, clamped.x, 0.001f)
        assertEquals(-1f, clamped.y, 0.001f)

        val smoothed = computeClampedGravityTilt(ax = 4.2f, ay = 4.5f, prevX = 0f, prevY = 0f, alpha = 0.25f)
        assertTrue(smoothed.x in 0.24f..0.26f)
    }

    @Test
    fun parseOpenMeteoWeatherMapsKnownCodesAndRejectsInvalidPayloads() {
        assertEquals(TrustedWeatherKind.CLEAR, parseOpenMeteoWeather("""{"current":{"weather_code":0}}""")?.kind)
        assertEquals(TrustedWeatherKind.CLOUDY, parseOpenMeteoWeather("""{"current":{"weather_code":3}}""")?.kind)
        assertEquals(TrustedWeatherKind.RAIN, parseOpenMeteoWeather("""{"current":{"weather_code":61}}""")?.kind)
        assertEquals(TrustedWeatherKind.SNOW, parseOpenMeteoWeather("""{"current":{"weather_code":73}}""")?.kind)
        assertEquals(true, parseOpenMeteoWeather("""{"current":{"weather_code":0}}""")?.trusted)

        assertNull(parseOpenMeteoWeather("""{}"""))
        assertNull(parseOpenMeteoWeather("""{"current":{}}"""))
        assertNull(parseOpenMeteoWeather("""{"current":{"weather_code":null}}"""))
        assertNull(parseOpenMeteoWeather("""{"current":{"weather_code":999}}"""))
        assertNull(parseOpenMeteoWeather("not json"))
    }
}
