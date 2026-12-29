package cn.edu.haust.campusassistant.feature.chaoxing

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every request terminates inside the interceptor. No network or Android cookie store. */
class CoursewareTransferTest {
    private val origin = "https://study.chaoxing.com/start"
    private val source = "https://study.chaoxing.com/lesson"
    private val requests = mutableListOf<Request>()
    private val cookiesRead = mutableListOf<String>()

    private fun client(redirect: (Int) -> String? = { null }) = OkHttpClient.Builder()
        .followRedirects(false)
        .addInterceptor { chain ->
            val req = chain.request()
            requests += req
            val to = redirect(requests.size)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                .code(if (to == null) 200 else 302).message("local fixture")
                .apply { if (to != null) header("Location", to) }
                .body("document".toResponseBody()).build()
        }.build()

    private suspend fun read(http: OkHttpClient, url: String = origin): String =
        withCoursewareResponse(url, source, "fixture", http, { cookiesRead += it; "fixture" }) {
            it.body!!.string()
        }

    @Test fun firstSuccessStopsImmediately() = runBlocking {
        assertEquals("document", read(client()))
        assertEquals(1, requests.size)
        assertEquals(source, requests.single().header("Referer"))
        assertEquals("fixture", requests.single().header("Cookie"))
    }

    @Test fun followsRelativeThenCdnWithoutSendingAccountHeaders() = runBlocking {
        val signed = "https://files.example.invalid/sample?part=one%2Btwo"
        val http = client { hop -> when (hop) { 1 -> "/next"; 2 -> signed; else -> null } }
        assertEquals("document", read(http, "http://study.chaoxing.com/start"))
        assertEquals(listOf(origin, "https://study.chaoxing.com/next", signed), requests.map { it.url.toString() })
        assertEquals(2, cookiesRead.size)
        assertNull(requests.last().header("Cookie"))
        assertNull(requests.last().header("Referer"))
        assertEquals("fixture", requests.last().header("User-Agent"))
    }

    @Test fun rejectsUntrustedStartAndDowngradeAndBoundsRedirectLoops() = runBlocking {
        suspend fun rejected(client: OkHttpClient, url: String = origin) {
            try {
                read(client, url)
                throw AssertionError("unexpected success")
            } catch (_: IOException) { /* expected */ }
        }
        rejected(client(), "https://chaoxing.com.example.invalid/file")
        assertTrue(requests.isEmpty())
        rejected(client { "http://files.example.invalid/bad" })
        assertEquals(1, requests.size)
        requests.clear()
        rejected(client { "/loop" })
        assertEquals(6, requests.size)
    }

    @Test fun cancellingDuringStreamingClosesTheResponse() = runBlocking {
        val arrived = CompletableDeferred<Response>()
        val finished = AtomicBoolean()
        val task = launch(Dispatchers.IO) {
            withCoursewareResponse(origin, source, null, client(), { null }) { response ->
                arrived.complete(response)
                try {
                    awaitCancellation()
                } finally {
                    finished.set(true)
                }
            }
        }
        withTimeout(5000) {
            arrived.await()
            task.cancelAndJoin()
        }
        assertTrue(task.isCancelled)
        assertTrue(finished.get())
        assertEquals(1, requests.size)
    }

    @Test fun sanitizesDirectoryAndFilenameWhileKeepingChineseAndExtension() {
        assertEquals("学习通课件", sanitizeDirName(" .. "))
        assertEquals("课件.bin", coursewareName(".."))
        assertEquals("复习_提纲.pdf", resolveDownloadFileName(origin, "filename*=UTF-8''复习%2F提纲.pdf", null))
        val name = coursewareName("实验".repeat(80) + ".docx")
        assertTrue(name.endsWith(".docx"))
        assertTrue(name.toByteArray().size <= 220)
    }
}
