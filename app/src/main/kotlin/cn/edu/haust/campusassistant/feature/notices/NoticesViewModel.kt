package cn.edu.haust.campusassistant.feature.notices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.NoticeDigestOutcome
import cn.edu.haust.campusassistant.data.MAX_NOTICE_COLLEGES
import cn.edu.haust.campusassistant.data.NoticeRepository
import cn.edu.haust.scraper.model.ScrapeResult
import cn.edu.haust.scraper.notices.CollegeCatalog
import cn.edu.haust.scraper.notices.NoticeBody
import cn.edu.haust.scraper.notices.NoticeListItem
import cn.edu.haust.scraper.notices.NoticeSourceKind
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class NoticeCategory(val label: String, val kind: NoticeSourceKind?) {
    ALL("全部", null),
    JWC("教务处", NoticeSourceKind.JWC),
    SCHOOL("全校通知", NoticeSourceKind.SCHOOL),
    NEWS("校园新闻", NoticeSourceKind.NEWS),
    COLLEGE("我的学院", NoticeSourceKind.COLLEGE),
}

data class NoticeDetailState(val item: NoticeListItem, val result: ScrapeResult<NoticeBody>? = null)

data class NoticesUiState(
    val notices: List<NoticeListItem> = emptyList(),
    val category: NoticeCategory = NoticeCategory.ALL,
    val query: String = "",
    val loading: Boolean = true,
    val listError: String? = null,
    val detail: NoticeDetailState? = null,
    val subscribedCollegeIds: Set<String> = emptySet(),
    val subscribedKeywords: Set<String> = emptySet(),
    val settingsLoaded: Boolean = false,
    val savingSubscriptions: Boolean = false,
    val subscriptionError: String? = null,
    val digestEnabled: Boolean = false,
    val digestTime: String = "12:00",
    val testingDigest: Boolean = false,
    val digestMessage: String? = null,
)

@HiltViewModel
class NoticesViewModel @Inject constructor(
    private val repository: NoticeRepository,
    private val pushManager: NativePushManager,
) : ViewModel() {
    private val _state = MutableStateFlow(NoticesUiState(
        digestEnabled = repository.digestEnabled,
        digestTime = repository.digestTime,
    ))
    val state = _state.asStateFlow()

    private var settingsJob: Job? = null
    private var listJob: Job? = null
    private var detailJob: Job? = null
    private var activeUsername: String? = null

    init {
        observeSettings()
        viewModelScope.launch {
            pushManager.changes.collect {
                _state.update { it.copy(digestEnabled = repository.digestEnabled, digestTime = repository.digestTime) }
            }
        }
    }

    fun setCategory(category: NoticeCategory) = _state.update { it.copy(category = category) }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun setSubscribedCollegeIds(ids: Set<String>) {
        val current = _state.value
        if (!current.settingsLoaded || current.savingSubscriptions) return
        if (ids == current.subscribedCollegeIds) {
            refresh()
            return
        }
        _state.update { it.copy(savingSubscriptions = true, subscriptionError = null) }
        viewModelScope.launch {
            try {
                repository.setSubscribedCollegeIds(ids)
            } catch (_: IOException) {
                _state.update { it.copy(subscriptionError = "订阅保存失败，请重试。") }
            } finally {
                _state.update { it.copy(savingSubscriptions = false) }
            }
        }
    }

    fun setSubscribedKeywords(keywords: Set<String>) {
        val clean = keywords.map(NoticeKeywordMatcher::normalizeKeyword)
            .filter(String::isNotBlank)
            .distinct()
            .take(NoticeKeywordMatcher.MAX_KEYWORDS)
            .toSet()
        _state.update { it.copy(subscribedKeywords = clean) }
        viewModelScope.launch {
            runCatching { repository.setSubscribedKeywords(clean) }
        }
    }

    fun toggleSubscribedKeyword(keyword: String) {
        val normalized = NoticeKeywordMatcher.normalizeKeyword(keyword)
        if (normalized.isBlank()) return
        val current = _state.value.subscribedKeywords
        val next = if (normalized in current) current - normalized else (current + normalized)
        setSubscribedKeywords(next)
    }

    fun refresh() {
        val current = _state.value
        if (!current.settingsLoaded) {
            observeSettings()
            return
        }
        listJob?.cancel()
        _state.update { it.copy(loading = true, listError = null) }
        val colleges = current.subscribedCollegeIds.mapNotNull(CollegeCatalog::findById)
        listJob = viewModelScope.launch {
            when (val result = repository.fetchNotices(colleges)) {
                is ScrapeResult.TrustedData -> publishNotices(result.data)
                is ScrapeResult.TrustedEmpty -> publishNotices(emptyList())
                is ScrapeResult.NetworkOrParseError -> showListError(result.detail)
                else -> showListError("暂时无法读取通知，请重试。")
            }
        }
    }

    fun openNotice(item: NoticeListItem) {
        detailJob?.cancel()
        _state.update { it.copy(detail = NoticeDetailState(item)) }
        detailJob = viewModelScope.launch {
            val result = repository.fetchBody(item)
            _state.update { it.copy(detail = NoticeDetailState(item, result)) }
        }
    }

    fun closeNotice() {
        detailJob?.cancel()
        _state.update { it.copy(detail = null) }
    }

    fun setDigestEnabled(enabled: Boolean) {
        val current = _state.value
        if (!current.settingsLoaded || current.testingDigest) return
        repository.syncDigestColleges(enabled, repository.digestTime, current.subscribedCollegeIds.mapNotNull(CollegeCatalog::findById))
        _state.update { it.copy(digestEnabled = enabled, digestMessage = null) }
    }

    fun previewDigest() {
        if (!_state.value.settingsLoaded || _state.value.testingDigest) return
        _state.update { it.copy(testingDigest = true, digestMessage = null) }
        viewModelScope.launch {
            try {
                val result = pushManager.previewNoticeDigest()
                val message = when (result?.outcome) {
                    NoticeDigestOutcome.SENT -> "测试午报已发送，共 ${result.count} 条通知。"
                    NoticeDigestOutcome.NO_NEW_NOTICES -> "测试已发送，今日及昨日暂无新通知。"
                    NoticeDigestOutcome.SOURCES_UNAVAILABLE -> "测试已发送，暂时无法获取校园通知。"
                    NoticeDigestOutcome.NOTIFICATIONS_BLOCKED -> "午报通知未获授权，请检查系统通知设置。"
                    null -> "午报配置已变化，请重新测试。"
                }
                _state.update { it.copy(digestMessage = message) }
            } finally {
                _state.update { it.copy(testingDigest = false) }
            }
        }
    }

    private fun observeSettings() {
        if (settingsJob?.isActive == true) return
        _state.update { it.copy(loading = true, listError = null) }
        settingsJob = viewModelScope.launch {
            repository.settings.map { Triple(it.activeUsername, it.subscribedCollegeIds, it.subscribedNoticeKeywords) }
                .distinctUntilChanged()
                .catch { error ->
                    if (error !is IOException) throw error
                    _state.update { it.copy(settingsLoaded = false) }
                    showListError("暂时无法读取订阅，请重试。")
                }
                .collect { (username, storedIds, storedKeywords) ->
                    val previous = _state.value
                    val identityChanged = activeUsername?.let { it != username } == true
                    val collegeIdsChanged = previous.subscribedCollegeIds != storedIds.mapNotNull(CollegeCatalog::findById).take(MAX_NOTICE_COLLEGES).mapTo(mutableSetOf()) { it.id }
                    activeUsername = username
                    val colleges = storedIds.mapNotNull(CollegeCatalog::findById).take(MAX_NOTICE_COLLEGES)
                    val ids = colleges.mapTo(mutableSetOf()) { it.id }
                    if (identityChanged) closeNotice()
                    _state.update {
                        it.copy(
                            settingsLoaded = true,
                            subscribedCollegeIds = ids,
                            subscribedKeywords = storedKeywords,
                            notices = if (identityChanged) emptyList() else it.notices.filter { item ->
                                item.sourceKind != NoticeSourceKind.COLLEGE || item.sourceId in ids
                            },
                        )
                    }
                    when {
                        identityChanged -> repository.syncDigestColleges(repository.digestEnabled, repository.digestTime, colleges, emptyList())
                        previous.settingsLoaded && previous.subscribedCollegeIds != ids ->
                            repository.syncDigestColleges(repository.digestEnabled, repository.digestTime, colleges)
                    }
                    if (!previous.settingsLoaded || identityChanged || collegeIdsChanged) {
                        refresh()
                    }
                }
        }
    }

    private fun publishNotices(notices: List<NoticeListItem>) {
        val current = _state.value
        val colleges = current.subscribedCollegeIds.mapNotNull(CollegeCatalog::findById)
        repository.syncDigestColleges(repository.digestEnabled, repository.digestTime, colleges, notices)
        repository.checkKeywordAlerts(notices, current.subscribedKeywords)
        _state.update { it.copy(notices = notices, loading = false, listError = null) }
    }

    private fun showListError(message: String) = _state.update { it.copy(loading = false, listError = message) }
}
