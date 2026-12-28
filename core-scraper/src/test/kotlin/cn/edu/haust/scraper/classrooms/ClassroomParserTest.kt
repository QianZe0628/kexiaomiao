package cn.edu.haust.scraper.classrooms

import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassroomParserTest {
    @Test
    fun mergesFiveSlotsAndComputesConsecutiveFreeSpans() {
        val slot0 = listOf(RawClassroomRecord("公教1", "开元公教1-201多媒体", "开元校区", "多媒体", 120))
        val slot1 = listOf(RawClassroomRecord("公教1", "开元公教1-201多媒体", "开元校区", "多媒体", 120))
        val slot2 = emptyList<RawClassroomRecord>()
        val slot3 = listOf(
            RawClassroomRecord("公教1", "开元公教1-201多媒体", "开元校区", "多媒体", 120),
            RawClassroomRecord("公教1", "开元公教1-305", "开元校区", "普通", 80),
        )
        val slot4 = emptyList<RawClassroomRecord>()

        val rooms = ClassroomParser.mergeDaySlots(listOf(slot0, slot1, slot2, slot3, slot4), "开元校区", "公教1")
        assertEquals(2, rooms.size)
        val r201 = rooms.first { it.compactName == "201" }
        assertEquals(2, r201.floorOrder)
        assertEquals("2 楼", r201.floorLabel)
        assertEquals(listOf(true, true, false, true, false), r201.freeSlots)
        assertEquals("1–4节连空 · 7–8节", r201.freeSpanSummary)
    }

    @Test
    fun sortsBuildingsAndUnwrapsEnvelopes() {
        val sorted = ClassroomParser.sortBuildings(listOf("文科1号楼", "公教2", "工科1号楼", "公教1", "图书馆"))
        assertEquals(listOf("公教1", "公教2", "工科1号楼", "文科1号楼", "图书馆"), sorted)

        val ok = ClassroomParser.unwrapEnvelope("""{"code":200,"data":["开元校区","西苑校区"]}""")
        assertTrue(ok is ClassroomApiPayload.Ok)
        assertEquals(listOf("开元校区", "西苑校区"), ClassroomParser.parseStringList((ok as ClassroomApiPayload.Ok).data))

        val auth = ClassroomParser.unwrapEnvelope("""{"code":401,"msg":"token expired"}""")
        assertTrue(auth is ClassroomApiPayload.AuthError)
    }

    @Test
    fun matchesClassroomBuildingToMapPoi() {
        val pois = listOf(
            CampusBuildingPoi("b1", "公教1教学楼", "teaching", 22.0, 112.418, 34.601, MapCampusId.KAIYUAN),
            CampusBuildingPoi("b2", "工科2号楼", "lab", 26.0, 112.415, 34.602, MapCampusId.KAIYUAN),
        )
        val hit1 = CampusMapCatalog.matchBuilding("开元公教1", pois)
        assertNotNull(hit1)
        assertEquals("b1", hit1?.id)

        val hit2 = CampusMapCatalog.matchBuilding("工科2", pois)
        assertEquals("b2", hit2?.id)
    }
}
