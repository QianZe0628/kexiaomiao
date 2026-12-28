package cn.edu.haust.scraper.notices

import kotlinx.serialization.Serializable

@Serializable
enum class NoticeSourceKind { SCHOOL, NEWS, JWC, COLLEGE }

@Serializable
data class CollegeSource(
    val id: String,
    val name: String,
    val shortName: String,
    val host: String,
    val listUrl: String,
)

@Serializable
data class NoticeListItem(
    val key: String,
    val id: String,
    val sourceKind: NoticeSourceKind,
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val date: String,
    val url: String,
    val fallbackUrl: String = "",
    val summary: String = "",
)

@Serializable
data class NoticeAttachment(val name: String, val url: String)

@Serializable
data class NoticeBody(
    val title: String,
    val date: String,
    val sourceName: String,
    val paragraphs: List<String>,
    val imageUrls: List<String> = emptyList(),
    val attachments: List<NoticeAttachment> = emptyList(),
    val originalUrl: String = "",
)
