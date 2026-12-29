package cn.edu.haust.campusassistant.electives

import cn.edu.haust.campusassistant.feature.academics.PublicElectiveEngine
import cn.edu.haust.campusassistant.feature.electives.*
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class ElectiveParityTest {
    private val root = EamsElectivesClient.BASE
    private val page = """
        <h1>公选轮次</h1>
        <script>
          // qrScriptSrc = "/eams/stdElectCourse!queryStdCount.action?projectId=88";
          window.qrScriptSrc = "/eams/stdElectCourse!queryStdCount.action?profileId=7&projectId=1&semesterId=2";
          var electedIds = {};
          electedIds["l11"] = true;
          electedIds["l12"] = false;
          // electedIds["l15"] = true;
          preElectIds["l21"] = 0;
          preElectIds["l22"] = false;
          var takedLessonsStr = "[{id:11, name:'在选示例', code:'A0'}]";
          var otherTakedLessonsStr = [{id:21, name:"另一轮课程", code:"A1", arrangeInfo:[{weekDay:1,startUnit:13,endUnit:14,weeks:"1-16周",rooms:"示例教室"}]}];
        </script>
        <div>本学期学分上限:40 (已选:<span id="plan-termCreditsCons-elected">30.5</span>)</div>
        <script id="qr_script" src="/eams/stdElectCourse!queryStdCount.action?profileId=7&amp;projectId=1&amp;semesterId=2"></script>
    """.trimIndent()
    private val data = """
        var lessonJSONs = [{id:11,name:"测试课程",code:"A0",courseTypeName:"艺体教育类",credits:2,scheduled:true,limitCount:20, arrangeInfo:[{weekday:1,periods:[13,14],weeks:"1-15单",room:"示例教室"}]}];
    """.trimIndent()
    private val counts = """/* excludes an old count */ window.lessonId2Counts={'11':{sc:17,lc:20,schLessonGroups:{'1':{stdCount:17}}}};"""

    @Test
    fun parsesOfficialPageAndNestedCountLiteralsWithoutExecutingScript() {
        val parsed = EamsElectivesClient.parseDefaultPage(page, "7")
        assertEquals(root + "stdElectCourse!queryStdCount.action?profileId=7&projectId=1&semesterId=2", parsed.queryStdCountUrl)
        assertEquals(parsed.queryStdCountUrl, EamsElectivesClient.parseDefaultPage(page.substringBefore("<script id="), "7").queryStdCountUrl)
        assertEquals(listOf("11", "21"), parsed.electedIds)
        assertEquals(listOf("21"), parsed.preElectedIds)
        assertEquals(40.0, parsed.termCreditLimit!!, 0.0)
        assertEquals(30.5, parsed.termCreditsElected!!, 0.0)
        assertTrue(parsed.otherElectedCourses.single().fromOtherRound)
        assertEquals(17 to 20, EamsElectivesClient.parseCountsScript(counts)["11"])
        val literal = EamsElectivesClient.parseJsLiteral("""{url:'https://example.test/a//b',__proto__:{fake:1},nested:{constructor:1,ok:2}}""") as JsonObject
        assertFalse(literal.containsKey("__proto__"))
        assertFalse((literal.getValue("nested") as JsonObject).containsKey("constructor"))
        assertThrows(IllegalArgumentException::class.java) { EamsElectivesClient.parseJsLiteral("""[1, malicious()]""") }
        assertThrows(IllegalArgumentException::class.java) { checkedEamsUrl(root + "../login") }
        assertThrows(IllegalArgumentException::class.java) { checkedEamsUrl("https://example.test/eams/") }
    }

    @Test
    fun readsDataAndCountsConcurrentlyDeduplicatesAndSeparatesTtls() = runBlocking {
        val catalogStarted = CompletableDeferred<Unit>()
        val countsStarted = CompletableDeferred<Unit>()
        val catalogReads = AtomicInteger()
        val defaultReads = AtomicInteger()
        var now = 1L
        val service = ElectiveService(EamsTransport { url, form, referer, xhr ->
            assertNull(form)
            when {
                "!defaultPage." in url -> { defaultReads.incrementAndGet(); EamsHttpResponse(200, page) }
                "!data." in url -> {
                    assertTrue(xhr)
                    assertTrue(referer.orEmpty().contains("!defaultPage."))
                    catalogReads.incrementAndGet()
                    catalogStarted.complete(Unit)
                    countsStarted.await()
                    EamsHttpResponse(200, data)
                }
                else -> {
                    assertTrue(xhr)
                    countsStarted.complete(Unit)
                    catalogStarted.await()
                    EamsHttpResponse(200, counts)
                }
            }
        }, clock = { now })
        try {
            val (first, second) = withTimeout(4000) {
                awaitAll(async { service.fetchProfileCourses("7", false, false) },
                    async { service.fetchProfileCourses("7", false, false) })
            }
            assertTrue(first.ok)
            assertEquals(first, second)
            assertEquals(1, catalogReads.get())
            assertEquals(1, defaultReads.get())
            assertEquals(17, first.courses.single().stdCount)
            assertEquals(8, first.courses.single().slots.single().weeks.size)
            now += 46_000
            assertTrue(service.fetchProfileCourses("7", false, true).ok)
            assertEquals(2, defaultReads.get())
            assertEquals(1, catalogReads.get())
            now += 301_000
            assertTrue(service.fetchProfileCourses("7", true, true).ok)
            assertEquals(2, catalogReads.get())
        } finally {
            service.reset()
        }
        assertTrue(ElectiveSessionStore.roundElectedCourses.value.isEmpty())
    }

    @Test
    fun warmupAndAuthRecoveryPrecedePostAndOnlyExplicitRateLimitRetries() = runBlocking {
        var now = 0L
        var defaultReads = 0
        var recoveries = 0
        val backoffs = mutableListOf<Long>()
        val posts = mutableListOf<Map<String, String>>()
        val service = ElectiveService(EamsTransport { url, form, referer, xhr ->
            when {
                "!defaultPage." in url -> {
                    defaultReads++
                    if (defaultReads == 1) EamsHttpResponse(302, "", "/sso/login") else EamsHttpResponse(200, page)
                }
                else -> {
                    assertTrue(xhr && referer.orEmpty().contains("!defaultPage."))
                    posts += requireNotNull(form)
                    when (posts.size) {
                        1 -> EamsHttpResponse(429, "请不要过快点击")
                        2 -> EamsHttpResponse(200, "<script>alert('预选成功');</script>")
                        else -> EamsHttpResponse(200, "<p>退课 成功</p>")
                    }
                }
            }
        }, recover = { recoveries++; true }, clock = { now }, wait = { backoffs += it; now += it })
        try {
            assertTrue(service.operateCourse("7", "11", true).ok)
            assertTrue(service.operateCourse("7", "11", false).ok)
            assertEquals(1, recoveries)
            assertEquals(listOf(2200L, 1200L), backoffs)
            assertEquals(mapOf("optype" to "true", "operator0" to "11:true:0", "lesson0" to "11",
                "schLessonGroup_11" to "undefined"), posts.first())
            assertEquals("11:false", posts.last()["operator0"])
            assertEquals("eval_required", EamsElectivesClient.parseOperation("<p>请先完成本学期终结性评教后再选课</p>", true).status)
        } finally {
            service.reset()
        }
    }

    @Test
    fun conflictsRespectTermAndOtherRoundsAndTimetableSpansNoon() {
        val parsed = EamsElectivesClient.parseElectiveDataScript(data).first.single()
        val timetable = CourseItem("school", "已挂科的课", "", "", 1, 13, 14, listOf(1), "1周", code = parsed.code)
        val failing = GradeItem(parsed.code, timetable.name, "2026-2027-1", 2.0, "52", 52.0, 0.0, passed = false)
        val enrolled = EamsElectivesClient.parseDefaultPage(page, "7").otherElectedCourses
        val audit = PublicElectiveEngine.compute(listOf(failing))
        val rows = ElectivesEngine.annotateElectiveCourses(listOf(parsed), audit, listOf(failing), listOf(timetable),
            targetTerm = "2026-2027-2", timetableTerm = "2026-2027-1", otherElectedCourses = enrolled)
        assertEquals(ElectiveDuplicateKind.NONE, rows.single().duplicateKind)
        assertEquals(ElectiveConflictSource.ELECTED, rows.single().conflicts.single().source)
        val grid = ElectivesEngine.buildElectiveTimetableGrid(rows, enrolled)
        assertEquals(listOf("午1", "午2"), grid.units.map { it.label }.filter { it.startsWith("午") })
        assertEquals(2, grid.cells.getValue("1-13").rowSpan)
        assertEquals(ElectiveTimetableKind.SPANNED, grid.cells.getValue("1-14").kind)
        assertEquals(1, grid.preElectedCount)
        assertEquals(1, grid.candidateCount)
        assertNull(HaustOnlineElectives.lookup("OFFLINE-1", HaustOnlineElectives.entries.first().name))
        assertFalse(HaustOnlineElectives.detectOnline("OFFLINE-1", "课程", "艺体教育", "", "", emptyList(), true, scheduled = true).first)
        for (mode in ElectiveSortMode.entries) {
            assertEquals(rows, ElectivesEngine.filterAndSortElectiveCourses(rows, ElectiveFilterState(sortMode = mode)))
        }
    }

    @Test
    fun roundTtlIsIndependentAndResetCancelsInFlightAndClearsSharedSelections() = runBlocking {
        val round = """<table><tr><td>公选课程</td><td>2026-2027学年第1学期</td><td><a href="?electionProfile.id=7">进入选课</a></td></tr></table>"""
        val started = CompletableDeferred<Unit>()
        var reads = 0
        var now = 1L
        val service = ElectiveService(EamsTransport { url, _, _, _ ->
            if (url == EamsElectivesClient.PORTAL_URL) {
                reads++
                EamsHttpResponse(200, round)
            } else {
                started.complete(Unit)
                awaitCancellation()
            }
        }, clock = { now })
        try {
            assertEquals("7", service.fetchProfiles(false).profiles.single().id)
            now += 119_999
            assertTrue(service.fetchProfiles(false).ok)
            assertEquals(1, reads)
            now++
            assertTrue(service.fetchProfiles(false).ok)
            assertEquals(2, reads)
            val pending = async { service.fetchProfileCourses("7", false, false) }
            withTimeout(3000) { started.await() }
            service.reset()
            assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
            assertTrue(ElectiveSessionStore.roundElectedCourses.value.isEmpty())
        } finally {
            service.reset()
        }
        var anchor = "JSESSIONID=fixture-session-a"
        val http = EamsSchoolHttp { anchor }
        assertFalse(http.adoptBrowserIdentity())
        assertFalse(http.adoptBrowserIdentity())
        anchor = "JSESSIONID=fixture-session-b"
        assertTrue(http.adoptBrowserIdentity())
        anchor = ""
        assertTrue(http.adoptBrowserIdentity())
    }

    @Test
    fun selectedCoursesAndEvaluationHaveNoStorageOrScriptExecution() {
        val source = listOf(File("src/main/kotlin"), File("app/src/main/kotlin"))
            .first { it.isDirectory }.resolve("cn/edu/haust/campusassistant/feature")
        val modules = listOf("electives/EamsElectivesClient.kt", "electives/HaustOnlineElectives.kt",
            "electives/ElectivesEngine.kt", "electives/ElectiveSessionStore.kt", "academics/PublicElectiveModels.kt",
            "evaluation/EamsEvaluationClient.kt", "evaluation/EvaluationModels.kt")
        val forbidden = Regex("SharedPreferences|DataStore|RoomDatabase|FileOutputStream|writeText|openFileOutput|CookieManager.*(flush|setCookie)|evaluateJavascript|ScriptEngine|WebView")
        for (module in modules) assertFalse(module, forbidden.containsMatchIn(source.resolve(module).readText()))
    }

    @Test
    fun parsesHaustNoticeCardsSkipsFutureCountdownStripsSupAndSuppressesCrossTermConflicts() {
        val html = """
            <div class="ajax_container">
              <div id="electIndexNotice0" class="ajax_container">
                <h2>2026-2027学年2学期 全校课表选课</h2>
                <div>选课开放时间: 2026-12-28 08:30 - 2026-12-30 17:00</div>
                <h3>选课限制</h3><div>校区选课限制, 选课时间冲突检查</div>
                <h3>注意事项</h3><div>第一轮无容量限制。</div>
                <div><a href="/eams/stdElectCourse!defaultPage.action?electionProfile.id=2529">进入选课>>>></a></div>
              </div>
              <div id="electIndexNotice1" class="ajax_container">
                <h2>2026-2027学年2学期 公选课选课2025级</h2>
                <div>选课开放时间: 2026-12-28 08:30 - 2026-12-30 17:00</div>
                <h3>选课限制</h3><div>公选课按学期限选2门</div>
                <h3>注意事项</h3><div>无需抢课</div>
                <div><a href="/eams/stdElectCourse!defaultPage.action?electionProfile.id=2528">进入选课>>>></a></div>
              </div>
              <div id="electIndexNotice2" class="ajax_container">
                <h2>2026-2027学年2学期 班级课表选课</h2>
                <div>选课开放时间: 2026-12-28 08:30 - 2026-12-30 17:00</div>
                <h3>选课限制</h3><div>行政班任务选课</div>
                <h3>注意事项</h3><div>无需抢课</div>
                <div><a href="/eams/stdElectCourse!defaultPage.action?electionProfile.id=2510">进入选课>>>></a></div>
              </div>
              <div id="electIndexNotice3" class="ajax_container">
                <h2>2026-2027学年2学期 体育选课</h2>
                <script>
                  jQuery("#electIndexNotice3").append("<a href='/eams/stdElectCourse!defaultPage.action?electionProfile.id=2514'>进入选课>>>></a>");
                </script>
              </div>
            </div>
        """.trimIndent()
        val profiles = EamsElectivesClient.parseProfilesHtml(html)
        assertEquals(listOf("2529", "2528", "2510"), profiles.map { it.id })
        assertEquals(
            listOf("2026-2027学年2学期 全校课表选课", "2026-2027学年2学期 公选课选课2025级", "2026-2027学年2学期 班级课表选课"),
            profiles.map { it.name },
        )
        assertTrue(profiles.all { it.open })
        assertTrue(EamsElectivesClient.hasCountdownProfiles(html))

        val supData = """var lessonJSONs = [{id:99,name:"体育(4)<sup>武术(套路)</sup>",code:"1111004",courseTypeName:"体育",credits:1,scheduled:true,arrangeInfo:[{weekDay:5,startUnit:5,endUnit:6,weeks:"1-16周",rooms:"操场"}]}];"""
        val course = EamsElectivesClient.parseElectiveDataScript(supData).first.single()
        assertEquals("体育(4) 武术(套路)", course.name)
        assertFalse(course.name.contains("<sup>"))

        val prevTermTimetable = listOf(
            CourseItem("tt-1", "大学英语C（3）(0711045.075)", "", "公教3-405", 5, 5, 6, (1..10).toList(), "1-10", code = "0711045"),
        )
        val prevGrades = listOf(
            GradeItem("0711045", "大学英语C（3）", "2026-2027 1", 3.0, "80", 80.0, 3.0, "外语", true),
        )
        val inferred = PublicElectiveEngine.inferTimetableTerm("", prevTermTimetable, prevGrades)
        assertEquals("2026-2027-1", inferred)
        val annotated = ElectivesEngine.annotateElectiveCourses(
            courses = listOf(course),
            audit = PublicElectiveEngine.compute(prevGrades),
            grades = prevGrades,
            timetableCourses = prevTermTimetable,
            targetTerm = "2026-2027-2",
            timetableTerm = inferred,
        )
        assertFalse(annotated.single().hasConflict)
    }
}
