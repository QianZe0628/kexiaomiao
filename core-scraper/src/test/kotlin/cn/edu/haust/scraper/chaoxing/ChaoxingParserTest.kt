package cn.edu.haust.scraper.chaoxing

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingParserTest {
    @Test
    fun detectsLegacyLoginUrlsAndHtml() {
        assertTrue(ChaoxingParser.isLoginUrl(ChaoxingParser.LOGIN_URL))
        assertTrue(ChaoxingParser.isLoginUrl("http://PASSPORT2.chaoxing.com:8080/redirect"))
        assertFalse(ChaoxingParser.isLoginUrl("https://passport2.chaoxing.com.example.org/login"))
        assertFalse(ChaoxingParser.isLoginUrl("https://passport2.chaoxing.com@evil.example/login"))
        assertFalse(ChaoxingParser.isLoginUrl("ftp://passport2.chaoxing.com/login"))
        assertFalse(ChaoxingParser.isLoginUrl("/login"))
        assertTrue(ChaoxingParser.isLoginHtml("<p>登录已过期</p>"))
        assertTrue(ChaoxingParser.isLoginHtml("<title>账号登录</title><input type='password'>"))
        assertFalse(ChaoxingParser.isLoginHtml("<title>账号登录</title><input type='text'>"))
        assertFalse(ChaoxingParser.isLoginHtml("<script>请先登录</script><span hidden>请重新登录</span>"))
    }

    @Test
    fun parsesWorkRowsFromTheFirstMatchingList() {
        val html = """
            <ul class="nav"><li><p>导航</p><span>菜单</span></li></ul>
            <ul class="nav">
              <li data="/work/task?taskrefId=w1&amp;workId=ignored&amp;courseid=42&amp;clazzId=c1">
                <div role="option">
                  <p>第一章&nbsp; <b>练习</b></p><span class="status-pending">未提交</span><span>高数</span>
                  <div class="fr"> 剩余 2 小时 </div>
                </div>
              </li>
              <li><a href="http://mooc1.chaoxing.com/work/w2?workId=w2&amp;classId=c2">入口</a>
                <div class="tit">物理实验</div><span class="status">已互评</span><span>物理</span>
              </li>
              <li class="timeOut" data-url="/work/w3?workId=w3">
                <h3>课程作业</h3><span class="status"></span><span>物理</span>
              </li>
              <li><p>另一项作业</p><span>未交</span><span>物理</span><div class="time">无法提交</div></li>
              <li class="loading"><p>加载中</p><span>请稍等</span></li>
              <li hidden data="/work/w4"><p>隐藏作业</p></li>
              <li><p>无关内容</p></li>
            </ul>
        """.trimIndent()

        val works = ChaoxingParser.parseWorkListHtml(html)
        assertEquals(
            ChaoxingWork(
                workId = "w1", courseId = "42", clazzId = "c1", title = "第一章 练习", course = "高数",
                leftTime = "剩余 2 小时", status = "未提交", uncommitted = true,
                url = "https://mooc1-api.chaoxing.com/work/task?taskrefId=w1&workId=ignored&courseid=42&clazzId=c1",
            ),
            works[0],
        )
        assertEquals(listOf("w1", "w2", "w3", ""), works.map { it.workId })
        assertEquals("c2", works[1].clazzId)
        assertFalse(works[1].uncommitted)
        assertEquals("https://mooc1.chaoxing.com/work/w2?workId=w2&classId=c2", works[1].url)
        assertTrue(works[2].uncommitted)
        assertTrue(works[2].expired)
        assertEquals("已过期", works[2].status)
        assertTrue(works[3].expired)
        assertEquals(ChaoxingParser.WORK_URL, works[3].url)
    }

    @Test
    fun parsesMobileExamsAndKeepsOnlyTrustedChaoxingLinks() {
        val html = """
            <ul class="ks_list">
              <li data-url="//mooc1.chaoxing.com/exam/view?examId=e1&amp;courseId=42&amp;clazzId=c1&amp;courseName=Linear+Algebra">
                <dl><dt>线性<em>代数</em>测验</dt><dd>剩余 1 小时</dd></dl>
                <span class="ks_state">答题中</span>
              </li>
              <li data="https://mooc1.chaoxing.com.evil.example/?examId=bad" data-course-name="物理">
                <dl><dt>物理单元测试</dt></dl>
                <div class="ks_pic"><img src="/img/ks_02.png"></div><div class="fr">已结束</div>
              </li>
              <li><p>英语期中</p><div class="status">待批阅</div><div class="course-name">英语</div></li>
              <li data="https://me@mooc1.chaoxing.com/exam/view?examId=bad"><div class="tit">其他考试</div></li>
              <li class="empty">暂无考试</li>
            </ul>
        """.trimIndent()

        val exams = ChaoxingParser.parseExamListHtml(html)
        assertEquals(listOf("e1", "", "", ""), exams.map { it.examId })
        assertEquals("线性代数测验", exams[0].title)
        assertEquals("42", exams[0].courseId)
        assertEquals("c1", exams[0].classId)
        assertEquals("Linear Algebra", exams[0].course)
        assertEquals("剩余 1 小时", exams[0].timeLeft)
        assertTrue(exams[0].inProgress)
        assertEquals("物理", exams[1].course)
        assertEquals("已过期", exams[1].status)
        assertEquals(ChaoxingParser.EXAM_URL, exams[1].url)
        assertTrue(exams[1].expired)
        assertFalse(exams[1].inProgress)
        assertTrue(exams[2].finished)
        assertEquals("英语", exams[2].course)
        assertEquals(ChaoxingParser.EXAM_URL, exams[3].url)
    }

    @Test
    fun parsesDesktopExamRowsAndPrefersReferParameters() {
        val html = """
            <table class="dataTable">
              <tr class="dataTr"><td>1</td><td>补充考试</td><td>2026-12-10 09:00 ~ 11:00</td><td></td>
                <td>已结束</td><td>已提交</td><td></td><td></td>
                <td onclick="go('/unused?examId=ignored')"><a onclick="go('/exam/detail?examId=stale&amp;moocId=42&amp;refer=%2Fdetails%3FexamId%3De1%26clazzid%3Dc1%26courseName%3DLinear%2BAlgebra')">详情</a></td>
              </tr>
              <tr class="dataTr" data-course-name="物理"><td>2</td><td>另一场考试</td><td>距离开考还有1天</td><td></td>
                <td>未开考</td><td></td><td></td><td></td><td onclick="go('javascript:alert(1)')"></td>
              </tr>
              <tr class="dataTr"><td>占位行</td></tr>
            </table>
        """.trimIndent()

        val (first, second) = ChaoxingParser.parseExamListHtml(html).also { assertEquals(2, it.size) }
        assertEquals("e1", first.examId)
        assertEquals("42", first.courseId)
        assertEquals("c1", first.classId)
        assertEquals("Linear Algebra", first.course)
        assertEquals("补充考试", first.title)
        assertEquals("已提交", first.status)
        assertEquals("2026-12-10 09:00 ~ 11:00", first.timeLeft)
        assertTrue(first.url.startsWith("https://mooc1.chaoxing.com/exam/detail?"))
        assertTrue(first.finished)
        assertTrue(first.expired)
        assertEquals("物理", second.course)
        assertEquals("未开考", second.status)
        assertEquals(ChaoxingParser.EXAM_TABLE_URL, second.url)
    }

    @Test
    fun ignoresEmptyListsAndUnrelatedMarkup() {
        assertTrue(ChaoxingParser.parseWorkListHtml("<ul class='nav'><li class='empty'>暂无作业</li></ul>").isEmpty())
        assertTrue(ChaoxingParser.parseExamListHtml("<ul class='ks_list'><li class='empty'>暂无考试</li></ul>").isEmpty())
        assertTrue(ChaoxingParser.parseExamListHtml("<ul><li><p>无关页面</p></li></ul>").isEmpty())
    }

    @Test
    fun mergesByIdOrTitleWhilePreservingPrimaryOrderAndState() {
        val primary = exam().copy(courseId = "", classId = "", course = "", url = ChaoxingParser.EXAM_URL)
        val unnamedId = primary.copy(examId = "", title = "无编号考试")
        val supplement = primary.copy(
            courseId = "42", classId = "c1", course = "线性代数", title = "不同标题", finished = true,
            expired = true, status = "已提交", url = "https://mooc1.chaoxing.com/exam/details",
        )
        val extra = supplement.copy(examId = "e2", title = "补充考试")
        val merged = ChaoxingParser.mergeExams(
            listOf(primary, unnamedId),
            listOf(supplement, unnamedId.copy(course = "物理"), extra, supplement.copy(url = "another URL")),
        )

        assertEquals(
            listOf(primary.copy(courseId = "42", classId = "c1", course = "线性代数", url = supplement.url),
                unnamedId.copy(course = "物理"), extra),
            merged,
        )
    }

    @Test
    fun parsesLegacyCourseChannelsAndDeduplicatesCourseClassPairs() {
        val raw = """
            {"channelList":[
              {"cataid":"100000002","content":{"clazz":{"data":[{"id":7,"cpi":"class"}]},"cpi":42,
                "course":{"data":[{"id":12,"name":" Linear Algebra ","teacherfactor":" 张老师 "},null]}}},
              {"cataid":"100000002","content":{"clazzId":7,"course":{"data":[{"id":12,"name":"重复"}]}}},
              {"cataid":"100000002","key":8,"content":{"course":{"data":[
                {"id":null,"courseId":"12","name":" ","courseName":"高数","teacherName":"王老师","cpi":3},
                {"id":13,"fullCourseName":"大学物理"},
                {"id":false,"courseId":"14","name":"无编号"},
                {"id":15,"name":true}
              ]}}},
              {"cataid":"100000002","content":{"clazz":{"data":[{"id":9,"cpi":"class"}]},
                "course":{"data":[{"id":12,"name":"线性代数","cpi":"course"}]}}},
              {"cataid":100000002,"key":1,"content":{"course":{"data":[{"id":12,"name":"非课程频道"}]}}},
              {"cataid":"100000002","content":{"course":{"data":[{"id":12,"name":"缺少班级"}]}}},
              {"cataid":"100000002","content":{"course":{"data":{}}}},
              null
            ]}
        """.trimIndent()
        assertEquals(
            listOf(
                ChaoxingCourse("12", "7", "Linear Algebra", "张老师", "42"),
                ChaoxingCourse("12", "8", "高数", "王老师", "3"),
                ChaoxingCourse("13", "8", "大学物理"),
                ChaoxingCourse("12", "9", "线性代数", cpi = "class"),
            ),
            ChaoxingParser.parseCourseListJson(raw),
        )
        for (invalid in listOf("null", "[]", """{"channelList":{}}""", """{"channelList":[""")) {
            assertTrue(ChaoxingParser.parseCourseListJson(invalid).isEmpty())
        }
    }

    @Test
    fun parsesLeftTimeAndRejectsNonDurationsAndOverflow() {
        assertEquals(16_267, ChaoxingParser.parseLeftTimeMinutes("剩余271小时7分钟"))
        assertEquals(4_445, ChaoxingParser.parseLeftTimeMinutes("剩余 ：3天　2个小时 5分"))
        assertEquals(45, ChaoxingParser.parseLeftTimeMinutes("剩余:\u00a045分钟"))
        assertEquals(0, ChaoxingParser.parseLeftTimeMinutes("0分"))
        assertEquals(Int.MAX_VALUE, ChaoxingParser.parseLeftTimeMinutes("2147483647分"))
        for (invalid in listOf("", "剩余", "已截止", "1小时2天", "10秒", "-1分", "４５分", "2147483648分", "2000000天")) {
            assertNull(invalid, ChaoxingParser.parseLeftTimeMinutes(invalid))
        }
    }

    @Test
    fun detectsExamSafetyFromStateAndCountdowns() {
        val soon = exam(status = "未开始", timeLeft = "距离开始还有30分钟")
        val later = soon.copy(timeLeft = "距开考31分钟")
        val active = exam(status = "答题中", timeLeft = "剩余3小时")
        val longRunning = active.copy(timeLeft = "剩余3小时1分", inProgress = true)
        val finished = active.copy(finished = true)
        val expired = active.copy(expired = true)

        assertTrue(ChaoxingParser.isExamInProgress(soon))
        assertTrue(ChaoxingParser.isExamInProgress(active))
        assertTrue(ChaoxingParser.isExamInProgress(exam(status = "待考试", timeLeft = "剩余1小时")))
        assertTrue(ChaoxingParser.isExamInProgress(exam(status = "考试中", timeLeft = "")))
        assertFalse(ChaoxingParser.isExamInProgress(exam(status = "未开始", timeLeft = "剩余1小时")))
        assertFalse(ChaoxingParser.isExamInProgress(exam(status = "待考试", timeLeft = "")))
        assertFalse(ChaoxingParser.hasActiveExam(emptyList()))
        assertFalse(ChaoxingParser.hasActiveExam(listOf(later, longRunning, finished, expired)))
        assertTrue(ChaoxingParser.hasActiveExam(listOf(later, soon, finished)))
    }

    @Test
    fun detectsLocalExamWindowsAndAppliesLegacyLongWindowLimits() {
        val now = LocalDateTime.now()
        val date = DateTimeFormatter.ofPattern("uuuu/M/d H:mm:ss")
        val time = DateTimeFormatter.ofPattern("H:mm:ss")
        fun scheduled(window: String) = exam(status = "未开始", timeLeft = window)
        fun window(start: LocalDateTime, end: LocalDateTime) = scheduled(date.format(start) + " 至 " + date.format(end))

        assertTrue(ChaoxingParser.isExamInProgress(window(now.plusMinutes(20), now.plusHours(1))))
        assertFalse(ChaoxingParser.isExamInProgress(window(now.plusMinutes(40), now.plusHours(2))))
        assertFalse(ChaoxingParser.isExamInProgress(window(now.minusHours(2), now.minusMinutes(1))))
        assertFalse(ChaoxingParser.isExamInProgress(window(now.minusDays(1), now.plusHours(4))))
        assertTrue(ChaoxingParser.isExamInProgress(window(now.minusDays(1), now.plusHours(2))))
        val anchor = now.toLocalDate().atStartOfDay()
        val closedSameDay = date.format(anchor.minusDays(1)) + " ～ " + time.format(anchor.minusHours(1))
        assertFalse(ChaoxingParser.isExamInProgress(scheduled(closedSameDay)))
    }

    @Test
    fun enrichesCourseNamesWithWorkNamesAndCatalogFallback() {
        val full = work("42", "线性代数")
        val truncated = work("42", "《线性代...》")
        val unknown = work("", "")
        val existingExam = exam().copy(courseId = "42", course = "原考试课程名")
        val needsWorkName = exam().copy(courseId = "42", course = "线性…〉")
        val needsCatalogName = exam().copy(courseId = "99", course = "")
        val catalog = listOf(ChaoxingCourse("99", "c2", "大学物理"))

        val (works, exams) = ChaoxingParser.enrichCourseNames(
            listOf(full, truncated, unknown), listOf(existingExam, needsWorkName, needsCatalogName), catalog,
        )
        assertEquals(listOf("线性代数", "线性代数", ""), works.map { it.course })
        assertEquals(listOf("原考试课程名", "线性代数", "大学物理"), exams.map { it.course })

        val differentCatalog = listOf(ChaoxingCourse("42", "another-class", "目录名称"))
        assertEquals(
            listOf(full, truncated.copy(course = "线性代数")),
            ChaoxingParser.enrichCourseNames(listOf(full, truncated), emptyList(), differentCatalog).first,
        )
    }

    @Test
    fun filtersExpiredWindowsAndFormatsCompactCountdownBadges() {
        val now = LocalDateTime.of(2026, 12, 16, 12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pastExam = exam(status = "未开始", timeLeft = "2026-12-15 08:00 至 2026-12-16 11:00")
        val futureExam = exam(status = "未开始", timeLeft = "2026-12-18 09:00 至 2026-12-18 11:00")
        assertTrue(ChaoxingParser.isExamExpired(pastExam, now))
        assertFalse(ChaoxingParser.isExamExpired(futureExam, now))

        val badgeSoon = ChaoxingParser.formatCountdown(minutes = 45, now = now)!!
        assertEquals("45", badgeSoon.main)
        assertEquals("剩 45 分钟", badgeSoon.short)
        assertEquals(CountdownLevel.URGENT, badgeSoon.level)

        val badgeHours = ChaoxingParser.formatCountdown(minutes = 155, now = now)!!
        assertEquals("2", badgeHours.main)
        assertEquals("小时+", badgeHours.unit)
        assertEquals("剩 2h 35m", badgeHours.short)
        assertEquals(CountdownLevel.URGENT, badgeHours.level)

        val badgeDays = ChaoxingParser.formatCountdown(minutes = 2 * 1440 + 180, now = now)!!
        assertEquals("2", badgeDays.main)
        assertEquals("2 天 3h", badgeDays.short)
        assertEquals(CountdownLevel.SOON, badgeDays.level)

        val badgeFuture = ChaoxingParser.formatCountdown(minutes = null, fallbackText = "2026-12-18 09:00 至 2026-12-18 11:00", now = now)!!
        assertEquals("1天后开考", badgeFuture.short)
        assertEquals(CountdownLevel.NORMAL, badgeFuture.level)
    }

    @Test
    fun parsesActivitiesProgressIgnoredCoursesAndTimetableMatch() {
        val course = ChaoxingCourse("101", "202", "2026-2027-1 机械精度设计与检测（A）", teacher = "张老师")
        val actJson = """
            {"result":true,"data":{"activeList":[
              {"id":"a1","activeType":"2","nameOne":"课堂签到","status":1,"url":"/v2/apis/sign"},
              {"id":"a2","activeType":"42","nameOne":"第三章随堂测","status":1,"url":"https://mobilelearn.chaoxing.com/page/quiz"}
            ]}}
        """.trimIndent()
        val acts = ChaoxingParser.parseActivityListJson(actJson, course)
        assertEquals(2, acts.size)
        assertTrue(ChaoxingParser.isNonTaskActivity(acts[0]))
        assertFalse(ChaoxingParser.isNonTaskActivity(acts[1]))
        assertTrue(acts[0].url.contains("/widget/pcpick/stu/index"))
        assertEquals("https://mobilelearn.chaoxing.com/page/quiz", acts[1].url)

        val todosHidden = ChaoxingParser.buildTodos(emptyList(), emptyList(), acts, hideNonTaskActivities = true)
        assertEquals(1, todosHidden.size)
        assertEquals("第三章随堂测", todosHidden[0].title)

        val scan = ChaoxingParser.parseProgressPageHtml("""<div>任务点完成数：12 / 20</div>""")
        assertEquals(12, scan.completed)
        assertEquals(20, scan.total)
        val pEncScan = ChaoxingParser.parseProgressPageHtml("""<input id="pEnc" value="abc123">""")
        assertEquals("abc123", pEncScan.pEnc)
        assertEquals(15 to 20, ChaoxingParser.parseProgressJobJson("""{"status":true,"data":{"job":15,"publishJobNum":20}}"""))

        assertTrue(ChaoxingParser.matchCourseToTimetable(course.courseName, listOf("机械精度设计与检测")))
        assertFalse(ChaoxingParser.matchCourseToTimetable("大学体育", listOf("机械精度设计与检测")))

        val filtered = ChaoxingParser.filterByIgnoredCourses(
            listOf(work("1", "高等数学"), work("2", "大学体育")),
            listOf("《大学体育》"),
        ) { listOf(it.course) }
        assertEquals(listOf("高等数学"), filtered.map { it.course })
    }

    private fun work(courseId: String, course: String) = ChaoxingWork(
        workId = "w1", courseId = courseId, clazzId = "c1", title = "作业", course = course,
        leftTime = "", status = "待提交", uncommitted = true, url = ChaoxingParser.WORK_URL,
    )

    private fun exam(status: String = "进行中", timeLeft: String = "剩余1小时") = ChaoxingExam(
        examId = "e1", courseId = "42", classId = "c1", title = "主列表考试", course = "线性代数",
        timeLeft = timeLeft, status = status, finished = false, expired = false, url = ChaoxingParser.EXAM_URL,
    )
}
