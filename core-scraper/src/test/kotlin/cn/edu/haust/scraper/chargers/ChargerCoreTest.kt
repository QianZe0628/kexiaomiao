package cn.edu.haust.scraper.chargers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerCoreTest {
    @Test
    fun formatsDisplayNamesAndGroupsStations() {
        assertEquals("乾园8号楼", ChargerCore.displayName("河科大开元校区乾园8"))
        assertEquals("德园1号楼", ChargerCore.displayName("河科大德园1"))
        assertEquals("小北门大功率1", ChargerCore.displayName("河科大小北门大功率1"))
        assertEquals("双新电器", ChargerCore.providerLabel("zzsx"))
        assertEquals("大功率快充", ChargerCore.providerLabel("isfdz"))

        val raw = """
            {
              "ageSec": 12,
              "freePorts": 10,
              "chargingPorts": 14,
              "totalPorts": 24,
              "total": 2,
              "stale": false,
              "items": [
                {"provider":"zzsx","stationId":"d1","name":"河科大开元校区乾园8","areaId":"a1","zone":"north","totalPorts":12,"freePorts":6,"chargingPorts":6,"maxElapsedMinutes":180},
                {"provider":"zzsx","stationId":"d2","name":"河科大开元校区乾园8","areaId":"a1","zone":"north","totalPorts":12,"freePorts":4,"chargingPorts":8,"maxElapsedMinutes":420}
              ]
            }
        """.trimIndent()
        val parsed = ChargerCore.parseStationListJson(raw)
        assertNotNull(parsed)
        val grouped = ChargerCore.groupStations(parsed!!.items)
        assertEquals(1, grouped.size)
        assertEquals("乾园8号楼", grouped[0].name)
        assertEquals(2, grouped[0].deviceCount)
        assertEquals(24, grouped[0].totalPorts)
        assertEquals(10, grouped[0].freePorts)
        assertEquals(420, grouped[0].maxElapsedMinutes)
        assertEquals("北区", grouped[0].zoneLabel)
        assertTrue(ChargerCore.capProgress(900.0) == 100)
    }
}
