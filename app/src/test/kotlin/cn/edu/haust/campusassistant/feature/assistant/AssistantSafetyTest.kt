package cn.edu.haust.campusassistant.feature.assistant

import android.app.Application
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class AssistantSafetyTest {
    private val config = ByokConfig(baseUrl = "http://localhost/v1")
    private fun fakeReply(code: Int = 200, reply: String, type: String = "text/event-stream", see: (Request) -> Unit = {}) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            see(request)
            Response.Builder().code(code).request(request).protocol(Protocol.HTTP_1_1)
                .header("Content-Type", type).message("fixture").body(reply.toResponseBody()).build()
        }.build()

    @Test fun validatesEndpointAgainstTheAndroidNetworkPolicy() {
        for (preset in byokPresets.filter { it.baseUrl.isNotBlank() }) {
            val expected = "${preset.baseUrl}/chat/completions"
            assertEquals(expected, ByokAiStore.normalizeEndpoint(preset.baseUrl + "/"))
            assertEquals(expected, ByokAiStore.normalizeEndpoint(expected))
        }
        assertNotNull(ByokAiStore.normalizeEndpoint("http://127.0.0.1:8000"))
        assertNotNull(ByokAiStore.normalizeEndpoint("http://localhost/v1"))
        for (invalid in listOf(
            "http://10.example.invalid", "http://localhost.example.invalid", "https://test@host.invalid/",
            "file:///v1", "https://host.invalid/v1?auth=disabled", "https://host.invalid/v1#fragment",
        )) assertNull(ByokAiStore.normalizeEndpoint(invalid))
    }

    @Test fun changingProviderWithAnEmptyKeyCannotRebindOldCiphertext() {
        val context = RuntimeEnvironment.getApplication()
        // Opaque placeholders only. This test never calls the device key store.
        val prefs = context.getSharedPreferences("haust_byok_ai_v1", Context.MODE_PRIVATE)
        prefs.edit().putString("api_key_ct", "fixture").putString("api_key_iv", "fixture").commit()
        val before = ByokAiStore.readConfig(context)
        assertTrue(before.hasApiKey)
        val change = ByokAiStore.saveConfig(context, "custom", "本机", config.baseUrl, "local", null)
        assertTrue(change.isFailure)
        assertEquals(before, ByokAiStore.readConfig(context))
        val modelOnly = ByokAiStore.saveConfig(context, before.presetId, before.name, before.baseUrl, "updated", null)
        assertTrue(modelOnly.getOrThrow().hasApiKey)
        assertEquals("fixture", prefs.getString("api_key_ct", null))
        assertEquals("updated", ByokAiStore.readConfig(context).model)
    }

    @Test fun scrubsAccountNamesAndCredentialFieldsWithoutExposingServerErrors() = runBlocking {
        val value = "本机样例 test-user\n密码是hidden\n\"cookie\": \"hidden\"\nhttps://host.invalid/hidden\n" +
            "Bearer hidden\nhidden@example.invalid\n密钥：hidden\nToken=hidden"
        val redacted = ByokAiStore.redactForAi(value, "本机样例", "test-user")
        for (word in listOf("本机样例", "test-user", "hidden", "example.invalid")) assertFalse(word in redacted)
        val failures = listOf(
            fakeReply(401, "hidden"),
            fakeReply(reply = """data: {"error":{"message":"hidden"}}"""),
            fakeReply(reply = """{"error":{"message":"hidden"}}""", type = "application/json"),
            fakeReply(reply = """{"unexpected":"hidden"}""", type = "application/json"),
        )
        for (client in failures) {
            val failure = runCatching { requestReply(client, config, null, "提问", null) {} }.exceptionOrNull()
            assertTrue(failure is ModelProblem)
            assertFalse("hidden" in failure!!.modelHint())
        }
        assertFalse("hidden" in IOException("hidden").modelHint())
    }

    @Test fun jsonAndStreamSendJustOneTurnAndExplicitCounts() = runBlocking {
        var captured = ""
        val body = """{"choices":[{"message":{"content":"回答"}}]}"""
        val client = fakeReply(reply = body, type = "application/json; charset=utf-8") { req ->
            assertNull(req.header("Cookie"))
            assertNull(req.header("Authorization"))
            assertEquals("/v1/chat/completions", req.url.encodedPath)
            captured = Buffer().apply { req.body!!.writeTo(this) }.readUtf8()
        }
        assertEquals("回答", requestReply(client, config, null, "问题", null) {})
        val messages = JSONObject(captured).getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("问题", messages.getJSONObject(1).getString("content"))
        assertFalse("今日课程" in captured)
        requestReply(client, config, null, "问题", AssistantCounts(3, null, 2)) {}
        assertTrue("今日课程 3 次 · 待办 2 项" in captured)
        assertFalse("待考" in captured)
        val sse = listOf(
            ": keepalive", """data: {"choices":[{"delta":{"content":"河"}}]}""",
            """data: {"choices":[{"delta":{"content":"科"}}]}""",
            """data: {"choices":[{"delta":{"content":"大"}}]}""", "data: [DONE]",
            """data: {"choices":[{"delta":{"content":"超出"}}]}""",
        ).joinToString("\n")
        val frames = mutableListOf<String>()
        assertEquals("河科大", requestReply(fakeReply(reply = sse), config, null, "问题", null) { frames += it })
        assertTrue(frames.isNotEmpty() && frames.all { "河科大".startsWith(it) })
    }

    @Test fun cancellationAbortsBlockedSocket() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val stopped = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            entered.complete(Unit)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            if (chain.call().isCanceled()) stopped.countDown()
            throw IOException("end")
        }.build()
        val request = async(Dispatchers.Default) { requestReply(client, config, null, "离线样例", null) {} }
        withTimeout(5000) { entered.await() }
        request.cancelAndJoin()
        assertTrue(stopped.await(1, TimeUnit.SECONDS))
        assertTrue(request.isCancelled)
    }

    @Test fun lateRepliesCannotReplaceAnotherTurn() = runBlocking {
        val chat = AssistantConversation()
        val pending = CompletableDeferred<(String) -> Unit>()
        chat.ask(this, "旧问题") { emit ->
            pending.complete(emit)
            awaitCancellation()
        }
        val oldMessage = pending.await()
        chat.stop()
        assertFalse(chat.streaming)
        assertEquals("已停止生成", chat.messages.last().status)
        chat.clear()
        chat.ask(this, "新问题") { emit ->
            emit("新")
            oldMessage("旧回复")
            Result.success("新回复")
        }
        withTimeout(3000) { while (chat.streaming) yield() }
        oldMessage("又一次旧回复")
        assertEquals(listOf("新问题", "新回复"), chat.messages.map { it.text })
    }
}
