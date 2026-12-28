package cn.edu.haust.campusassistant.feature.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class ByokPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
)

internal val byokPresets = listOf(
    ByokPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    ByokPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen3-8B"),
    ByokPreset("dashscope", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    ByokPreset("zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    ByokPreset("kimi", "Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
    ByokPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4.1-mini"),
    ByokPreset("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"),
    ByokPreset("custom", "自定义", "", ""),
)

internal data class ByokConfig(
    val presetId: String = "deepseek",
    val name: String = "DeepSeek",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val model: String = "deepseek-chat",
    val hasApiKey: Boolean = false,
)

/**
 * BYOK 自配 AI 配置与直连客户端（对齐 v0.4.2 隐私红线）：
 * - API Key 使用 AndroidKeyStore AES/GCM/NoPadding 加密落盘，绝不明文保存；
 * - 请求独立 OkHttpClient（NO_COOKIES、不跟重定向），绝不携带学校 Cookie 或学号；
 * - 默认只发送本次用户输入；开启脱敏上下文时经过严格正则脱敏后再拼接。
 */
internal object ByokAiStore {
    private const val PREFS = "haust_byok_ai_v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "haust.byok-ai-key.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private const val KEY_PRESET = "preset_id"
    private const val KEY_NAME = "provider_name"
    private const val KEY_URL = "base_url"
    private const val KEY_MODEL = "model"
    private const val KEY_API_CT = "api_key_ct"
    private const val KEY_API_IV = "api_key_iv"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun readConfig(context: Context): ByokConfig {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hasKey = !p.getString(KEY_API_CT, null).isNullOrBlank() &&
            !p.getString(KEY_API_IV, null).isNullOrBlank()
        return ByokConfig(
            presetId = p.getString(KEY_PRESET, "deepseek") ?: "deepseek",
            name = p.getString(KEY_NAME, "DeepSeek") ?: "DeepSeek",
            baseUrl = p.getString(KEY_URL, "https://api.deepseek.com/v1") ?: "https://api.deepseek.com/v1",
            model = p.getString(KEY_MODEL, "deepseek-chat") ?: "deepseek-chat",
            hasApiKey = hasKey,
        )
    }

    fun normalizeEndpoint(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        val isLocal = parsed.host == "127.0.0.1" || parsed.host == "localhost" ||
            parsed.host.startsWith("192.168.") || parsed.host.startsWith("10.")
        if (!parsed.isHttps && !isLocal) return null
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    fun saveConfig(
        context: Context,
        presetId: String,
        name: String,
        baseUrl: String,
        model: String,
        newApiKey: String?,
    ): Result<ByokConfig> = runCatching {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        require(normalizeEndpoint(cleanUrl) != null) { "请填写合法的 HTTPS 接口地址（或本机/局域网地址）" }
        val cleanModel = model.trim()
        require(cleanModel.isNotEmpty()) { "请填写模型名称" }
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keyToStore = newApiKey?.trim().orEmpty()
        if (keyToStore.isNotEmpty()) {
            val (ct, iv) = encryptKey(keyToStore)
            p.edit(commit = true) {
                putString(KEY_PRESET, presetId)
                putString(KEY_NAME, name.trim().ifBlank { "自定义模型" })
                putString(KEY_URL, cleanUrl)
                putString(KEY_MODEL, cleanModel)
                putString(KEY_API_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
                putString(KEY_API_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            }
        } else {
            p.edit(commit = true) {
                putString(KEY_PRESET, presetId)
                putString(KEY_NAME, name.trim().ifBlank { "自定义模型" })
                putString(KEY_URL, cleanUrl)
                putString(KEY_MODEL, cleanModel)
            }
        }
        readConfig(context)
    }

    fun clearApiKey(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            remove(KEY_API_CT)
            remove(KEY_API_IV)
        }
        runCatching {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    private fun readDecryptedApiKey(context: Context): String? {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ctRaw = p.getString(KEY_API_CT, null) ?: return null
        val ivRaw = p.getString(KEY_API_IV, null) ?: return null
        return runCatching {
            val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val secretKey = ks.getKey(KEY_ALIAS, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, Base64.decode(ivRaw, Base64.NO_WRAP)))
            val plain = cipher.doFinal(Base64.decode(ctRaw, Base64.NO_WRAP))
            try {
                plain.toString(Charsets.UTF_8)
            } finally {
                plain.fill(0)
            }
        }.getOrNull()
    }

    private fun encryptKey(plaintext: String): Pair<ByteArray, ByteArray> {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val secretKey = (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            gen.generateKey()
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val raw = plaintext.toByteArray(Charsets.UTF_8)
        return try {
            cipher.doFinal(raw) to cipher.iv
        } finally {
            raw.fill(0)
        }
    }

    /** 严格脱敏，抹除学号、姓名、令牌、Cookie、密钥、邮箱、链接与长数字编号。 */
    fun redactForAi(text: String, studentName: String = ""): String {
        var clean = text
        val trimmedName = studentName.trim()
        if (trimmedName.isNotEmpty()) clean = clean.replace(trimmedName, "[姓名]")
        return clean
            .replace(Regex("""\beyJ[\w-]+\.[\w-]+\.[\w-]+"""), "[令牌]")
            .replace(Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE), "[链接]")
            .replace(
                Regex(
                    """(?:authorization|cookie|password|passwd|access[_-]?token|token|api[_-]?key|stuenc|ticket|jsessionid|密钥|密码|学号|姓名|身份证号?)\s*[:=：]\s*[^\n]+""",
                    RegexOption.IGNORE_CASE,
                ),
                "[敏感信息]",
            )
            .replace(Regex("""(?:bearer\s+|sk-|sk_|AIza)[\w./+=-]+""", RegexOption.IGNORE_CASE), "[密钥]")
            .replace(Regex("""[\w.+-]+@[\w.-]+\.\w+"""), "[邮箱]")
            .replace(Regex("""\d{6,}X?""", RegexOption.IGNORE_CASE), "[编号]")
    }

    suspend fun streamChat(
        context: Context,
        userPrompt: String,
        redactedCampusContext: String?,
        onDelta: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cfg = readConfig(context)
            val endpoint = normalizeEndpoint(cfg.baseUrl)
                ?: throw IOException("AI 接口地址无效，请先在模型配置中检查")
            val apiKey = readDecryptedApiKey(context)
            if (apiKey.isNullOrBlank() && !endpoint.startsWith("http://")) {
                throw IOException("尚未配置 API Key，请先点击「配置模型」填写")
            }

            val messages = JSONArray()
            val systemPrompt = buildString {
                append("你是河南科技大学校园助手「科小喵」的 AI 问答伙伴，请用简洁、准确的中文回答学生问题。")
                if (!redactedCampusContext.isNullOrBlank()) {
                    append("\n以下是用户主动同意附带的已脱敏校园摘要（不含学号和隐私）：\n")
                    append(redactedCampusContext)
                }
            }
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            messages.put(JSONObject().put("role", "user").put("content", userPrompt))

            val bodyJson = JSONObject()
                .put("model", cfg.model)
                .put("messages", messages)
                .put("stream", true)
                .toString()

            val reqBuilder = Request.Builder()
                .url(endpoint)
                .header("Accept", "text/event-stream, application/json")
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMedia))
            if (!apiKey.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }

            val accumulated = StringBuilder()
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = runCatching { resp.body?.string()?.take(200) }.getOrNull().orEmpty()
                    throw IOException("模型接口返回 HTTP ${resp.code}${if (errText.isNotBlank()) "：$errText" else ""}")
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val body = resp.body ?: throw IOException("模型返回空响应")
                if (contentType.contains("application/json")) {
                    val raw = body.string()
                    val obj = JSONObject(raw)
                    val content = obj.optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                    if (content.isNotBlank()) {
                        accumulated.append(content)
                        onDelta(content)
                    }
                } else {
                    BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val line = reader.readLine() ?: break
                            val trimmed = line.trim()
                            if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                            val payload = when {
                                trimmed.startsWith("data:") -> trimmed.removePrefix("data:").trim()
                                trimmed.startsWith("{") -> trimmed
                                else -> continue
                            }
                            if (payload == "[DONE]") break
                            val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                            if (chunk.has("error") && !chunk.isNull("error")) {
                                val msg = chunk.optJSONObject("error")?.optString("message")
                                    ?: chunk.optString("error")
                                throw IOException("模型返回错误：$msg")
                            }
                            val choice = chunk.optJSONArray("choices")?.optJSONObject(0) ?: continue
                            val part = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: continue
                            val delta = part.optString("content").takeIf { it.isNotEmpty() && it != "null" }
                            if (delta != null) {
                                accumulated.append(delta)
                                onDelta(delta)
                            }
                        }
                    }
                }
            }
            val result = accumulated.toString().trim()
            if (result.isEmpty()) throw IOException("模型未返回有效文本内容")
            result
        }
    }
}
