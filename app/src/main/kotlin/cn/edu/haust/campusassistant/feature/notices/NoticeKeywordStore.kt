package cn.edu.haust.campusassistant.feature.notices

import android.content.Context
import androidx.core.content.edit
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.core.push.PushPrefsBridge
import cn.edu.haust.scraper.notices.NoticeListItem

/**
 * 校园公告关键词订阅与本地高亮匹配引擎（零云端）。
 */
object NoticeKeywordMatcher {
    val RECOMMENDED_KEYWORDS = listOf(
        "奖学金",
        "四六级",
        "体测",
        "补考",
        "转专业",
        "放假",
        "推免",
        "创新学分",
    )

    const val MAX_KEYWORDS = 12

    fun normalizeKeyword(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(16)

    fun matchedKeywords(
        title: String,
        sourceName: String,
        keywords: Set<String>,
    ): List<String> {
        if (keywords.isEmpty()) return emptyList()
        val haystack = "$title $sourceName"
        return keywords.filter { kw ->
            kw.isNotBlank() && haystack.contains(kw, ignoreCase = true)
        }.sorted()
    }

    fun filterNewMatches(
        notices: List<NoticeListItem>,
        keywords: Set<String>,
        alreadySeenKeys: Set<String>,
    ): List<Pair<NoticeListItem, List<String>>> {
        if (keywords.isEmpty() || notices.isEmpty()) return emptyList()
        return notices.mapNotNull { item ->
            if (item.key in alreadySeenKeys) return@mapNotNull null
            val hits = matchedKeywords(item.title, item.sourceName, keywords)
            if (hits.isEmpty()) null else item to hits
        }
    }
}

object NoticeKeywordAlertStore {
    private const val PREFS_NAME = "haust_notice_keywords_v1"
    private const val KEY_BASELINE_DONE = "baseline_done"
    private const val KEY_SEEN_KEYS = "seen_keys"
    private const val KEY_MIRROR_KEYWORDS = "mirror_keywords"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun mirrorKeywords(context: Context, keywords: Set<String>) {
        prefs(context).edit {
            putStringSet(KEY_MIRROR_KEYWORDS, keywords)
        }
    }

    fun readMirroredKeywords(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_MIRROR_KEYWORDS, null).orEmpty()

    /**
     * 刷新到新校园公告时，检测是否命中用户订阅的关键词。
     * 首次建立基线静默记录已有公告 key，之后新增命中的公告立即推送本地通知。
     */
    fun onNoticesFetched(
        context: Context,
        notices: List<NoticeListItem>,
        keywords: Set<String>,
    ): List<Pair<NoticeListItem, List<String>>> {
        mirrorKeywords(context, keywords)
        if (notices.isEmpty()) return emptyList()
        val p = prefs(context)
        val baselineDone = p.getBoolean(KEY_BASELINE_DONE, false)
        val seen = p.getStringSet(KEY_SEEN_KEYS, null).orEmpty()
        val allCurrentKeys = notices.map(NoticeListItem::key)
        val nextSeen = (allCurrentKeys + seen).distinct().take(250).toSet()

        if (!baselineDone) {
            p.edit {
                putBoolean(KEY_BASELINE_DONE, true)
                putStringSet(KEY_SEEN_KEYS, nextSeen)
            }
            return emptyList()
        }

        val freshMatches = NoticeKeywordMatcher.filterNewMatches(notices, keywords, seen)
        p.edit { putStringSet(KEY_SEEN_KEYS, nextSeen) }

        if (freshMatches.isNotEmpty()) {
            val appContext = context.applicationContext
            val pushPrefs = PushPrefsBridge.prefs(appContext)
            if (!PushPrefsBridge.isMasterEnabled(pushPrefs)) return freshMatches
            val notifications = PushNotifications(appContext)
            notifications.ensureChannels()
            if (notifications.canPost(PushContract.CHANNEL_DIGEST)) {
                val (firstNotice, firstHits) = freshMatches.first()
                val kwLabel = firstHits.take(2).joinToString(" / ")
                val title = if (freshMatches.size == 1) {
                    "命中关键词「$kwLabel」· ${firstNotice.sourceName}"
                } else {
                    "命中关键词「$kwLabel」等 ${freshMatches.size} 条新通知"
                }
                val body = freshMatches.take(3).joinToString("\n") { (n, hits) ->
                    "· [${hits.first()}] ${n.title}"
                }
                notifications.post(
                    id = PushContract.NOTICE_KEYWORD_NOTIFICATION_ID,
                    channel = PushContract.CHANNEL_DIGEST,
                    title = title,
                    body = body,
                    route = "notices",
                )
            }
        }
        return freshMatches
    }
}
