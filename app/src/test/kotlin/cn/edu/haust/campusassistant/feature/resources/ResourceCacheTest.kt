package cn.edu.haust.campusassistant.feature.resources

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.data.HekehuiRepository
import cn.edu.haust.scraper.resources.ResourceItem
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ResourceCacheTest {
    private val requests = AtomicInteger()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        requests.incrementAndGet()
        val path = chain.request().url.encodedPath
        if (path.contains("offline")) throw IOException("fixture")
        Response.Builder()
            .request(chain.request()).message("fixture").protocol(Protocol.HTTP_1_1).code(200)
            .body((if ("blank" in path) "" else path).toResponseBody()).build()
    }.build()
    private val repo by lazy { HekehuiRepository(RuntimeEnvironment.getApplication(), client) }
    private val one = ResourceItem(id = "数学", fileType = "docx", r2Url = "https://files.luoyangcampus.cn/docs/a.docx")

    @Test fun cacheMissesAreSerializedAndNonLatinKeysStayDistinct() = runBlocking {
        val results = List(3) { async { repo.downloadDocumentToCache(one).getOrThrow() } }.awaitAll()
        assertEquals(1, requests.get())
        assertEquals(1, results.distinct().size)
        val two = one.copy(id = "物理", r2Url = "https://files.luoyangcampus.cn/docs/b.docx")
        val second = repo.downloadDocumentToCache(two).getOrThrow()
        assertNotEquals(results.first(), second)
        assertEquals("/docs/a.docx", results.first().readText())
        assertEquals("/docs/b.docx", second.readText())
    }

    @Test fun rejectsUntrustedAndIncompleteResponsesWithoutPoisoningRetry() = runBlocking {
        val entry = one.copy(id = "single")
        assertTrue(repo.downloadDocumentToCache(entry.copy(r2Url = "https://files.example.invalid/a")).isFailure)
        assertEquals(0, requests.get())
        assertTrue(repo.downloadDocumentToCache(entry.copy(r2Url = one.r2Url + "/blank")).isFailure)
        assertTrue(repo.downloadDocumentToCache(entry.copy(r2Url = one.r2Url + "/offline")).isFailure)
        val good = repo.downloadDocumentToCache(entry).getOrThrow()
        assertEquals(3, requests.get())
        assertFalse(good.parentFile!!.listFiles().orEmpty().any { it.extension == "part" })
    }
}
