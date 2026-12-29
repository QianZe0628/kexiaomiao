package cn.edu.haust.campusassistant.core.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncedCookieJarTest {
    private class FakeCookieBridge : CookieBridge {
        val store = mutableMapOf<String, String>()
        var flushCount = 0

        override fun setCookie(url: String, setCookie: String) {
            val pair = setCookie.substringBefore(';')
            store[url] = pair
        }

        override fun getCookie(url: String): String? = store[url]

        override fun removeAllCookies() {
            store.clear()
        }

        override fun flush() {
            flushCount++
        }
    }

    @Test
    fun flushesWhenCookiesAreSavedAndSkipsWhenEmpty() {
        val bridge = FakeCookieBridge()
        val jar = SyncedCookieJar(bridge)
        val url = "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/homeExt.action".toHttpUrl()

        jar.saveFromResponse(url, emptyList())
        assertEquals(0, bridge.flushCount)

        val cookie = Cookie.parse(url, "JSESSIONID=abc123; Path=/eams; Secure")!!
        jar.saveFromResponse(url, listOf(cookie))
        assertEquals(1, bridge.flushCount)
    }
}
