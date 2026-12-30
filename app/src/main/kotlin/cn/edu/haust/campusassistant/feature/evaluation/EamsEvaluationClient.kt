package cn.edu.haust.campusassistant.feature.evaluation

import cn.edu.haust.campusassistant.core.network.RouteMode
import cn.edu.haust.campusassistant.feature.electives.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import okhttp3.HttpUrl.Companion.toHttpUrl

object EamsEvaluationClient {
    private val identityGate = Any()
    @Volatile var recoverSession: (suspend () -> Boolean)? = null
    @Volatile var routeModeProvider: (() -> RouteMode)? = null
    @Volatile var activeRouteHint: (() -> RouteMode?)? = null
    private val http = EamsSchoolHttp(
        routeModeProvider = { routeModeProvider?.invoke() ?: RouteMode.AUTO },
        activeRouteHint = { activeRouteHint?.invoke() },
    )
    private val service = EvaluationService(http, {
        (recoverSession?.invoke() == true).also { if (it) http.adoptBrowserIdentity() }
    }, http::reset)

    suspend fun fetchEvaluationForm(): EvaluationFormResult {
        invalidateIfIdentityChanged()
        return service.fetchEvaluationForm()
    }

    suspend fun submitEvaluationForm(payload: EvaluationSubmitPayload): EvaluationSubmitResult {
        invalidateIfIdentityChanged()
        return service.submitEvaluationForm(payload)
    }

    fun resetEvaluationMemoryState() = service.reset()

    fun onAuthSessionRefreshed() = synchronized(identityGate) {
        service.reset()
        http.adoptBrowserIdentity()
    }

    private fun invalidateIfIdentityChanged() = synchronized(identityGate) {
        if (http.adoptBrowserIdentity()) service.reset()
    }

    private val term = Regex("""\d{4}\s*[-–/]\s*\d{4}(?:\s*学年)?\s*第?\s*[12一二]\s*学期""")
    private val done = Regex("""已完成[^。\n<]{0,20}评教|已参加[^。\n<]{0,20}评教|评教已完成|已提交评教|无[须需待](?:再次)?评教|没有需要评教""")
    private val closed = Regex("不在评教时间|评教(?:尚未开始|未开始|已结束|未开放)|尚未开放|暂无.*评教")
    private val answer = Regex("""id=["']?answerBtn["']?|onclick=["'][^"']*answer\s*\(|stdFinishEvaluate!answer\.action""", RegexOption.IGNORE_CASE)
    private val scriptBlock = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val buttonValue = Regex("""<input\b[^>]*type=["']?(?:button|submit)["']?[^>]*>""", RegexOption.IGNORE_CASE)
    private val scoreField = Regex("""score_(\d+)_(\d+)""")
    private val contentField = Regex("""content_\d+_\d+""")
    private val inputs = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val forms = Regex("""<form\b[^>]*>[\s\S]*?</form>""", RegexOption.IGNORE_CASE)
    private val rows = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val cells = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
    private val textareas = Regex("""(<textarea\b[^>]*>)([\s\S]*?)</textarea>""", RegexOption.IGNORE_CASE)

    private fun eamsListStatusText(html: String): String {
        val visible = eamsVisibleText(html)
        val buttonTexts = buttonValue.findAll(html).mapNotNull { m ->
            eamsAttributes(m.value)["value"]?.trim()?.takeIf(String::isNotEmpty)
        }.toList()
        return (listOf(visible) + buttonTexts).joinToString(" ").trim()
    }

    data class EvaluationListInfo(val term: String?, val rowCount: Int, val hasAnswerButton: Boolean, val alreadyDone: Boolean, val notOpen: Boolean)
    fun parseEvaluationListHtml(html: String): EvaluationListInfo {
        val text = eamsVisibleText(html)
        val statusText = eamsListStatusText(html)
        val noScripts = scriptBlock.replace(html, " ")
        val grid = Regex("""<tbody\b[^>]*id=["']?grid\d+_data["']?[^>]*>([\s\S]*?)</tbody>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?: Regex("""<table\b[^>]*class=["'][^"']*gridtable[^"']*["'][^>]*>[\s\S]*?<tbody\b[^>]*>([\s\S]*?)</tbody>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1).orEmpty()
        return EvaluationListInfo(term.find(text)?.value, rows.findAll(grid).count { cells.containsMatchIn(it.value) },
            answer.containsMatchIn(noScripts), done.containsMatchIn(statusText), closed.containsMatchIn(statusText))
    }

    fun parseEvaluationAnswerHtml(html: String): EvaluationFormResult {
        val text = eamsVisibleText(html)
        val statusText = eamsListStatusText(html)
        val form = forms.findAll(html).firstOrNull { m ->
            val attrs = eamsAttributes(m.value.substringBefore('>'))
            attrs["id"] == "finalEvaluateForm" || attrs["action"]?.contains("saveAnswer.action") == true || scoreField.containsMatchIn(m.value)
        }?.value ?: html
        val action = eamsAttributes(form.substringBefore('>'))["action"] ?: EVALUATION_SAVE_URL
        val hidden = inputs.findAll(form).map { eamsAttributes(it.value) }
            .filter { it["type"].equals("hidden", ignoreCase = true) && !it["name"].isNullOrEmpty() }
            .associate { it.getValue("name") to it["value"].orEmpty() }
        val decoded = rows.findAll(form).mapNotNull { match ->
            val row = match.groupValues[1]
            val fields = inputs.findAll(row).map { eamsAttributes(it.value) }.toList()
            val score = fields.firstOrNull { scoreField.matches(it["name"].orEmpty()) } ?: return@mapNotNull null
            val name = score.getValue("name")
            val ids = scoreField.matchEntire(name)!!.groupValues
            val commentName = "content_${ids[1]}_${ids[2]}"
            val comment = fields.firstOrNull { it["name"] == commentName }
            val area = textareas.findAll(row).firstOrNull { eamsAttributes(it.groupValues[1])["name"] == commentName }
            val value = comment?.get("value") ?: area?.groupValues?.get(2)?.let(::decodeEamsHtml).orEmpty()
            val max = (comment?.get("maxlength") ?: area?.let { eamsAttributes(it.groupValues[1])["maxlength"] })?.toIntOrNull()
            val columns = cells.findAll(row).map { eamsVisibleText(it.groupValues[1]) }.toList()
            fun column(i: Int) = columns.getOrElse(i) { "" }
            EvaluationRow(column(0).toIntOrNull() ?: 0, column(1), column(2), column(3), column(4), name, commentName,
                ids[1], ids[2], score["value"].orEmpty().trim(), value.trim(), max?.takeIf { it > 0 } ?: 200)
        }.distinctBy { it.scoreField }.mapIndexed { index, row -> if (row.index > 0) row else row.copy(index = index + 1) }.toList()
        val status = when {
            eamsAuthRequired(EamsHttpResponse(200, html)) -> EvaluationStatus.AUTH_REQUIRED
            decoded.isNotEmpty() -> EvaluationStatus.OK
            done.containsMatchIn(statusText) -> EvaluationStatus.DONE
            closed.containsMatchIn(statusText) -> EvaluationStatus.NOT_OPEN
            else -> EvaluationStatus.ERROR
        }
        return EvaluationFormResult(status = status, term = term.find(text)?.value,
            token = if (status == EvaluationStatus.OK) hidden["token"].orEmpty() else "",
            actionPath = action,
            hiddenFields = if (status == EvaluationStatus.OK) hidden.filterKeys { it != "token" && !scoreField.matches(it) && !contentField.matches(it) } else emptyMap(),
            rows = if (status == EvaluationStatus.OK) decoded else emptyList(),
            rules = EvaluationEngine.parseEvaluationRuleText(text),
            portalUrl = if (status == EvaluationStatus.OK) EVALUATION_ANSWER_URL else EVALUATION_LIST_URL)
    }

    fun parseEvaluationSaveHtml(html: String): EvaluationSubmitResult {
        val visible = eamsVisibleText(html)
        val text = (listOf(visible) + eamsAlerts(html)).joinToString(" ").trim()
        val response = EamsHttpResponse(200, html)
        return when {
            eamsRateLimited(response) -> fail(EvaluationStatus.RATE_LIMITED, "教务系统提示操作过快")
            eamsAuthRequired(response) -> fail(EvaluationStatus.AUTH_REQUIRED, "教务登录已失效")
            Regex("失败|错误|不能小于|上限|超过|重复|token|失效|未填|不合法|异常|请重新|不可为空|不能为空", RegexOption.IGNORE_CASE).containsMatchIn(text) ->
                fail(EvaluationStatus.REJECTED, "教务拒绝提交，请到官方原页检查评教表单")
            Regex("提交成功|保存成功|评教成功|已完成评教|评教完成").containsMatchIn(text) -> success()
            else -> fail(EvaluationStatus.ERROR, "教务未明确确认提交结果，请刷新核对")
        }
    }

    fun resolveEvaluationActionUrl(action: String): String {
        val url = EVALUATION_ANSWER_URL.toHttpUrl().resolve(action.ifBlank { EVALUATION_SAVE_URL })
            ?: throw IllegalArgumentException("评教提交地址无效")
        checkedEamsUrl(url.toString())
        require(url.encodedPath == "/eams/quality/stdFinishEvaluate!saveAnswer.action") { "评教提交地址无效" }
        return url.toString()
    }

    internal fun fail(status: EvaluationStatus, message: String) = EvaluationSubmitResult(false, status, message)
    internal fun success() = EvaluationSubmitResult(true, EvaluationStatus.OK, "终结性评教已提交完成")
}

internal class EvaluationService(
    private val transport: EamsTransport,
    private val recover: suspend () -> Boolean = { false },
    private val clearTransport: () -> Unit = {},
) {
    private val gate = Any()
    private var session = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var latestForm: EvaluationFormResult? = null
    private val submitLock = Mutex()

    fun reset() {
        synchronized(gate) {
            session.cancel()
            latestForm = null
            clearTransport()
            session = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
    }

    private class Failure(val status: EvaluationStatus) : Exception()

    private suspend fun request(url: String, form: Map<String, String>? = null, referer: String? = null): EamsHttpResponse =
        transport.request(checkedEamsUrl(url).toString(), form, referer, false)

    private fun checked(response: EamsHttpResponse): String {
        if (eamsRateLimited(response)) throw Failure(EvaluationStatus.RATE_LIMITED)
        if (eamsAuthRequired(response)) throw Failure(EvaluationStatus.AUTH_REQUIRED)
        if (response.code !in 200..299) throw Failure(EvaluationStatus.ERROR)
        return response.body
    }

    suspend fun fetchEvaluationForm(): EvaluationFormResult {
        val owner = synchronized(gate) { session }
        return owner.async {
            suspend fun load(): EvaluationFormResult {
                val list = EamsEvaluationClient.parseEvaluationListHtml(checked(request(EVALUATION_LIST_URL)))
                if (list.alreadyDone && !list.hasAnswerButton) return EvaluationFormResult(status = EvaluationStatus.DONE, term = list.term)
                if (list.notOpen && !list.hasAnswerButton) return EvaluationFormResult(status = EvaluationStatus.NOT_OPEN, term = list.term)
                val form = EamsEvaluationClient.parseEvaluationAnswerHtml(checked(request(EVALUATION_ANSWER_URL, referer = EVALUATION_LIST_URL)))
                return form.copy(term = form.term ?: list.term)
            }
            val result = try {
                try { load() } catch (e: Failure) {
                    if (e.status != EvaluationStatus.AUTH_REQUIRED) throw e
                    clearTransport()
                    if (!recover()) throw e
                    load()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Failure) { EvaluationFormResult(status = e.status, message = "无法读取评教，请确认教务会话后重试") }
            catch (_: Exception) { EvaluationFormResult(status = EvaluationStatus.ERROR, message = "无法读取评教表单") }
            synchronized(gate) { if (session === owner) latestForm = result.takeIf { it.status == EvaluationStatus.OK } }
            result
        }.await()
    }

    suspend fun submitEvaluationForm(payload: EvaluationSubmitPayload): EvaluationSubmitResult {
        val client = EamsEvaluationClient
        if (!submitLock.tryLock()) return client.fail(EvaluationStatus.RATE_LIMITED, "请勿重复提交评教")
        val (owner, activeForm) = synchronized(gate) { session to latestForm }
        try {
            if (activeForm == null || payload.token != activeForm.token || payload.actionPath != activeForm.actionPath)
                return client.fail(EvaluationStatus.REJECTED, "请刷新评教表单后再提交")
            val entries = payload.entries.associateBy { it.scoreField }
            if (entries.size != payload.entries.size || entries.size != activeForm.rows.size ||
                activeForm.rows.any { entries[it.scoreField]?.contentField != it.contentField }) {
                return client.fail(EvaluationStatus.REJECTED, "评教字段与当前表单不一致")
            }
            val validation = EvaluationEngine.validateEvaluationDraft(activeForm.rows,
                payload.entries.associate { it.scoreField to it.score }, payload.entries.associate { it.contentField to it.comment }, activeForm.rules)
            if (!validation.valid) return client.fail(EvaluationStatus.REJECTED, validation.issues.first())
            val target = runCatching { client.resolveEvaluationActionUrl(activeForm.actionPath) }.getOrElse {
                return client.fail(EvaluationStatus.ERROR, "评教提交地址无效")
            }
            val form = activeForm.hiddenFields.toMutableMap()
            if (activeForm.token.isNotBlank()) form["token"] = activeForm.token
            for (entry in payload.entries) {
                form[entry.scoreField] = entry.score.trim()
                form[entry.contentField] = entry.comment.trim()
            }
            return owner.async {
                try {
                    suspend fun verifyList(original: EvaluationSubmitResult): EvaluationSubmitResult {
                        val html = checked(request(EVALUATION_LIST_URL, referer = EVALUATION_ANSWER_URL))
                        val list = client.parseEvaluationListHtml(html)
                        return if (list.alreadyDone && !list.hasAnswerButton) client.success() else original
                    }
                    val response = request(target, form, EVALUATION_ANSWER_URL)
                    when {
                        eamsAuthRequired(response) -> client.fail(EvaluationStatus.AUTH_REQUIRED, "教务登录已失效，请重新获取评教表单")
                        eamsRateLimited(response) -> client.fail(EvaluationStatus.RATE_LIMITED, "教务系统提示操作过快")
                        response.code == 302 || response.code == 303 -> {
                            val redirect = response.location?.let { target.toHttpUrl().resolve(it) }
                            if (redirect == null) return@async client.fail(EvaluationStatus.ERROR, "未收到评教确认页面")
                            if (redirect.encodedPath != checkedEamsUrl(EVALUATION_LIST_URL).encodedPath ||
                                runCatching { checkedEamsUrl(redirect.toString()) }.isFailure) {
                                return@async client.fail(EvaluationStatus.ERROR, "未收到评教确认页面")
                            }
                            val html = checked(request(EVALUATION_LIST_URL, referer = EVALUATION_ANSWER_URL))
                            val result = client.parseEvaluationSaveHtml(html)
                            val list = client.parseEvaluationListHtml(html)
                            if (result.status == EvaluationStatus.ERROR && list.alreadyDone && !list.hasAnswerButton) client.success() else result
                        }
                        response.code in 200..299 -> {
                            val parsed = client.parseEvaluationSaveHtml(response.body)
                            if (parsed.status == EvaluationStatus.ERROR) verifyList(parsed) else parsed
                        }
                        else -> client.fail(EvaluationStatus.ERROR, "教务未明确确认提交结果")
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Failure) { client.fail(e.status, "无法读取提交确认，请刷新核对") }
                catch (_: Exception) { client.fail(EvaluationStatus.ERROR, "无法确认评教提交结果，请刷新核对") }
            }.awaitMutation()
        } finally {
            synchronized(gate) { if (owner === session && latestForm === activeForm) latestForm = null }
            submitLock.unlock()
        }
    }
}

fun resetEvaluationMemoryState() = EamsEvaluationClient.resetEvaluationMemoryState()
