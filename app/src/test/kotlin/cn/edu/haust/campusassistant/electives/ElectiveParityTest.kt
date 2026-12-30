package cn.edu.haust.campusassistant.electives

import cn.edu.haust.campusassistant.core.network.RouteMode
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveEngine
import cn.edu.haust.campusassistant.feature.electives.*
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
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
            val ref = cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef(
                code = "0611030", name = "职业发展", category = "就业指导类", credits = 2.0,
                term = "2026-2027-2", lessonId = "99", profileId = "7",
            )
            ElectiveSessionStore.replaceRound("7", listOf(ref))
            service.reset(clearSessionStore = false)
            assertEquals(1, ElectiveSessionStore.roundElectedCourses.value.size)
            service.reset(clearSessionStore = true)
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

    @Test
    fun parsesLimitMapsHisCoursesSubstitutionsAndConflictConfig() = runBlocking {
        val richPage = """
            <h1>2026-2027学年2学期 全校课表选课</h1>
            <script>
              window.qrScriptSrc = "/eams/stdElectCourse!queryStdCount.action?profileId=99&projectId=1&semesterId=240";
              var hisCourses = {};
              hisCourses["c8619"] = "false";
              hisCourses["c38889"] = "false";
              hisCourses["c10104"] = "TAKING";
              hisCourses["c9999"] = "true";
              var courseSubstitutions = [{origins:{c8619:true},substitutes:{c9001:true}}];
              var limitGradeMap = {};
              limitGradeMap["353549"] = "2026,2026";
              limitGradeMap["355105"] = "2026";
              var limitMajorsMap = {};
              limitMajorsMap["353549"] = "土木工程,土木工程";
              limitMajorsMap["355105"] = "土木工程";
              var limitAdminclassMap = {};
              limitAdminclassMap["353549"] = "土木261,土木262,土木261";
              limitAdminclassMap["355105"] = "土木261,土木262";
              function init() {
                return [
                  "/eams",
                  "99",
                  electableIds,
                  electedIds,
                  preElectIds,
                  hasOrderTextbookLessonIds,
                  unWithdrawableLessonIds,
                  { 1: "星期一", 7: "星期日" },
                  {conflictTimeCount:0,checkType:true,isContinuous:true},
                  false,
                  hisCourses,
                  courseSubstitutions
                ];
              }
            </script>
        """.trimIndent()
        val parsed = EamsElectivesClient.parseDefaultPage(richPage, "99")
        assertEquals("false", parsed.hisCourseStates["8619"])
        assertEquals("TAKING", parsed.hisCourseStates["10104"])
        assertEquals("true", parsed.hisCourseStates["9999"])
        assertEquals(setOf("9001"), parsed.courseSubstitutions["8619"])
        assertEquals(true, parsed.checkTimeConflict)
        assertFalse(parsed.noRetake)
        assertEquals("2026", parsed.limitGradeByLesson["353549"])
        assertEquals("土木工程", parsed.limitMajorsByLesson["353549"])
        assertEquals("土木261,土木262", parsed.limitAdminclassesByLesson["353549"])

        val noConflictPage = richPage
            .replace("{conflictTimeCount:0,checkType:true,isContinuous:true}", "false")
            .replace(Regex("""false,(\s+)hisCourses"""), "true,$1hisCourses")
        val parsedNoConflict = EamsElectivesClient.parseDefaultPage(noConflictPage, "99")
        assertEquals(false, parsedNoConflict.checkTimeConflict)
        assertTrue(parsedNoConflict.noRetake)

        val catalogJs = """
            var lessonJSONs = [
              {id:353549,courseId:38889,no:'0912081.001',name:'理论力学C',code:'0912081',credits:3,courseTypeName:'基础教育课程平台',scheduled:true,arrangeInfo:[{weekDay:3,startUnit:5,endUnit:6,weeks:'1-12',rooms:'公教1-101'}]},
              {id:355105,courseId:8619,no:'2812011.003',name:'大学物理B',code:'2812011',credits:4.5,courseTypeName:'基础教育课程平台',scheduled:true,arrangeInfo:[{weekDay:1,startUnit:3,endUnit:4,weeks:'1-16',rooms:'公教2-201'}]}
            ];
        """.trimIndent()
        var now = 1L
        val service = ElectiveService(EamsTransport { url, _, _, _ ->
            when {
                "!defaultPage." in url -> EamsHttpResponse(200, richPage)
                "!data." in url -> EamsHttpResponse(200, catalogJs)
                else -> EamsHttpResponse(200, "window.lessonId2Counts={};")
            }
        }, clock = { now })
        try {
            val first = service.fetchProfileCourses("99", force = true, reuseCatalog = false)
            assertTrue(first.ok)
            assertEquals("土木工程", first.courses.first { it.lessonId == "353549" }.limitMajors)
            assertEquals("土木261,土木262", first.courses.first { it.lessonId == "353549" }.limitAdminclasses)
            now += 50_000
            val reused = service.fetchProfileCourses("99", force = false, reuseCatalog = true)
            assertTrue(reused.ok)
            assertEquals("土木工程", reused.courses.first { it.lessonId == "355105" }.limitMajors)
            assertEquals("2026", reused.courses.first { it.lessonId == "355105" }.limitGrade)
        } finally {
            service.reset()
        }
    }

    @Test
    fun buildsRetakePlanExcludesPublicAndPassedAndRanksMajorFirst() {
        val grades = listOf(
            GradeItem("0912081", "理论力学C", "2025-2026-2", 3.0, "48", 48.0, 0.0, "基础教育课程平台", passed = false),
            GradeItem("2812011", "大学物理B", "2025-2026-2", 4.5, "55", 55.0, 0.0, "基础教育课程平台", passed = false),
            GradeItem("0411099", "网络空间安全概论", "2025-2026-2", 2.0, "0", 0.0, 0.0, "自然科学类", passed = false),
            GradeItem("1012011", "高等数学A(1)", "2025-2026-1", 5.0, "50", 50.0, 0.0, "基础教育课程平台", passed = false),
            GradeItem("1012011", "高等数学A(1)", "2025-2026-2", 5.0, "76", 76.0, 2.6, "基础教育课程平台", passed = true),
        )
        val courses = listOf(
            ElectiveCourse(
                lessonId = "e-major", no = "0912083.001", code = "0912083", name = "结构力学(1)",
                credits = 4.0, teachers = "赵老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "周一 1-2节",
                slots = listOf(ElectiveSlot(1, listOf(1, 2), (1..16).toSet(), "公教1-101")),
                isOnline = false, onlineLabel = "", limitCount = 60, stdCount = 40, elected = true,
                courseId = "900", limitGrade = "2025", limitMajors = "土木工程", limitAdminclasses = "建工251,建工252",
            ),
            ElectiveCourse(
                lessonId = "tm-other-a", no = "0912039.001", code = "0912039", name = "理论力学A",
                credits = 5.0, teachers = "张老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "周二 5-6节",
                slots = listOf(ElectiveSlot(2, listOf(5, 6), (1..16).toSet(), "公教1-102")),
                isOnline = false, onlineLabel = "", limitCount = 60, stdCount = 20, elected = false,
                courseId = "12750", limitGrade = "2026", limitMajors = "工程力学", limitAdminclasses = "工力261",
            ),
            ElectiveCourse(
                lessonId = "tm-civil", no = "0912081.001", code = "0912081", name = "理论力学C",
                credits = 3.0, teachers = "王老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "周三 5-6节",
                slots = listOf(ElectiveSlot(3, listOf(5, 6), (1..12).toSet(), "公教2-101")),
                isOnline = false, onlineLabel = "", limitCount = 100, stdCount = 60, elected = false,
                courseId = "38889", limitGrade = "2026", limitMajors = "土木工程", limitAdminclasses = "土木261,土木262",
            ),
            ElectiveCourse(
                lessonId = "phy-other-free", no = "2812011.018", code = "2812011", name = "大学物理B",
                credits = 4.5, teachers = "刘老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "周四 3-4节",
                slots = listOf(ElectiveSlot(4, listOf(3, 4), (1..16).toSet(), "公教3-101")),
                isOnline = false, onlineLabel = "", limitCount = 100, stdCount = 30, elected = false,
                courseId = "8619", limitGrade = "2026", limitMajors = "计算机科学与技术", limitAdminclasses = "计算机261",
            ),
            ElectiveCourse(
                lessonId = "phy-civil-conflict", no = "2812011.003", code = "2812011", name = "大学物理B",
                credits = 4.5, teachers = "孙老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "周一 1-2节",
                slots = listOf(ElectiveSlot(1, listOf(1, 2), (1..16).toSet(), "公教2-202")),
                isOnline = false, onlineLabel = "", limitCount = 100, stdCount = 50, elected = false,
                courseId = "8619", limitGrade = "2026", limitMajors = "土木工程", limitAdminclasses = "土木261,土木262",
            ),
        )
        val annotated = ElectivesEngine.annotateElectiveCourses(
            courses = courses,
            audit = PublicElectiveEngine.compute(grades),
            grades = grades,
            timetableCourses = emptyList(),
            targetTerm = "2026-2027-2",
            timetableTerm = "2026-2027-2",
        )
        val plan = ElectivesEngine.buildRetakePlan(
            annotatedCourses = annotated,
            grades = grades,
            targetTerm = "2026-2027-2",
            timetableTerm = "2026-2027-2",
            checkTimeConflict = true,
        )
        assertEquals("土木工程", plan.inferredMajor)
        assertEquals(listOf("大学物理B", "理论力学C"), plan.items.map { it.courseName })
        assertTrue(plan.strictConflictCheck)

        val physics = plan.items.first { it.courseName == "大学物理B" }
        assertEquals("phy-civil-conflict", physics.recommended?.annotated?.course?.lessonId)
        assertTrue(physics.recommended!!.matchesMajor)
        assertTrue(physics.recommended!!.annotated.hasConflict)
        assertEquals("phy-other-free", physics.candidates[1].annotated.course.lessonId)
        assertFalse(physics.candidates[1].annotated.hasConflict)

        val mechanics = plan.items.first { it.courseName == "理论力学C" }
        assertEquals(listOf("tm-civil"), mechanics.candidates.map { it.annotated.course.lessonId })

        val manual = ElectivesEngine.buildRetakePlan(
            annotatedCourses = annotated,
            grades = grades,
            manualMajorFilter = "计算机",
        )
        assertEquals("phy-other-free", manual.items.first { it.courseName == "大学物理B" }.recommended?.annotated?.course?.lessonId)

        val searchMajor = ElectivesEngine.filterAndSortElectiveCourses(
            annotated,
            ElectiveFilterState(tab = ElectiveTab.MAJOR, query = "土木261"),
        )
        assertEquals(setOf("tm-civil", "phy-civil-conflict"), searchMajor.map { it.course.lessonId }.toSet())
    }

    @Test
    fun retakePlanTracksElectedStatusAndSuggestsWholeSchoolRound() {
        val grades = listOf(
            GradeItem("0912081", "理论力学C", "2025-2026-2", 3.0, "45", 45.0, 0.0, "基础教育课程平台", passed = false),
            GradeItem("2812011", "大学物理B", "2025-2026-2", 4.5, "50", 50.0, 0.0, "基础教育课程平台", passed = false),
            GradeItem("0912099", "材料力学", "2025-2026-2", 4.0, "52", 52.0, 0.0, "基础教育课程平台", passed = false),
        )
        val courses = listOf(
            ElectiveCourse(
                lessonId = "tm-1", no = "0912081.001", code = "0912081", name = "理论力学C",
                credits = 3.0, teachers = "王老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "",
                slots = emptyList(), isOnline = false, onlineLabel = "", limitCount = 80, stdCount = 40,
                elected = true, courseId = "38889", limitMajors = "土木工程",
            ),
            ElectiveCourse(
                lessonId = "phy-1", no = "2812011.003", code = "2812011", name = "大学物理B",
                credits = 4.5, teachers = "孙老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "",
                slots = emptyList(), isOnline = false, onlineLabel = "", limitCount = 80, stdCount = 40,
                elected = false, courseId = "8619", limitMajors = "土木工程",
            ),
            ElectiveCourse(
                lessonId = "mat-1", no = "0912099.001", code = "0912099", name = "材料力学",
                credits = 4.0, teachers = "李老师", category = "基础教育课程平台", publicBucket = null,
                isPublicElective = false, campus = "开元校区", remark = "", scheduleText = "",
                slots = emptyList(), isOnline = false, onlineLabel = "", limitCount = 80, stdCount = 40,
                elected = false, courseId = "7777", limitMajors = "土木工程",
            ),
        )
        val annotated = ElectivesEngine.annotateElectiveCourses(
            courses = courses,
            audit = PublicElectiveEngine.compute(grades),
            grades = grades,
            timetableCourses = emptyList(),
        )
        val plan = ElectivesEngine.buildRetakePlan(
            annotatedCourses = annotated,
            grades = grades,
            hisCourseStates = mapOf("7777" to "TAKING"),
        )
        assertEquals(RetakeStatus.ELECTED_THIS_ROUND, plan.items.first { it.courseName == "理论力学C" }.status)
        assertEquals(RetakeStatus.IN_PROGRESS, plan.items.first { it.courseName == "材料力学" }.status)
        assertEquals(RetakeStatus.PENDING, plan.items.first { it.courseName == "大学物理B" }.status)
        assertEquals(1, plan.pendingCount)
        assertEquals(1, plan.electedCount)
        assertEquals(listOf("大学物理B"), plan.batchTargets.map { it.first.courseName })

        val publicOnly = ElectiveProfile("1", "2026-2027学年2学期 公选课选课", "2026-2027-2", "", "", true, "")
        val majorClass = ElectiveProfile("2", "2026-2027学年2学期 班级课表选课", "2026-2027-2", "", "", true, "")
        val wholeSchool = ElectiveProfile("3", "2026-2027学年2学期 全校课表选课", "2026-2027-2", "", "", true, "")
        val retakeRound = ElectiveProfile("4", "2026-2027学年2学期 重修选课", "2026-2027-2", "", "", true, "")
        assertEquals("4", ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly, majorClass, wholeSchool, retakeRound), "1")?.id)
        assertEquals("3", ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly, majorClass, wholeSchool), "1")?.id)
        assertEquals("2", ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly, majorClass), "1")?.id)
        assertNull(ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly), "1"))
        assertNull(ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly, majorClass, wholeSchool), "3"))
        assertEquals("4", ElectivesEngine.findPreferredRetakeProfile(listOf(publicOnly, majorClass, wholeSchool, retakeRound), "3")?.id)
    }

    @Test
    fun mergeEamsCookieHeaderPreservesValidDuplicateJsessionIdOrder() {
        val harOrder = "semester.id=622; JSESSIONID=VALID.node1; sdp_user_token=tok; GSESSIONID=VALID.node1; SERVERNAME=c1; JSESSIONID=STALE.node1"
        val merged = mergeEamsCookieHeader(harOrder, emptyList())
        assertEquals(harOrder, merged)

        val staleFirst = "semester.id=622; JSESSIONID=STALE.node1; sdp_user_token=tok; GSESSIONID=VALID.node1; SERVERNAME=c1; JSESSIONID=VALID.node1"
        val promoted = mergeEamsCookieHeader(staleFirst, emptyList())
        assertEquals(
            "semester.id=622; JSESSIONID=VALID.node1; sdp_user_token=tok; GSESSIONID=VALID.node1; SERVERNAME=c1; JSESSIONID=STALE.node1",
            promoted,
        )

        val url = "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/stdElectCourse.action".toHttpUrl()
        val moduleRoot = Cookie.parse(url, "JSESSIONID=ROOTMOD.node1; Path=/; Secure")!!
        val moduleEams = Cookie.parse(url, "JSESSIONID=EAMSMOD.node1; Path=/eams; Secure")!!
        val extraMod = Cookie.parse(url, "semester.id=623; Path=/eams; Secure")!!
        val overridden = mergeEamsCookieHeader(
            "JSESSIONID=VALID.node1; GSESSIONID=VALID.node1; JSESSIONID=STALE.node1",
            listOf(moduleRoot, moduleEams, extraMod),
        )
        assertEquals(
            "JSESSIONID=EAMSMOD.node1; GSESSIONID=VALID.node1; JSESSIONID=STALE.node1; semester.id=623",
            overridden,
        )
    }

    @Test
    fun supportsDirectAndWebVpnRoutesAuthRedirectsAndSingleRoundRedirect() = runBlocking {
        // 1. Direct & WebVPN EAMS URLs are both allowlisted while external hosts remain rejected
        val directPortal = "${EamsElectivesClient.DIRECT_BASE}stdElectCourse.action"
        assertEquals(directPortal, checkedEamsUrl(directPortal).toString())
        assertEquals(directPortal, remapEamsBase(EamsElectivesClient.PORTAL_URL, EamsElectivesClient.DIRECT_BASE))
        assertThrows(IllegalArgumentException::class.java) { checkedEamsUrl("http://jwgl.haust.edu.cn/eams/stdElectCourse.action") }
        assertThrows(IllegalArgumentException::class.java) { checkedEamsUrl("https://evil.example/eams/stdElectCourse.action") }

        // 2. HAUST WebVPN gateway redirects (vpn.haust.edu.cn / auth.htm / wengine) must trigger auth recovery
        assertTrue(eamsAuthRequired(EamsHttpResponse(302, "", "https://vpn.haust.edu.cn/auth.htm")))
        assertTrue(eamsAuthRequired(EamsHttpResponse(302, "", "https://vpn.haust.edu.cn/wengine-vpn/login")))
        assertTrue(eamsAuthRequired(EamsHttpResponse(200, """<form action="/auth.htm"></form>""")))

        // 3. Same-origin /eams/ redirects (including HTTP->HTTPS reverse proxy downgrade) are safely resolved, cross-origin rejected
        val current = directPortal.toHttpUrl()
        assertEquals(
            "${EamsElectivesClient.DIRECT_BASE}stdElectCourse!index.action",
            resolveSafeSameOriginRedirect(current, "/eams/stdElectCourse!index.action")?.toString(),
        )
        assertEquals(
            "${EamsElectivesClient.DIRECT_BASE}stdElectCourse!defaultPage.action?electionProfile.id=2529",
            resolveSafeSameOriginRedirect(current, "http://jwgl.haust.edu.cn/eams/stdElectCourse!defaultPage.action?electionProfile.id=2529")?.toString(),
        )
        assertNull(resolveSafeSameOriginRedirect(current, "https://vpn.haust.edu.cn/auth.htm"))
        assertNull(resolveSafeSameOriginRedirect(current, "https://example.test/eams/stdElectCourse.action"))

        // 4. EamsSchoolHttp respects Direct cookie auto-detection & explicit RouteMode
        val directCookieHttp = EamsSchoolHttp(
            browserCookies = { url -> if (url.startsWith(EamsElectivesClient.DIRECT_BASE)) "JSESSIONID=direct-1" else "" },
            routeModeProvider = { RouteMode.AUTO },
        )
        assertEquals(EamsElectivesClient.DIRECT_BASE, directCookieHttp.currentActiveBase())
        val forcedDirectHttp = EamsSchoolHttp(browserCookies = { "" }, routeModeProvider = { RouteMode.DIRECT })
        assertEquals(EamsElectivesClient.DIRECT_BASE, forcedDirectHttp.currentActiveBase())

        // 5. Single-round redirect directly landing on defaultPage still yields a valid ElectiveProfile
        val directService = ElectiveService(EamsTransport { _, _, _, _ ->
            EamsHttpResponse(
                code = 200,
                body = "<h1>2026-2027学年2学期 公选课选课</h1><div>选课主页</div>",
                finalUrl = "${EamsElectivesClient.BASE}stdElectCourse!defaultPage.action?electionProfile.id=2529",
            )
        })
        try {
            val res = directService.fetchProfiles(force = true)
            assertTrue(res.ok)
            assertEquals("2529", res.profiles.single().id)
            assertEquals("2026-2027学年2学期 公选课选课", res.profiles.single().name)
        } finally {
            directService.reset()
        }

        // 6. IO errors preserve clear connection error message & status="error"
        val errorService = ElectiveService(EamsTransport { _, _, _, _ ->
            throw IOException("连接教务系统超时，请稍后重试或切换线路")
        })
        try {
            val res = errorService.fetchProfiles(force = true)
            assertFalse(res.ok)
            assertEquals("error", res.status)
            assertEquals("连接教务系统超时，请稍后重试或切换线路", res.message)
        } finally {
            errorService.reset()
        }
    }
}
