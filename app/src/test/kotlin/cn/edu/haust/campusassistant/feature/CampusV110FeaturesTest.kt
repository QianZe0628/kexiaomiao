package cn.edu.haust.campusassistant.feature

import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.academics.GradeRadarEngine
import cn.edu.haust.campusassistant.feature.electricity.ElectricitySample
import cn.edu.haust.campusassistant.feature.electricity.ElectricityTrendCalculator
import cn.edu.haust.campusassistant.feature.electricity.ElectricityTrendUrgency
import cn.edu.haust.campusassistant.feature.focus.AmbientNoiseKind
import cn.edu.haust.campusassistant.feature.focus.AmbientNoiseSynthesizer
import cn.edu.haust.campusassistant.feature.focus.FocusSessionRecord
import cn.edu.haust.campusassistant.feature.focus.FocusStatsCalculator
import cn.edu.haust.campusassistant.feature.main.ShellRouteTarget
import cn.edu.haust.campusassistant.feature.main.resolveShellRoute
import cn.edu.haust.campusassistant.feature.notices.NoticeKeywordMatcher
import cn.edu.haust.campusassistant.feature.schedule.FreeSlotMatcher
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.notices.NoticeListItem
import cn.edu.haust.scraper.notices.NoticeSourceKind
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import cn.edu.haust.campusassistant.feature.focus.activeFocusMillis
import org.junit.Test

class CampusV110FeaturesTest {

    @Test
    fun gradeRadar_detectsOnlyNewlyPublishedOrUpdatedGrades() {
        val g1 = GradeItem(
            courseCode = "MATH101", courseName = "高等数学", semester = "2026-2027-1",
            credits = 4.0, scoreText = "91", numericScore = 91.0, gpa = 4.1, category = "必修课", passed = true,
        )
        val g2Pending = GradeItem(
            courseCode = "PHY101", courseName = "大学物理", semester = "2026-2027-1",
            credits = 3.0, scoreText = "未公布", numericScore = null, gpa = null, category = "必修课", passed = true,
        )
        val g2Published = g2Pending.copy(scoreText = "88", numericScore = 88.0, gpa = 3.8)
        val g3New = GradeItem(
            courseCode = "CS201", courseName = "数据结构", semester = "2026-2027-1",
            credits = 3.5, scoreText = "95", numericScore = 95.0, gpa = 4.5, category = "必修课", passed = true,
        )

        // First-time baseline empty -> never spams alerts
        assertTrue(GradeRadarEngine.diffNewGrades(emptyMap(), listOf(g1, g2Pending)).isEmpty())

        val beforeEnrollment = GradeRadarEngine.fingerprintMap(listOf(g1))
        assertTrue(GradeRadarEngine.diffNewGrades(beforeEnrollment, listOf(g2Pending)).isEmpty())
        assertTrue(GradeRadarEngine.diffNewGrades(beforeEnrollment, listOf(g2Pending.copy(scoreText = " "))).isEmpty())

        val baseline = GradeRadarEngine.fingerprintMap(listOf(g1, g2Pending))
        val alerts = GradeRadarEngine.diffNewGrades(baseline, listOf(g1, g2Published, g3New), nowMs = 1000L)
        assertEquals(2, alerts.size)
        assertEquals(setOf("大学物理", "数据结构"), alerts.map { it.courseName }.toSet())
        assertEquals("88", alerts.first { it.courseName == "大学物理" }.scoreText)
    }

    @Test
    fun noticeKeywordMatcher_highlightsAndFiltersOnlyUnseenMatches() {
        val n1 = NoticeListItem(
            key = "jwc:1", id = "1", sourceKind = NoticeSourceKind.JWC, sourceId = "jwc",
            sourceName = "教务处", title = "关于2026年本科生国家奖学金评审的通知",
            date = "2026-12-29", url = "https://jwc.haust.edu.cn/1",
        )
        val n2 = NoticeListItem(
            key = "jwc:2", id = "2", sourceKind = NoticeSourceKind.JWC, sourceId = "jwc",
            sourceName = "教务处", title = "关于冬季校园供暖维护的通知",
            date = "2026-12-29", url = "https://jwc.haust.edu.cn/2",
        )
        val n3 = NoticeListItem(
            key = "jwc:3", id = "3", sourceKind = NoticeSourceKind.JWC, sourceId = "jwc",
            sourceName = "教务处", title = "英语四六级与补考考场安排汇总",
            date = "2026-12-30", url = "https://jwc.haust.edu.cn/3",
        )
        val keywords = setOf("奖学金", "四六级", "补考")

        assertEquals(listOf("奖学金"), NoticeKeywordMatcher.matchedKeywords(n1.title, n1.sourceName, keywords))
        assertTrue(NoticeKeywordMatcher.matchedKeywords(n2.title, n2.sourceName, keywords).isEmpty())
        assertEquals(listOf("四六级", "补考"), NoticeKeywordMatcher.matchedKeywords(n3.title, n3.sourceName, keywords))

        val fresh = NoticeKeywordMatcher.filterNewMatches(listOf(n1, n2, n3), keywords, alreadySeenKeys = setOf("jwc:1"))
        assertEquals(1, fresh.size)
        assertEquals("jwc:3", fresh.single().first.key)
    }

    @Test
    fun electricityTrend_ignoresRechargeSpikesAndPredictsRunOutAccurately() {
        val dayMs = 24L * 3600_000L
        val t0 = LocalDate.of(2026, 12, 20).atTime(10, 0).atZone(CampusZone).toInstant().toEpochMilli()
        val samples = listOf(
            ElectricitySample(t0, kwh = 40.0, yuan = 22.0),
            ElectricitySample(t0 + dayMs, kwh = 30.0, yuan = 16.5),       // -10 kWh/day
            ElectricitySample(t0 + 2 * dayMs, kwh = 80.0, yuan = 44.0),   // Recharge jump (+50 kWh) -> must be skipped!
            ElectricitySample(t0 + 3 * dayMs, kwh = 70.0, yuan = 38.5),   // -10 kWh/day
            ElectricitySample(t0 + 4 * dayMs, kwh = 15.0, yuan = 8.25),   // -55 kWh? Wait let's keep steady 10/day on final
        ).dropLast(1) + listOf(
            ElectricitySample(t0 + 4 * dayMs, kwh = 60.0, yuan = 33.0),   // -10 kWh/day
            ElectricitySample(t0 + 9 * dayMs, kwh = 10.0, yuan = 5.5),    // -50 kWh over 5 days = 10 kWh/day, 1.0 day left!
        )

        val summary = ElectricityTrendCalculator.analyze(samples, nowMs = t0 + 9 * dayMs)
        assertNotNull(summary)
        summary!!
        assertEquals("度", summary.unitLabel)
        assertEquals(1, summary.rechargeCount)
        assertEquals(10.0, summary.dailyUsage!!, 0.05)
        assertEquals(1.0, summary.daysRemaining!!, 0.05)
        assertEquals(ElectricityTrendUrgency.CRITICAL, summary.urgency)
        assertNotNull(summary.predictedRunOutDateLabel)
        assertTrue(summary.points.any { it.isRechargeJump })
    }

    @Test
    fun freeSlotMatcher_encodesAnonymouslyAndComputesMultiPersonCommonFreeSlots() {
        val myCourses = listOf(
            CourseItem("c1", "高等数学(秘密课名)", "张老师", "公教1-101", dayOfWeek = 1, startPeriod = 1, endPeriod = 4, weeks = (1..18).toList(), weeksText = "1-18周"),
            CourseItem("c2", "操作系统", "李老师", "公教2-202", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = (1..18).toList(), weeksText = "1-18周"),
        )
        val friendCourses = listOf(
            CourseItem("f1", "大学物理", "王老师", "公教3-303", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = (1..18).toList(), weeksText = "1-18周"),
        )

        val myCode = FreeSlotMatcher.encodeWeekMask(myCourses, week = 18)
        assertTrue(myCode.startsWith("KXM1-W18-"))
        assertFalse(myCode.contains("高等数学"))
        assertFalse(myCode.contains("公教"))

        val friendCode = FreeSlotMatcher.encodeWeekMask(friendCourses, week = 18)
        val decodedFriend = FreeSlotMatcher.decodeWeekMask("兄弟这是我的空闲码：$friendCode 一起约饭", label = "室友A")
        assertNotNull(decodedFriend)
        assertEquals(18, decodedFriend!!.week)
        assertEquals("室友A", decodedFriend.label)
        assertTrue(decodedFriend.isBusy(1, 5))
        assertFalse(decodedFriend.isBusy(1, 1))

        val common = FreeSlotMatcher.computeCommonFree(
            listOf(FreeSlotMatcher.buildBusyMask(myCourses, 18), decodedFriend.busyBits),
            includeWeekend = false,
        )
        assertEquals(2, common.participantCount)
        // Monday 1-4 busy by me, 5-8 busy by friend, 9-12 free for both!
        assertFalse(common.isAllFree(1, 2))
        assertFalse(common.isAllFree(1, 6))
        assertTrue(common.isAllFree(1, 9))
        assertTrue(common.isAllFree(3, 1))
        assertTrue(common.blocks.any { it.dayOfWeek == 1 && it.startPeriod == 9 && it.endPeriod == 12 })
        assertNull(FreeSlotMatcher.decodeWeekMask("不含空闲码的普通文本"))
    }

    @Test
    fun focusMode_synthesizesCleanAmbientNoiseAndComputesStreakStats() {
        assertEquals(0, AmbientNoiseSynthesizer.synthesizeLoop(AmbientNoiseKind.OFF).size)
        for (kind in listOf(AmbientNoiseKind.WINTER_RAIN, AmbientNoiseKind.SNOW_WIND, AmbientNoiseKind.LIBRARY)) {
            val pcm = AmbientNoiseSynthesizer.synthesizeLoop(kind)
            assertEquals(AmbientNoiseSynthesizer.SAMPLE_RATE * AmbientNoiseSynthesizer.LOOP_SECONDS, pcm.size)
            assertTrue("Expected audible non-zero PCM for $kind", pcm.any { it != 0.toShort() })
        }

        val today = LocalDate.of(2026, 12, 30)
        fun epoch(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(CampusZone).toInstant().toEpochMilli()
        val records = listOf(
            FocusSessionRecord(epoch(today, 10), 25, "高数刷题"),
            FocusSessionRecord(epoch(today, 14), 45, "高数刷题"),
            FocusSessionRecord(epoch(today.minusDays(1), 20), 30, "英语四六级"),
            FocusSessionRecord(epoch(today.minusDays(2), 19), 25, "期末复习"),
            FocusSessionRecord(epoch(today.minusDays(4), 19), 25, "期末复习"), // gap at day -3 breaks streak
        )
        val summary = FocusStatsCalculator.summarize(records, today)
        assertEquals(70, summary.todayMinutes)
        assertEquals(150, summary.totalMinutes)
        assertEquals(5, summary.sessionCount)
        assertEquals(3, summary.streakDays)
        assertEquals("高数刷题", summary.favoriteTag)
        assertEquals(ShellRouteTarget.FOCUS, resolveShellRoute("focus"))
    }

    @Test
    fun focusTimeCountsDelayedTicksAndExcludesPausedTime() {
        val beforePause = activeFocusMillis(0L, 1000L, 4450L)
        assertEquals(3450L, beforePause)
        assertEquals(60000L, activeFocusMillis(beforePause, 10000L, 66550L))
        assertEquals(beforePause, activeFocusMillis(beforePause, 10000L, 10L))
    }
}
