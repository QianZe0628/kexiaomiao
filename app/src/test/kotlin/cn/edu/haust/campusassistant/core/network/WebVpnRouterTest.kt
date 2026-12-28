package cn.edu.haust.campusassistant.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebVpnRouterTest {
    private val router = WebVpnRouter()

    @Test
    fun resolvesDirectAndWebVpnUrls() {
        assertEquals(
            "https://jwgl.haust.edu.cn/eams/courseTableForStd.action",
            router.resolveUrl(CampusService.EAMS, "/eams/courseTableForStd.action", RouteMode.DIRECT),
        )
        assertEquals(
            "https://jwgl-haust-edu-cn-s.haust.edu.cn/eams/courseTableForStd.action",
            router.resolveUrl(CampusService.EAMS, "/eams/courseTableForStd.action", RouteMode.WEBVPN),
        )
    }

    @Test
    fun remapsDirectAndWebVpnPreservingQuery() {
        val direct = "https://jwc.haust.edu.cn/tzgg.htm?page=2#top"
        val vpn = router.toWebVpnUrl(direct)
        assertEquals("https://jwc-haust-edu-cn-s.haust.edu.cn/tzgg.htm?page=2#top", vpn)
        assertEquals(direct, router.toDirectUrl(vpn))
    }

    @Test
    fun enforcesAllowedSchoolAndAuthHosts() {
        assertTrue(router.isAllowedSchoolHost("haust.edu.cn"))
        assertTrue(router.isAllowedSchoolHost("cas.haust.edu.cn"))
        assertTrue(router.isAllowedSchoolHost("jwgl-haust-edu-cn-s.haust.edu.cn"))
        assertFalse(router.isAllowedSchoolHost("evil-haust.edu.cn"))

        assertTrue(router.isAllowedAuthHost("passport2.chaoxing.com"))
        assertTrue(router.isAllowedAuthHost("h5cloud.17wanxiao.com"))
        assertFalse(router.isAllowedAuthHost("example.com"))
    }
}
