package cn.edu.haust.campusassistant.feature.chaoxing

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.network.CookieBridge
import cn.edu.haust.campusassistant.core.network.CredentialsStore
import cn.edu.haust.campusassistant.core.network.SyncedCookieJar
import cn.edu.haust.campusassistant.core.network.WebVpnRouter
import cn.edu.haust.campusassistant.data.ChaoxingRepository
import cn.edu.haust.scraper.chaoxing.ChaoxingDownloadRecord
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ChaoxingSessionTest {
    private val jar = SyncedCookieJar(object : CookieBridge {
        override fun getCookie(url: String): String? = null
        override fun setCookie(url: String, setCookie: String) = Unit
        override fun removeAllCookies() = error("学习通退出不能清除其他服务")
        override fun flush() = Unit
    })
    private val router = WebVpnRouter()
    private val received = CountDownLatch(3)
    private val release = CountDownLatch(1)
    private val calls = ConcurrentLinkedQueue<Call>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        calls.add(chain.call())
        received.countDown()
        release.await(10, TimeUnit.SECONDS)
        throw IOException("offline")
    }.build()

    private fun repository(): ChaoxingRepository {
        val app = RuntimeEnvironment.getApplication()
        return ChaoxingRepository(app, client, jar, CredentialsStore(app), router)
    }

    @Test fun enteringExamSafeModeCancelsInFlightCallsAndBlocksLoginAndRefresh() {
        val model = ChaoxingViewModel(repository(), router, jar)
        try {
            model.refresh()
            assertTrue(received.await(8, TimeUnit.SECONDS))
            model.toggleExamSafeMode(true)
            assertTrue(calls.all { it.isCanceled() })
            model.openLogin()
            model.refresh()
            model.refreshAutomatically()
            assertFalse(model.uiState.value.showLogin)
            assertFalse(model.uiState.value.loading)
            assertTrue(model.uiState.value.settings.examSafeMode)
            assertEquals(3, calls.size)
        } finally {
            release.countDown()
            model.viewModelScope.cancel()
        }
    }

    @Test fun logoutClearsAccountMetadataButKeepsDevicePreferences() = runBlocking {
        val repo = repository()
        repo.updateSettings { it.copy(ignoredCourses = listOf("物理"), autoLoadProgress = false) }
        repo.toggleManualDone("example")
        repo.recordDownload(ChaoxingDownloadRecord("fixture", "示例.pdf", uri = "content://fixture/one"))
        repo.logout(clearCredentials = false)
        val restored = repository()
        assertTrue(restored.downloadHistory.value.isEmpty())
        assertTrue(restored.manualDone.value.isEmpty())
        assertTrue(restored.settings.value.ignoredCourses.isEmpty())
        assertFalse(restored.settings.value.autoLoadProgress)
        assertTrue(calls.isEmpty())
    }
}
