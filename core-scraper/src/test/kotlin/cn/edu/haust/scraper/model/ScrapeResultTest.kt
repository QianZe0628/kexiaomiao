package cn.edu.haust.scraper.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrapeResultTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `trust levels distinguish empty, stale cache, auth expired, error and not integrated`() {
        val live = ScrapeResult.TrustedData(data = listOf("高等数学"), fetchedAtEpochMs = 1_700_000_000_000L)
        val empty = ScrapeResult.TrustedEmpty(fetchedAtEpochMs = 1_700_000_000_000L, reason = "no_courses_today")
        val stale = ScrapeResult.StaleCache(cachedData = listOf("线性代数"), cachedAtEpochMs = 1_699_000_000_000L, refreshError = "timeout")
        val authExpired = ScrapeResult.AuthExpired(domain = "eams", detail = "CAS session expired")
        val error = ScrapeResult.NetworkOrParseError(stage = "parse", detail = "missing table")
        val notIntegrated = ScrapeResult.NotIntegrated(feature = "chargers", plannedPhase = "Phase 3")

        assertEquals(DataTrustLevel.TRUSTED_LIVE, live.trustLevel)
        assertEquals(DataTrustLevel.TRUSTED_EMPTY, empty.trustLevel)
        assertEquals(DataTrustLevel.STALE_CACHE, stale.trustLevel)
        assertEquals(DataTrustLevel.AUTH_EXPIRED, authExpired.trustLevel)
        assertEquals(DataTrustLevel.NETWORK_OR_PARSE_ERROR, error.trustLevel)
        assertEquals(DataTrustLevel.NOT_INTEGRATED, notIntegrated.trustLevel)
    }

    @Test
    fun `scraper registry serializes all seven planned domains`() {
        val encoded = json.encodeToString(ScraperRegistry.domains)
        val decoded = json.decodeFromString<List<ScraperDomainDescriptor>>(encoded)
        assertEquals(7, decoded.size)
        assertTrue(decoded.any { it.id == "eams" && it.plannedPhase == "Phase 1" })
        assertTrue(decoded.any { it.id == "campusmap" && it.plannedPhase == "Phase 2" })
    }

    @Test
    fun `jsoup parses minimal html fixture cleanly on jvm`() {
        val doc = Jsoup.parse("<html><body><div class='course'>数据结构</div></body></html>")
        assertEquals("数据结构", doc.selectFirst(".course")?.text())
    }
}
