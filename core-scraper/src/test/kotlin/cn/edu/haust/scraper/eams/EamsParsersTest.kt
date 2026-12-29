package cn.edu.haust.scraper.eams

import cn.edu.haust.scraper.model.DataTrustLevel
import cn.edu.haust.scraper.model.ScrapeResult
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EamsParsersTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val fetchedAt = 1_797_196_800_000L

    @Test
    fun parsesActivityBitmapsAndMergesOnlyMatchingConsecutivePeriods() {
        val html = fixture("eams-timetable-activities.html")
        assertEquals(EamsMeta("900001", "901", "2026-2027学年1学期"), CourseTableParser.extractMeta(html))
        val result = CourseTableParser.parse(html, fetchedAtEpochMs = fetchedAt)
        assertEquals(fetchedAt, (result as ScrapeResult.TrustedData).fetchedAtEpochMs)
        val (monday, differentRoom, saturday, sunday) = result.data
        assertEquals(4, result.data.size)
        assertEquals("MA101.01", monday.id)
        assertEquals("高等数学（上）", monday.name)
        assertEquals("教师甲", monday.teacher)
        assertEquals("公教1-201", monday.room)
        assertEquals(1, monday.dayOfWeek)
        assertEquals(1 to 2, monday.startPeriod to monday.endPeriod)
        assertEquals((1..16).toList(), monday.weeks)
        assertEquals(3 to 3, differentRoom.startPeriod to differentRoom.endPeriod)
        assertEquals("公教1-202", differentRoom.room)

        assertEquals(6, saturday.dayOfWeek)
        assertEquals(3 to 4, saturday.startPeriod to saturday.endPeriod)
        assertEquals("机械制图 A（周末）", saturday.name)
        assertEquals("教师乙、教师丙", saturday.teacher)
        assertEquals((1..16 step 2).toList(), saturday.weeks)
        assertEquals(7, sunday.dayOfWeek)
        assertEquals(11 to 11, sunday.startPeriod to sunday.endPeriod)
        assertEquals("教师丁", sunday.teacher)
        assertEquals(listOf(2, 6, 12, 52), sunday.weeks)
        assertEquals("2,6,12,52", sunday.weeksText)
    }

    @Test
    fun readsRenderedTheoryRowsAndMaintainsWeekContextAcrossContinuations() {
        val html = fixture("eams-timetable-rendered.html")
        val meta = CourseTableParser.extractMeta(html)
        assertEquals("900002", meta.ids)
        assertEquals("901", meta.semesterId)
        val theory = data(CourseTableParser.parse(html)).filterNot { it.isExperiment }
        assertEquals(2, theory.size)
        val (saturday, sunday) = theory
        assertEquals("000123", saturday.id)
        assertEquals("周末选修课", saturday.name)
        assertEquals(2.0, saturday.credits)
        assertEquals(6, saturday.dayOfWeek)
        assertEquals(3 to 4, saturday.startPeriod to saturday.endPeriod)
        assertEquals((2..16 step 2).toList(), saturday.weeks)
        assertEquals(7, sunday.dayOfWeek)
        assertEquals(5 to 6, sunday.startPeriod to sunday.endPeriod)
        assertEquals(listOf(12), sunday.weeks)
        assertEquals("公教2-105", sunday.room)
    }

    @Test
    fun readsExperimentRowsWithCombinedAndSeparateTimeColumnsAndRowSpans() {
        val experiments = data(CourseTableParser.parse(fixture("eams-timetable-rendered.html"))).filter { it.isExperiment }
        assertEquals(5, experiments.size)
        val oscilloscope = experiments.single { "示波器" in it.name }
        assertEquals("大学物理实验 · 示波器的使用", oscilloscope.name)
        assertEquals("工科楼B302", oscilloscope.room)
        assertEquals(6, oscilloscope.dayOfWeek)
        assertEquals(5 to 6, oscilloscope.startPeriod to oscilloscope.endPeriod)
        assertEquals(listOf(12), oscilloscope.weeks)

        val calibration = experiments.filter { "电表" in it.name }.sortedBy { it.weeks.single() }
        assertEquals(listOf(7, 6), calibration.map { it.dayOfWeek })
        assertEquals(listOf(listOf(14), listOf(16)), calibration.map { it.weeks })
        assertTrue(calibration.all { it.teacher == "教师乙" && it.name == "大学物理实验 · 电表校准" })

        val counter = experiments.filter { "计数器" in it.name }
        assertEquals(listOf(1 to 2, 4 to 4), counter.map { it.startPeriod to it.endPeriod })
        assertTrue(counter.all { it.weeks == listOf(10, 12) && it.dayOfWeek == 7 })
        assertFalse(experiments.any { "自主预约" in it.name })
    }

    @Test
    fun readsAnExperimentListAndKeepsParityLocalToItsRange() {
        val html = """
            <div class="experiment-list"><dl>
              <dt>实验课程</dt><dd>物理实验</dd><dt>实验项目</dt><dd>测量误差</dd>
              <dt>实验地点</dt><dd>实验楼301</dd><dt>实验时间</dt><dd>第1-5周(单),第6-10周(双) 星期天[9-12节]</dd>
            </dl></div>
        """.trimIndent()
        val experiment = data(CourseTableParser.parse(html)).single()
        assertEquals(listOf(1, 3, 5, 6, 8, 10), experiment.weeks)
        assertEquals(7, experiment.dayOfWeek)
        assertEquals(9 to 12, experiment.startPeriod to experiment.endPeriod)
        assertTrue(experiment.isExperiment)
    }

    @Test
    fun distinguishesAnEmptyTimetableFromMissingOrMalformedActivities() {
        val empty = fixture("eams-timetable-empty.html")
        assertEquals(ScrapeResult.TrustedEmpty(fetchedAt), CourseTableParser.parse(empty, fetchedAtEpochMs = fetchedAt))
        assertEquals("901", CourseTableParser.extractMeta(empty).semesterId)
        val broken = fixture("eams-timetable-activities.html").replace("5 * unitCount + 2", "7 * unitCount + 2")
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, CourseTableParser.parse(broken).trustLevel)
        val unplaced = empty.replace("</script>", """a = new TaskActivity("oops");</script>""")
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, CourseTableParser.parse(unplaced).trustLevel)
        val commentOnly = """<div>课表正在加载</div><script>/* var table0 = new TaskTable(); */</script>"""
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, CourseTableParser.parse(commentOnly).trustLevel)
    }

    @Test
    fun identifiesCasAndWebVpnRedirectsBeforeLookingAtTables() {
        val cas = fixture("eams-cas-login.html")
        val redirect = """<meta http-equiv="refresh" content="0; url=https://webvpn.haust.edu.cn/auth.htm">"""
        for (html in listOf(cas, redirect)) {
            assertEquals(DataTrustLevel.AUTH_EXPIRED, CourseTableParser.parse(html).trustLevel)
            assertEquals(DataTrustLevel.AUTH_EXPIRED, GradesParser.parse(html).trustLevel)
            assertEquals(DataTrustLevel.AUTH_EXPIRED, ExamsParser.parse(html).trustLevel)
        }
        val blankCasUrl = "https://cas.haust.edu.cn/cas/login?service=redacted"
        assertEquals(DataTrustLevel.AUTH_EXPIRED, ExamsParser.parse("", blankCasUrl).trustLevel)
    }

    @Test
    fun doesNotTrustGenericPagesAndRateLimitResponses() {
        for (html in listOf("", "<html><body>请不要过快点击</body></html>", "<table><tr><td>暂无数据</td></tr></table>")) {
            assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, CourseTableParser.parse(html).trustLevel)
            assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, GradesParser.parse(html).trustLevel)
            assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, ExamsParser.parse(html).trustLevel)
        }
    }

    @Test
    fun summarizesGradeHistoryIncludingFailedZeroGpaAndRetakes() {
        val summary = data(GradesParser.parse(fixture("eams-grades-history.html")))
        assertEquals(6, summary.items.size)
        assertEquals(10.0, summary.totalCredits, 0.0)
        assertEquals(2.75, summary.weightedGpa, 0.000001)
        assertEquals(81.25, requireNotNull(summary.averageScore), 0.000001)
        assertEquals(4, summary.passedCount)
        assertEquals(1, summary.failedCount)
        assertEquals("必修", summary.items.first().category)
        assertEquals("CS110", summary.items.single { it.isRetake }.courseCode)
        assertEquals("2026-2027-2", summary.items.single { it.isRetake }.semester)
        assertFalse(summary.items[1].passed)
        assertEquals("合格", summary.items[3].scoreText)
        assertNull(summary.items[3].numericScore)
        assertNull(summary.items[3].gpa)
        assertNull(summary.items.last().gpa)
    }

    @Test
    fun parsesGradeSearchAndValidEmptyGradeTables() {
        val html = fixture("eams-grades-search.html")
        val summary = data(GradesParser.parse(html))
        assertEquals(12.25 / 6, summary.weightedGpa, 0.000001)
        assertFalse(summary.items.first().passed)
        assertTrue(summary.items.last().isRetake)
        assertEquals(85.0, summary.averageScore)
        assertEquals("2026-2027学年第2学期", summary.items.last().semester)
        val empty = Jsoup.parse(html).apply { select("tbody").html("<tr><td colspan='7'>暂无成绩</td></tr>") }
        assertEquals(DataTrustLevel.TRUSTED_EMPTY, GradesParser.parse(empty.outerHtml()).trustLevel)
        val invalid = html.replace("<td>2.5</td>", "<td>未知</td>")
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, GradesParser.parse(invalid).trustLevel)
    }

    @Test
    fun parsesHaustRealEamsGradesWithFinalAndTotalScoreHeaders() {
        val html = """
            <html><body>
            <table class="gridtable">
              <thead>
                <tr>
                  <th>学年学期</th><th>课程代码</th><th>课程序号</th><th>课程名称</th><th>课程类别</th>
                  <th>学分</th><th>平时</th><th>期中</th><th>期末</th><th>总评</th><th>最终</th><th>绩点</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>2025-2026 2</td><td>CS201</td><td>CS201.01</td><td>数据结构</td><td>专业必修</td>
                  <td>4.0</td><td>90</td><td>--</td><td>82</td><td>85</td><td>88</td><td>3.8</td>
                </tr>
                <tr>
                  <td>2025-2026 2</td><td>MA202</td><td>MA202.01</td><td>概率论</td><td>公共必修</td>
                  <td>3.0</td><td>80</td><td>--</td><td>76</td><td>78</td><td>--</td><td>2.8</td>
                </tr>
                <tr>
                  <td colspan="12">总计：总学分 7.0</td>
                </tr>
              </tbody>
            </table>
            </body></html>
        """.trimIndent()
        val summary = data(GradesParser.parse(html))
        assertEquals(2, summary.items.size)
        assertEquals("88", summary.items[0].scoreText)
        assertEquals(88.0, summary.items[0].numericScore)
        assertEquals("78", summary.items[1].scoreText)
        assertEquals(78.0, summary.items[1].numericScore)
        assertEquals(7.0, summary.totalCredits, 0.0)
        assertEquals(2, summary.passedCount)
    }

    @Test
    fun resolvesActTeacherNameJoinExpressionsInTaskActivity() {
        val bitmap = "0" + "1".repeat(16) + "0".repeat(36)
        val html = """
            <html><body><script>
            var table0 = new CourseTable(2026, 84);
            var unitCount = 12;
            var actTeachers = [{id:1,name:"王锋叶"}];
            var actTeacherId = [];
            var actTeacherName = [];
            for (var i = 0; i < actTeachers.length; i++) {
              actTeacherId.push(actTeachers[i].id);
              actTeacherName.push(actTeachers[i].name);
            }
            var activity = new TaskActivity(actTeacherId.join(','), actTeacherName.join(','), "CS101.01", "程序设计", "101", "公教1-201", "$bitmap");
            index = 0 * unitCount + 0;
            table0.activities[index][table0.activities[index].length] = activity;
            var teachers = [{id:2,name:"李四"}];
            var teacherName = [];
            var activity2 = new TaskActivity(teacherId.join(','), teacherName.join(','), "CS102.01", "算法", "102", "公教1-202", "$bitmap");
            index = 1 * unitCount + 2;
            table0.activities[index][table0.activities[index].length] = activity2;
            var activity3 = new TaskActivity(unknownId.join(','), unknownName.join(','), "CS103.01", "导论", "103", "公教1-203", "$bitmap");
            index = 2 * unitCount + 4;
            table0.activities[index][table0.activities[index].length] = activity3;
            </script></body></html>
        """.trimIndent()
        val courses = data(CourseTableParser.parse(html))
        assertEquals(3, courses.size)
        assertEquals("王锋叶", courses[0].teacher)
        assertEquals("李四", courses[1].teacher)
        assertEquals("", courses[2].teacher)
    }

    @Test
    fun parsesExamFieldsAndAllowsUnassignedSeats() {
        val exams = data(ExamsParser.parse(fixture("eams-exams.html")))
        assertEquals(2, exams.size)
        assertEquals(
            ExamItem("exam-9001", "高等数学", "2027-01-06", "08:30-10:30", "开元公教1-201", "08", "正常考试", "2026-2027学年1学期"),
            exams.first(),
        )
        assertEquals("", exams.last().seatNumber)
        assertNotEquals(exams.first().id, exams.last().id)
        assertEquals("尚未入座", exams.last().status)
    }

    @Test
    fun acceptsBothExamEmptyFormsAndRejectsIncompleteRows() {
        val html = fixture("eams-exams.html")
        val emptyTable = Jsoup.parse(html).apply { select("tbody").empty() }
        val notice = fixture("eams-exams-empty.html")
        assertEquals(ScrapeResult.TrustedEmpty(fetchedAt), ExamsParser.parse(notice, fetchedAtEpochMs = fetchedAt))
        assertEquals(DataTrustLevel.TRUSTED_EMPTY, ExamsParser.parse(emptyTable.outerHtml()).trustLevel)
        val invalid = html.replace("<td>高等数学</td>", "")
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, ExamsParser.parse(invalid).trustLevel)
    }

    @Test
    fun buildsPerPeriodSegmentsAndKeepsAnInProgressSessionDuringBreaks() {
        val monday = LocalDate.of(2026, 11, 23)
        val course = course(day = 1, periods = 1..5, weeks = listOf(1))
        val slots = LiveSessionBuilder.build(listOf(course), monday, at(monday, "08:50"), 15, daysAhead = 1)
        assertEquals(2, slots.size)
        val (morning, afternoon) = slots
        assertEquals("08:00-11:40", morning.timeText)
        assertEquals("2026-11-23:1:高等数学", morning.muteKey)
        assertEquals(at(monday, "07:45"), morning.remindAtMs)
        assertEquals(at(monday, "08:00"), morning.startAtMs)
        assertEquals(at(monday, "11:40"), morning.endAtMs)
        assertEquals(
            listOf("08:00" to "08:45", "08:55" to "09:40", "10:00" to "10:45", "10:55" to "11:40")
                .map { at(monday, it.first) to at(monday, it.second) },
            morning.segments,
        )
        assertEquals("14:00-14:45", afternoon.timeText)
        assertEquals(listOf(afternoon), LiveSessionBuilder.build(listOf(course), monday, morning.endAtMs, 15))
        assertEquals(morning, Json.decodeFromString<ScheduledLiveSlot>(Json.encodeToString(morning)))
    }

    @Test
    fun buildsSortedWeekendSessionsAndUsesTheNewTeachingWeekOnMonday() {
        val termStart = LocalDate.of(2026, 5, 4)
        val saturday = termStart.plusDays(5)
        val sunday = termStart.plusDays(6)
        val secondMonday = termStart.plusDays(7)
        val courses = listOf(
            course(day = 1, periods = 1..2, weeks = listOf(2)),
            course(day = 7, periods = 12..12, weeks = listOf(1)),
            course(day = 6, periods = 6..6, weeks = listOf(1)),
            course(day = 7, periods = 1..2, weeks = listOf(2)),
        )
        val slots = LiveSessionBuilder.build(courses, termStart, at(saturday, "07:00"), 0, daysAhead = 3)
        assertEquals(
            listOf(at(saturday, "15:20"), at(sunday, "21:10"), at(secondMonday, "08:00")),
            slots.map { it.startAtMs },
        )
        assertEquals(at(sunday, "21:55"), slots[1].endAtMs)
        assertEquals(2, LiveSessionBuilder.build(courses, termStart, at(saturday, "07:00"), 0, daysAhead = 2).size)
        assertTrue(LiveSessionBuilder.build(courses, termStart, at(termStart.minusDays(1), "07:00"), 0, daysAhead = 1).isEmpty())
        assertEquals(LocalTime.of(20, 40) to LocalTime.of(21, 25), PeriodSchedule.timesFor(12, LocalDate.of(2026, 10, 1)))
        assertEquals(LocalTime.of(21, 10) to LocalTime.of(21, 55), PeriodSchedule.timesFor(12, LocalDate.of(2026, 9, 30)))
    }

    @Test
    fun enrichesScriptedActivitiesWithTheoryTableMetadataAndUnscheduledOnlineCourses() {
        val bitmap = "0" + "1".repeat(16) + "0".repeat(36)
        val html = """
            <html><body>
            <script>
            var table0 = new CourseTable(2026, 220);
            var unitCount = 12;
            var actTeachers = [{id:1,name:"教师甲"}];
            var actTeacherName = [];
            var actTeacherId = [];
            var activity = new TaskActivity(actTeacherId.join(','), actTeacherName.join(','), "38325(1511088.001)", "电影音乐(1511088.001)", "660", "开元公教5-415多媒体(开元校区)", "$bitmap");
            index = 1 * unitCount + 9;
            table0.activities[index][table0.activities[index].length] = activity;
            </script>
            <table>
              <tr><th>序号</th><th>课程</th><th>任课教师</th><th>学分</th><th>总学时</th><th>讲授学时</th><th>上机学时</th><th>起止周</th><th>上课人数</th><th>课程类别</th><th>考核方式</th><th>时间</th><th>地点</th></tr>
              <tr><td>1</td><td>[1511088]电影音乐</td><td>教师甲</td><td>2</td><td>32</td><td>32</td><td>0</td><td>1-16</td><td>180</td><td>艺体教育类</td><td>考查</td><td>[1-16]</td><td>星期二[10-11节]</td><td>开元公教5-415多媒体</td></tr>
              <tr><td>2</td><td>[6111707]网络空间安全概论</td><td></td><td>2</td><td>28</td><td>28</td><td>0</td><td>2-14</td><td>190</td><td>自然科学类</td><td>考查</td><td></td><td></td><td></td></tr>
            </table>
            </body></html>
        """.trimIndent()
        val courses = data(CourseTableParser.parse(html))
        assertEquals(2, courses.size)
        val music = courses.single { it.code == "1511088" }
        assertEquals(2.0, music.credits!!, 0.0)
        assertEquals("艺体教育类", music.category)
        assertEquals(2, music.dayOfWeek)
        assertEquals(10 to 10, music.startPeriod to music.endPeriod)
        val online = courses.single { it.code == "6111707" }
        assertEquals("网络空间安全概论", online.name)
        assertEquals(2.0, online.credits!!, 0.0)
        assertEquals("自然科学类", online.category)
        assertEquals(0, online.dayOfWeek)
        assertEquals(0, online.startPeriod)
    }

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/fixtures/$name")).readText(Charsets.UTF_8)

    private fun <T> data(result: ScrapeResult<T>): T {
        assertTrue("Expected trusted data, got $result", result is ScrapeResult.TrustedData)
        return (result as ScrapeResult.TrustedData).data
    }

    private fun course(day: Int, periods: IntRange, weeks: List<Int>) =
        CourseItem("MA101", "高等数学", "教师甲", "公教1-201", day, periods.first, periods.last, weeks, weeks.joinToString(","))

    private fun at(date: LocalDate, time: String): Long =
        date.atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
}
