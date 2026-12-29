package cn.edu.haust.campusassistant.feature.assistant

import cn.edu.haust.campusassistant.core.network.readResponse
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONException
import org.json.JSONObject

/** The only optional campus context. No course names, classrooms, grades or free-form records. */
internal data class AssistantCounts(
    val lessonsToday: Int? = null,
    val nextExams: Int? = null,
    val pending: Int? = null,
) {
    fun preview(): String = listOfNotNull(
        lessonsToday?.let { "今日课程 $it 次" },
        nextExams?.let { "待考 $it 场" },
        pending?.let { "待办 $it 项" },
    ).joinToString(" · ")
}

internal class ModelProblem(val hint: String) : IOException(hint)

internal fun Throwable.modelHint(fallback: String = "连接失败，请检查网络和接口地址。"): String = when (this) {
    is ModelProblem -> hint
    is java.net.SocketTimeoutException -> "模型响应超时，请稍后重试。"
    is JSONException -> "无法识别模型的回复，请检查接口格式。"
    else -> fallback
}

internal val ByokConfig.ready: Boolean
    get() = ByokAiStore.normalizeEndpoint(baseUrl)?.let { hasApiKey || it.startsWith("http://") } == true

private val jsonMedia = "application/json; charset=utf-8".toMediaType()
private const val BODY_LIMIT = 4L * 1024 * 1024
private const val MAX_TEXT = 256 * 1024

/** Report only a local status description. Never display a provider error body or an exception message. */
private fun modelError(code: Int): Nothing {
    throw ModelProblem(when (code) {
        401, 403 -> "模型拒绝访问，请检查密钥和权限。"
        404 -> "未找到模型或接口，请检查配置。"
        429 -> "请求过于频繁或额度不足，请稍后再试。"
        in 500..599 -> "模型服务暂时不可用，请稍后再试。"
        else -> "请求未完成（HTTP $code），请检查配置。"
    })
}

private fun ResponseBody.readObject(): JSONObject {
    val input = source()
    if (input.request(BODY_LIMIT + 1)) throw ModelProblem("回复太长，请缩短问题后重试。")
    return JSONObject(input.readUtf8())
}

internal suspend fun requestReply(
    client: OkHttpClient,
    config: ByokConfig,
    apiKey: String?,
    prompt: String,
    counts: AssistantCounts?,
    onSnapshot: (String) -> Unit,
): String {
    val endpoint = ByokAiStore.normalizeEndpoint(config.baseUrl)
        ?: throw ModelProblem("请先检查模型接口地址。")
    if (apiKey.isNullOrBlank() && !endpoint.startsWith("http://")) throw ModelProblem("请先配置模型密钥。")
    val system = buildString {
        append("你是河南科技大学校园助手「科小喵」的 AI 问答伙伴，请用简洁、准确的中文回答学生问题。")
        counts?.preview()?.takeIf(String::isNotEmpty)?.let { append("\n用户本次同意附带的统计数据为").append(it) }
    }
    val messages = org.json.JSONArray()
        .put(JSONObject().put("role", "system").put("content", system))
        .put(JSONObject().put("role", "user").put("content", prompt))
    val json = JSONObject().put("model", config.model).put("messages", messages).put("stream", true)
    val request = Request.Builder().url(endpoint)
        .header("Accept", "text/event-stream, application/json")
        .header("Content-Type", "application/json")
        .post(json.toString().toRequestBody(jsonMedia))
        .apply { if (!apiKey.isNullOrBlank()) header("Authorization", "Bearer $apiKey") }
        .build()
    val job = currentCoroutineContext()
    val reply = StringBuilder()
    var last = 0L
    fun readChunk(obj: JSONObject) {
        if (obj.has("error") && !obj.isNull("error")) throw ModelProblem("模型未能处理问题，请检查配置后重试。")
        val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return
        val part = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return
        val next = part.opt("content") as? String ?: return
        if (next.isEmpty()) return
        if (next.length > MAX_TEXT - reply.length) throw ModelProblem("回复太长，请缩短问题后重试。")
        reply.append(next)
        val time = System.nanoTime()
        if (last == 0L || time - last >= 40_000_000L) {
            job.ensureActive()
            onSnapshot(reply.toString())
            last = time
        }
    }
    client.newCall(request).readResponse { response ->
        if (!response.isSuccessful) modelError(response.code)
        val body = response.body ?: throw ModelProblem("模型返回了空回复。")
        if (response.header("Content-Type").orEmpty().contains("application/json", ignoreCase = true)) {
            readChunk(body.readObject())
        } else {
            val input = body.source()
            while (!input.exhausted()) {
                job.ensureActive()
                if (input.indexOf(10.toByte(), 0, BODY_LIMIT + 1) < 0 && input.request(BODY_LIMIT + 1)) {
                    throw ModelProblem("回复太长，请缩短问题后重试。")
                }
                val line = input.readUtf8Line()?.trim() ?: break
                val payload = when {
                    line.startsWith("data:") -> line.removePrefix("data:").trim()
                    line.startsWith("{") -> line
                    else -> continue
                }
                if (payload == "[DONE]") break
                val chunk = try { JSONObject(payload) } catch (_: JSONException) { continue }
                readChunk(chunk)
            }
        }
    }
    job.ensureActive()
    return reply.toString().trim().ifEmpty { throw ModelProblem("模型未返回文字，请检查配置后重试。") }
}
