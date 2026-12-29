package cn.edu.haust.campusassistant.feature.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import cn.edu.haust.campusassistant.core.network.recoverable
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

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

    @Synchronized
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
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return null
        // Keep the same loopback exception as the Android network security configuration.
        if (!parsed.isHttps && parsed.host != "127.0.0.1" && parsed.host != "localhost") return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || parsed.query != null ||
            parsed.fragment != null
        ) return null
        val base = parsed.toString().trimEnd('/')
        return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
    }

    @Synchronized
    fun saveConfig(
        context: Context,
        presetId: String,
        name: String,
        baseUrl: String,
        model: String,
        newApiKey: String?,
    ): Result<ByokConfig> = recoverable {
        val endpoint = normalizeEndpoint(baseUrl)
            ?: throw ModelProblem("请填写 HTTPS 接口地址。仅本机可使用 HTTP，请勿在地址中放入密钥。")
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) throw ModelProblem("请填写模型名称")
        val old = readConfig(context)
        val keyToStore = newApiKey?.trim().orEmpty()
        if (keyToStore.isBlank() && old.hasApiKey && endpoint != normalizeEndpoint(old.baseUrl)) {
            throw ModelProblem("接口地址已改变，请填写新密钥或先清除旧密钥。")
        }
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = p.edit()
            .putString(KEY_PRESET, presetId)
            .putString(KEY_NAME, name.trim().ifBlank { "自定义模型" })
            .putString(KEY_URL, baseUrl.trim().trimEnd('/'))
            .putString(KEY_MODEL, cleanModel)
        if (keyToStore.isNotEmpty()) {
            val (ct, iv) = encryptKey(keyToStore)
            edit.putString(KEY_API_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            edit.putString(KEY_API_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
        }
        if (!edit.commit()) throw ModelProblem("保存未完成，请检查设备可用空间。")
        readConfig(context)
    }

    @Synchronized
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
    private val sensitiveField = Regex(
        """["']?(?:authorization|set-cookie|cookie|password|passwd|access[_-]?token|token|api[_-]?key|stuenc|ticket|jsessionid|密钥|密码|学号|姓名|身份证号?)["']?\s*(?:[:=：]|是|为|\s)\s*[^\n]+""",
        RegexOption.IGNORE_CASE,
    )
    private val jwt = Regex("""eyJ[\w-]+\.[\w-]+\.[\w-]+""")
    private val link = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)
    private val secret = Regex("""(?:bearer\s+|sk-|sk_|AIza)[\w./+=-]+""", RegexOption.IGNORE_CASE)
    private val email = Regex("""[\w.+-]+@[\w.-]+\.\w+""")
    private val identifier = Regex("""\d{6,}X?""", RegexOption.IGNORE_CASE)

    fun redactForAi(text: String, studentName: String = "", username: String = ""): String {
        var clean = text
        if (studentName.isNotBlank()) clean = clean.replace(studentName.trim(), "[姓名]")
        if (username.isNotBlank()) clean = clean.replace(username.trim(), "[账号]", ignoreCase = true)
        return clean.replace(sensitiveField, "[敏感信息]")
            .replace(jwt, "[令牌]").replace(link, "[链接]")
            .replace(secret, "[密钥]").replace(email, "[邮箱]").replace(identifier, "[编号]")
    }

    suspend fun streamChat(
        context: Context,
        config: ByokConfig,
        userPrompt: String,
        counts: AssistantCounts?,
        onSnapshot: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        recoverable {
            val key = synchronized(this@ByokAiStore) {
                if (readConfig(context) != config) throw ModelProblem("模型配置已变化，请确认后重试。")
                readDecryptedApiKey(context)
            }
            requestReply(client, config, key, redactForAi(userPrompt), counts, onSnapshot)
        }
    }
}
