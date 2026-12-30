package cn.edu.haust.scraper.chargers

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ChargerNativeParityTest {
    @Test
    fun parsesConfigPlacementsAndProviderContentWithoutUnsafeLinks() {
        val config = ChargerCore.parseAppConfig("""
            {
              "announcement":{"text":"临时公告"},
              "carousel":{"enabled":true,"items":[
                {"image":"/media/ad.png","title":"","label":"ad","link":"https://example.test/click","campaignId":5,"adSlot":2},
                {"title":"公告","label":"notice","link":"https://fake@example.test/","campaignId":6,"adSlot":3}
              ]},
              "siteBanner":{"title":"通用雨棚","url":"/media/banner.png","rate":"0.25","rateDetail":"第一档\n第二档"},
              "chargeNotice":{"title":"须知","text":"第一条\n第二条"},
              "siteBannerByProvider":{"zzsx":{"title":"双新雨棚"}}
            }
        """.trimIndent())!!
        assertEquals(listOf("", "公告", "临时公告"), config.announcements.map { it.title })
        assertEquals("https://charge.qianze.top/media/ad.png", config.announcements.first().imageUrl)
        assertEquals(5L, config.announcements.first().campaignId)
        assertEquals(2, config.announcements.first().adSlot)
        assertNull(config.announcements[1].campaignId)
        assertEquals("", config.announcements[1].linkUrl)
        assertEquals("双新雨棚", config.siteContentFor("zzsx").bannerTitle)
        assertEquals("通用雨棚", config.siteContentFor("unknown").bannerTitle)
        assertEquals(listOf("第一条", "第二条"), config.siteContentFor("zzsx").noticeLines)
        assertNull(ChargerCore.parseAppConfig("[]"))
    }

    @Test
    fun retainsProviderJumpOriginalPortsAndRecalculatesFromGps() {
        val input = ChargerStationItem(provider = "zzsx", stationId = "station", name = "示例楼",
            lat = 34.6, lng = 112.4, distanceMeters = 987.0, jump = ChargerJump("服务", "fixture-app"))
        val row = ChargerCore.groupStations(listOf(input)).single()
        assertEquals(input.jump, row.jump)
        val (wgsLat, wgsLng) = ChargerCore.gcj02ToWgs84(34.6, 112.4)!!
        assertEquals(0, ChargerCore.withDistances(listOf(row), wgsLat, wgsLng).single().distanceMeters)
        val rawOffset = ChargerCore.withDistances(listOf(row), 34.6, 112.4).single().distanceMeters!!
        assertTrue("Expected GCJ-02 to WGS-84 offset around 500-600m, got $rawOffset", rawOffset in 450..650)

        val calibratedRow = ChargerCore.groupStations(
            listOf(ChargerStationItem(provider = "zzsx", stationId = "qy8", name = "河科大开元校区乾园8", lat = 34.599, lng = 112.430)),
        ).single()
        assertEquals(0, ChargerCore.withDistances(listOf(calibratedRow), 34.60178, 112.422179).single().distanceMeters)

        val noCoordCalibrated = ChargerCore.groupStations(
            listOf(ChargerStationItem(provider = "isfdz", stationId = "xbm1", name = "河科大小北门大功率1")),
        ).single()
        assertEquals(0, ChargerCore.withDistances(listOf(noCoordCalibrated), 34.607294, 112.410467).single().distanceMeters)

        assertEquals(987, ChargerCore.withDistances(listOf(row), Double.NaN, 112.4).single().distanceMeters)
        assertEquals(987, ChargerCore.withDistances(listOf(row), 0.0, 0.0).single().distanceMeters)
        assertEquals("port:zzsx:station:00", ChargerCore.notifyPortKeyOf("zzsx", "station", "00"))
        assertEquals("00", ChargerCore.recommendPort(listOf(ChargerConnector("00", "AVAILABLE"))))
        assertEquals("0", ChargerCore.pinLabel(0))
        assertEquals("—", ChargerCore.pinLabel(null))
    }

    @Test
    fun computesDurationFromActualTimestampAndPicksLongestChargingPort() {
        val now = Instant.parse("2026-01-01T12:00:00Z").toEpochMilli()
        val ports = listOf(ChargerConnector("0", "OFFLINE", elapsedMinutes = 1000.0),
            ChargerConnector("1", "CHARGING", chargingSince = "2026-01-01T10:30:00Z"),
            ChargerConnector("2", "CHARGING", elapsedMinutes = 780.9))
        assertEquals(90, ChargerCore.describeCharge(ports[1], now).minutes)
        val longest = ChargerCore.deviceLongestCharging(ports, now)!!
        assertEquals(780, longest.minutes)
        assertTrue(longest.overtime)
        assertEquals(100, longest.percent)
        assertNull(ChargerCore.describeCharge(ChargerConnector(elapsedMinutes = -1.0), now).minutes)
    }
}
