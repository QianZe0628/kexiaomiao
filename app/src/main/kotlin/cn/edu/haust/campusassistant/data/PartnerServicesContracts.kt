package cn.edu.haust.campusassistant.data

import cn.edu.haust.scraper.model.ScrapeResult

/**
 * 预留给两位合作同学的新业务标准接口契约：
 * - 资料业务（StudyMaterialsRepository）
 * - 新版充电桩业务（ChargerStationRepository）
 * 待第一大阶段全量老版功能 1:1 跑通与视觉换新完成后，直接注入真实后端实现即可无缝上线。
 */
data class StudyMaterialSummary(
    val id: String,
    val title: String,
    val courseName: String,
    val category: String,
    val updatedAt: String,
)

data class ChargerStationSummary(
    val id: String,
    val name: String,
    val campus: String,
    val freeCount: Int,
    val totalCount: Int,
    val lng: Double?,
    val lat: Double?,
)

interface StudyMaterialsRepository {
    suspend fun listFeatured(): ScrapeResult<List<StudyMaterialSummary>> =
        ScrapeResult.NotIntegrated(feature = "合作资料业务", plannedPhase = "视觉换新后接入")
}

interface ChargerStationRepository {
    suspend fun listStations(): ScrapeResult<List<ChargerStationSummary>> =
        ScrapeResult.NotIntegrated(feature = "合作充电桩业务", plannedPhase = "视觉换新后接入")
}
