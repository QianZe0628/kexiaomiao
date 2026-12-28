package cn.edu.haust.scraper.model

import kotlinx.serialization.Serializable

/**
 * 科小喵数据可信度分级契约（遵循 AGENTS.md 约束）：
 * 明确区分可信数据、可信空数据、未接入、认证过期、网络/解析错误与旧缓存。
 */
@Serializable
enum class DataTrustLevel {
    TRUSTED_LIVE,
    TRUSTED_EMPTY,
    STALE_CACHE,
    AUTH_EXPIRED,
    NETWORK_OR_PARSE_ERROR,
    NOT_INTEGRATED,
}

sealed interface ScrapeResult<out T> {
    val trustLevel: DataTrustLevel

    data class TrustedData<T>(
        val data: T,
        val fetchedAtEpochMs: Long,
        val source: String = "live",
    ) : ScrapeResult<T> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.TRUSTED_LIVE
    }

    data class TrustedEmpty(
        val fetchedAtEpochMs: Long,
        val reason: String = "empty",
    ) : ScrapeResult<Nothing> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.TRUSTED_EMPTY
    }

    data class StaleCache<T>(
        val cachedData: T,
        val cachedAtEpochMs: Long,
        val refreshError: String,
    ) : ScrapeResult<T> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.STALE_CACHE
    }

    data class AuthExpired(
        val domain: String,
        val detail: String,
    ) : ScrapeResult<Nothing> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.AUTH_EXPIRED
    }

    data class NetworkOrParseError(
        val stage: String,
        val detail: String,
        val retryable: Boolean = true,
    ) : ScrapeResult<Nothing> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.NETWORK_OR_PARSE_ERROR
    }

    data class NotIntegrated(
        val feature: String,
        val plannedPhase: String,
    ) : ScrapeResult<Nothing> {
        override val trustLevel: DataTrustLevel = DataTrustLevel.NOT_INTEGRATED
    }
}

@Serializable
data class ScraperDomainDescriptor(
    val id: String,
    val packageName: String,
    val plannedPhase: String,
)

object ScraperRegistry {
    val domains: List<ScraperDomainDescriptor> = listOf(
        ScraperDomainDescriptor("eams", "cn.edu.haust.scraper.eams", "Phase 1"),
        ScraperDomainDescriptor("classrooms", "cn.edu.haust.scraper.classrooms", "Phase 2"),
        ScraperDomainDescriptor("chaoxing", "cn.edu.haust.scraper.chaoxing", "Phase 3"),
        ScraperDomainDescriptor("notices", "cn.edu.haust.scraper.notices", "Phase 2"),
        ScraperDomainDescriptor("electricity", "cn.edu.haust.scraper.electricity", "Phase 3"),
        ScraperDomainDescriptor("chargers", "cn.edu.haust.scraper.chargers", "Phase 3"),
        ScraperDomainDescriptor("campusmap", "cn.edu.haust.scraper.campusmap", "Phase 2"),
    )
}
