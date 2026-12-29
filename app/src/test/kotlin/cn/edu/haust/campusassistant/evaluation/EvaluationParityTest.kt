package cn.edu.haust.campusassistant.evaluation

import cn.edu.haust.campusassistant.feature.electives.EamsHttpResponse
import cn.edu.haust.campusassistant.feature.electives.EamsTransport
import cn.edu.haust.campusassistant.feature.evaluation.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EvaluationParityTest {
    private val rulesText = "满分为100分，打分区间60-100，要求：分差不能小于0.2；90分以上人数占比上限40%。"
    private fun rows(count: Int) = (1..count).map {
        EvaluationRow(it, "C$it", "示例课程$it", "理论", "示例教师$it", "score_${it}_10", "content_${it}_10", "$it", "10")
    }
    private val list = """<div>2026-2027学年第1学期</div><table class="gridtable"><tbody id="grid1_data"><tr><td>示例课程</td></tr></tbody></table><input id="answerBtn">"""
    private fun answer(count: Int): String = """<div>$rulesText</div>
        <form id="finalEvaluateForm" action="/eams/quality/stdFinishEvaluate!saveAnswer.action">
        <input type="hidden" name="token" value="fixture-token">
        <input type="hidden" name="semesterId" value="12">
        <table>${rows(count).joinToString("") { r -> """<tr><td>${r.index}</td><td>${r.courseNo}</td><td>${r.courseName}</td><td>理论</td><td>${r.teacherName}</td><td><input name="${r.scoreField}" type="text"></td><td><textarea name="${r.contentField}" maxlength="8">示例</textarea></td></tr>""" }}</table></form>"""

    @Test
    fun parsesSchoolRulesAndPresetsAcrossRosterSizes() {
        val rules = EvaluationEngine.parseEvaluationRuleText(rulesText)
        assertEquals(60.0, rules.minScore, 0.0)
        assertEquals(100.0, rules.maxScore, 0.0)
        assertEquals(.2, rules.minGap, 0.0)
        assertEquals(.4, rules.maxHighRatio, 0.0)
        assertTrue(rules.inclusiveHighThreshold)
        for (size in listOf(1, 2, 5, 10, 18, 35, 60)) {
            val rows = rows(size)
            for (preset in EvaluationPreset.entries) {
                val scores = EvaluationEngine.generateCompliantScores(rows, preset, rules)
                val result = EvaluationEngine.validateEvaluationDraft(rows, scores, EvaluationEngine.generateDefaultComments(rows), rules)
                assertTrue("size=$size preset=$preset ${result.issues}", result.valid)
            }
        }
    }

    @Test
    fun verifiesExactGapQuotaAndRangeWithoutFloatingPointDrift() {
        val rows = rows(5)
        val keys = rows.map { it.scoreField }
        val scores = keys.zip(listOf("95", "92", "89.6", "89.4", "88")).toMap()
        assertTrue(EvaluationEngine.validateEvaluationDraft(rows, scores).valid)
        assertEquals(1, EvaluationEngine.validateEvaluationDraft(rows, scores + (keys[3] to "89.5")).gapConflictPairs.size)
        val atThreshold = scores + (keys[2] to "90")
        assertTrue(EvaluationEngine.validateEvaluationDraft(rows, atThreshold).valid)
        assertTrue(EvaluationEngine.validateEvaluationDraft(rows, atThreshold,
            rules = EvaluationEngine.parseEvaluationRuleText(rulesText)).overHighQuota)
        assertEquals(listOf(keys[4]), EvaluationEngine.validateEvaluationDraft(rows, scores + (keys[4] to "59.99")).outOfRangeFields)
        assertEquals(1, EvaluationEngine.validateEvaluationDraft(rows, scores,
            comments = mapOf(rows.first().contentField to "长".repeat(201))).tooLongCommentFields.size)
    }

    @Test
    fun recoversReadSessionAndOnlySubmitsConfirmedFormOnExplicitCall() = runBlocking {
        var recovered = 0
        var listReads = 0
        var posts = 0
        val service = EvaluationService(EamsTransport { url, form, referer, _ ->
            when (url) {
                EVALUATION_LIST_URL -> {
                    listReads++
                    when {
                        listReads == 1 -> EamsHttpResponse(401, "")
                        posts > 0 -> EamsHttpResponse(200, "<p>已完成评教</p>")
                        else -> EamsHttpResponse(200, list)
                    }
                }
                EVALUATION_ANSWER_URL -> {
                    assertEquals(EVALUATION_LIST_URL, referer)
                    EamsHttpResponse(200, answer(5))
                }
                EVALUATION_SAVE_URL -> {
                    assertEquals(EVALUATION_ANSWER_URL, referer)
                    posts++
                    assertEquals("fixture-token", form?.get("token"))
                    assertEquals("12", form?.get("semesterId"))
                    assertNull(form?.get("foreign"))
                    EamsHttpResponse(303, "", "/eams/quality/stdFinishEvaluate.action")
                }
                else -> error("Unexpected request")
            }
        }, recover = { recovered++; true })
        try {
            val form = service.fetchEvaluationForm()
            assertEquals(EvaluationStatus.OK, form.status)
            assertEquals(1, recovered)
            assertEquals(0, posts)
            assertEquals("2026-2027学年第1学期", form.term)
            assertEquals(8, form.rows.first().maxCommentLength)
            assertEquals("示例", form.rows.first().initialComment)
            assertFalse(form.toString().contains(form.token))
            val scores = EvaluationEngine.generateCompliantScores(form.rows, rules = form.rules)
            val entries = form.rows.map { EvaluationSubmitEntry(it.scoreField, it.contentField, scores.getValue(it.scoreField)) }
            val payload = EvaluationSubmitPayload(form.token, form.actionPath, entries, hiddenFields = mapOf("foreign" to "x"))
            assertTrue(service.submitEvaluationForm(payload).ok)
            assertEquals(1, posts)
            service.reset()
            assertEquals(EvaluationStatus.REJECTED, service.submitEvaluationForm(payload).status)
            assertEquals(1, posts)
        } finally {
            service.reset()
        }
    }

    @Test
    fun classifiesResultsAndRejectsOffOriginOrUnexpectedActions() {
        assertEquals(1, EamsEvaluationClient.parseEvaluationListHtml(list).rowCount)
        assertTrue(EamsEvaluationClient.parseEvaluationSaveHtml("<p>提交成功，感谢参与评教</p>").ok)
        assertEquals(EvaluationStatus.REJECTED, EamsEvaluationClient.parseEvaluationSaveHtml("<p>提交失败：分差不能小于0.2</p>").status)
        assertEquals(EvaluationStatus.ERROR, EamsEvaluationClient.parseEvaluationSaveHtml("<p>请刷新</p>").status)
        assertThrows(IllegalArgumentException::class.java) { EamsEvaluationClient.resolveEvaluationActionUrl("https://example.test/eams/") }
        assertThrows(IllegalArgumentException::class.java) { EamsEvaluationClient.resolveEvaluationActionUrl("/eams/unrelated.action") }
    }

    @Test
    fun detectsCompletedHaustEvaluationDespiteScriptReferencesToAnswerButton() {
        val html = """
            <html><body>
              <div>学年学期：2026-2027学年 第1学期</div>
              <input type="button" value="同学您已参加终结性评教，本学期无须再次评教。" />
              <script>
                function answer(){
                  $('#answerBtn').attr('disabled', "true");
                  bg.Go("/eams/quality/stdFinishEvaluate!answer.action");
                }
              </script>
            </body></html>
        """.trimIndent()
        val info = EamsEvaluationClient.parseEvaluationListHtml(html)
        assertTrue(info.alreadyDone)
        assertFalse(info.hasAnswerButton)
        assertEquals(EvaluationStatus.DONE, EamsEvaluationClient.parseEvaluationAnswerHtml(html).status)
    }
}
