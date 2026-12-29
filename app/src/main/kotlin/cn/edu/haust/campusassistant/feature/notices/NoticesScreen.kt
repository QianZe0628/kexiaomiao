package cn.edu.haust.campusassistant.feature.notices

import cn.edu.haust.campusassistant.core.designsystem.LiquidSwitch
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.runtime.rememberCoroutineScope
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.haust.scraper.notices.NoticeParser
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.AmbientGlassBackground
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidExpandableSearchBar
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.MAX_NOTICE_COLLEGES
import cn.edu.haust.scraper.model.ScrapeResult
import cn.edu.haust.scraper.notices.CollegeCatalog
import cn.edu.haust.scraper.notices.NoticeListItem
import cn.edu.haust.scraper.notices.NoticeSourceKind
import com.itos.coui.shape.CouiShape
import java.time.LocalDate

private val noticeShape = CouiShape(20.dp, 2.5f)
private val sheetShape = CouiShape(28.dp, 2.5f)
private val noticeChannels = listOf("全部", "教务处", "全校", "新闻", "学院")
private const val studentOnlyKey = "haust-notices-student-only"
private const val readNoticesKey = "haust-kxm-read-v1"

@Composable
fun NoticesScreen(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: NoticesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val preferences = remember(context) {
        context.applicationContext.getSharedPreferences("haust_notice_display", Context.MODE_PRIVATE)
    }
    var studentOnly by remember(preferences) { mutableStateOf(preferences.getBoolean(studentOnlyKey, true)) }
    var readKeys by remember(preferences) {
        mutableStateOf(preferences.getStringSet(readNoticesKey, null).orEmpty().toSet())
    }
    var showColleges by rememberSaveable { mutableStateOf(false) }
    var showDigest by rememberSaveable { mutableStateOf(false) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var collegeId by rememberSaveable { mutableStateOf<String?>(null) }
    val colleges = remember(state.subscribedCollegeIds) {
        state.subscribedCollegeIds.mapNotNull(CollegeCatalog::findById)
    }
    val selectedCollege = collegeId?.takeIf { it in state.subscribedCollegeIds }
    val studentNotices = remember(state.notices) { state.notices.filter(NoticeListItem::isStudentRelevant) }
    val available = if (studentOnly) studentNotices else state.notices
    val hiddenCount = state.notices.size - studentNotices.size
    val unreadCount = remember(available, readKeys) { available.count { it.key !in readKeys } }
    val visible = remember(available, readKeys, unreadOnly, state.category, selectedCollege, state.query) {
        val query = state.query.trim()
        val kind = state.category.kind
        available.filter { notice ->
            (kind == null || notice.sourceKind == kind) &&
                (kind != NoticeSourceKind.COLLEGE || selectedCollege == null || notice.sourceId == selectedCollege) &&
                (!unreadOnly || notice.key !in readKeys) &&
                (query.isEmpty() || notice.title.contains(query, ignoreCase = true) ||
                    notice.sourceName.contains(query, ignoreCase = true) ||
                    CollegeCatalog.findById(notice.sourceId)?.name?.contains(query, ignoreCase = true) == true)
        }
    }
    val today = LocalDate.now(CampusZone)
    val groups = remember(visible, today) { visible.groupBy { it.dateGroup(today) } }

    fun markRead(keys: Collection<String>) {
        readKeys = readKeys + keys
        preferences.edit().putStringSet(readNoticesKey, readKeys).apply()
    }

    fun toggleStudentOnly() {
        studentOnly = !studentOnly
        preferences.edit().putBoolean(studentOnlyKey, studentOnly).apply()
    }

    fun clearFilters() {
        unreadOnly = false
        collegeId = null
        viewModel.setCategory(NoticeCategory.ALL)
        viewModel.setQuery("")
    }

    val activeFilterSummary = buildList {
        if (unreadOnly) add("仅未读")
        if (!studentOnly) add("含全部教工公告")
    }.joinToString(" · ")
    val subtitle = buildString {
        append("未读 $unreadCount 条 · 订阅 ${state.subscribedCollegeIds.size}/$MAX_NOTICE_COLLEGES")
        if (activeFilterSummary.isNotEmpty()) append(" · $activeFilterSummary")
    }

    LiquidDetailScaffold(
        title = "校园通知",
        subtitle = subtitle,
        onBack = onBack,
        modifier = modifier,
        actions = {
            LiquidCircleButton(
                onClick = {
                    if (searchOpen && state.query.isNotBlank()) {
                        viewModel.setQuery("")
                    }
                    searchOpen = !searchOpen
                },
                contentDescription = if (searchOpen) "收起搜索" else "搜索通知",
                size = 42.dp,
            ) {
                Icon(
                    imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.Center).size(19.dp),
                    tint = if (searchOpen || state.query.isNotBlank()) iris.iris else iris.ink,
                )
            }
            LiquidMorphMenuButton(
                buttonSize = 42.dp,
                badgeDot = unreadOnly || !studentOnly,
                items = listOf(
                    LiquidMorphMenuItem(
                        label = "刷新通知",
                        icon = Icons.Outlined.Refresh,
                        badge = if (state.loading) "同步中" else null,
                        enabled = !state.loading,
                        onClick = viewModel::refresh,
                    ),
                    LiquidMorphMenuItem(
                        label = "订阅学院",
                        icon = Icons.Outlined.School,
                        badge = "${state.subscribedCollegeIds.size}/$MAX_NOTICE_COLLEGES",
                        enabled = state.settingsLoaded && !state.savingSubscriptions,
                        onClick = { showColleges = true },
                    ),
                    LiquidMorphMenuItem(
                        label = "午报设置",
                        icon = Icons.Outlined.NotificationsActive,
                        enabled = state.settingsLoaded,
                        onClick = { showDigest = true },
                    ),
                    LiquidMorphMenuItem(
                        label = "仅看学生相关",
                        icon = Icons.Outlined.FilterAlt,
                        badge = hiddenCount.takeIf { studentOnly && it > 0 }?.let { "蔽 $it" },
                        selected = studentOnly,
                        dividerBefore = true,
                        onClick = ::toggleStudentOnly,
                    ),
                    LiquidMorphMenuItem(
                        label = "只看未读",
                        icon = Icons.Outlined.MarkEmailUnread,
                        badge = unreadCount.toString(),
                        selected = unreadOnly,
                        onClick = { unreadOnly = !unreadOnly },
                    ),
                    LiquidMorphMenuItem(
                        label = "全部标为已读",
                        icon = Icons.Outlined.DoneAll,
                        enabled = unreadCount > 0,
                        onClick = { markRead(available.map(NoticeListItem::key)) },
                    ),
                ),
            )
        },
        headerExtra = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(
                    visible = searchOpen || state.query.isNotBlank(),
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    LiquidExpandableSearchBar(
                        query = state.query,
                        onQueryChange = viewModel::setQuery,
                        placeholder = "搜索标题或来源",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                LiquidSegmentedControl(
                    items = noticeChannels,
                    selectedIndex = state.category.ordinal,
                    onSelect = { viewModel.setCategory(NoticeCategory.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.category == NoticeCategory.COLLEGE && colleges.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LiquidChip("全部学院", selected = selectedCollege == null, onClick = { collegeId = null })
                        colleges.forEach { college ->
                            LiquidChip(
                                text = college.shortName,
                                selected = selectedCollege == college.id,
                                onClick = { collegeId = college.id },
                            )
                        }
                    }
                }
            }
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().hapticOverscroll(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = insets.calculateTopPadding() + 8.dp,
                bottom = 24.dp,
            ),
        ) {
            state.subscriptionError?.let { err -> item("sub_err") { NoticeError(err) } }
            if (state.loading) {
                item("loading_bar") {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = iris.iris, trackColor = iris.irisTint)
                }
            }
            state.listError?.let { error ->
                item("list_err") {
                    NoticeError(if (state.notices.isEmpty()) error else "$error 当前显示上次读取的通知。")
                }
            }
            if (visible.isNotEmpty()) {
                groups.entries.forEach { (groupLabel, notices) ->
                    item(key = "group:$groupLabel") {
                        Text(
                            text = groupLabel,
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall,
                            color = iris.slate,
                        )
                    }
                    items(notices, key = NoticeListItem::key) { notice ->
                        NoticeCard(notice, unread = notice.key !in readKeys, today = today) {
                            markRead(listOf(notice.key))
                            viewModel.openNotice(notice)
                        }
                    }
                }
            } else if (!state.loading && state.listError == null) {
                item {
                    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val filtered = state.query.isNotBlank() || unreadOnly || state.category != NoticeCategory.ALL
                        val allHidden = studentOnly && hiddenCount > 0 && available.isEmpty()
                        Text(
                            text = when {
                                state.category == NoticeCategory.COLLEGE && colleges.isEmpty() -> "订阅学院后即可查看学院通知。"
                                unreadOnly && state.query.isBlank() -> "没有未读通知。"
                                allHidden -> "当前没有学生相关通知。"
                                filtered -> "没有与筛选条件匹配的通知。"
                                else -> "暂无通知。"
                            },
                            color = iris.slate,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (allHidden || filtered) {
                            LiquidButton(
                                text = if (allHidden) "显示含教工通知" else "清除筛选",
                                onClick = if (allHidden) ::toggleStudentOnly else ::clearFilters,
                                primary = false,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showColleges) {
        CollegePickerSheet(
            subscribedIds = state.subscribedCollegeIds,
            onDismiss = { showColleges = false },
            onConfirm = { selectedIds ->
                collegeId = collegeId?.takeIf { it in selectedIds }
                viewModel.setSubscribedCollegeIds(selectedIds)
                showColleges = false
            },
        )
    }
    if (showDigest) {
        DigestSettingsSheet(state, viewModel::setDigestEnabled, viewModel::previewDigest) { showDigest = false }
    }
    state.detail?.let { detail ->
        NoticeReaderSheet(detail, onDismiss = viewModel::closeNotice, onRetry = { viewModel.openNotice(detail.item) })
    }
}

@Composable
private fun NoticeCard(notice: NoticeListItem, unread: Boolean, today: LocalDate, onClick: () -> Unit) {
    val iris = IrisKeepsake.palette
    val academic = remember(notice.title) { academicNotice.containsMatchIn(notice.title) && notice.isStudentRelevant() }
    val dot by animateColorAsState(
        targetValue = if (unread) iris.iris else Color.Transparent,
        label = "Notice unread dot",
    )
    LiquidGlassCard(
        onClick = onClick,
        shape = noticeShape,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (unread) "未读" else "已读" },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NoticeSourceBadge(notice)
                    Box(Modifier.weight(1f))
                    Text(
                        text = notice.displayDate(today),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.slate,
                        maxLines = 1,
                    )
                }
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (unread || academic) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        academic -> iris.iris
                        unread -> iris.ink
                        else -> iris.slate
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(6.dp).background(dot, CircleShape))
                Icon(Icons.Rounded.ChevronRight, null, tint = iris.grey, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun NoticeSourceBadge(notice: NoticeListItem) {
    val iris = IrisKeepsake.palette
    val (label, accent) = when (notice.sourceKind) {
        NoticeSourceKind.JWC -> "教务处" to iris.hueBlue
        NoticeSourceKind.SCHOOL -> "官网公告" to iris.hueTeal
        NoticeSourceKind.NEWS -> "校园新闻" to iris.hueApricot
        NoticeSourceKind.COLLEGE ->
            (CollegeCatalog.findById(notice.sourceId)?.shortName ?: notice.sourceName.ifBlank { "学院通知" }) to iris.hueIris
    }
    Text(
        text = label,
        modifier = Modifier.background(lerp(iris.card, accent, 0.16f), CircleShape)
            .border(Dp.Hairline, accent.copy(alpha = 0.32f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = lerp(iris.ink, accent, 0.46f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollegePickerSheet(subscribedIds: Set<String>, onDismiss: () -> Unit, onConfirm: (Set<String>) -> Unit) {
    val iris = IrisKeepsake.palette
    var draft by rememberSaveable { mutableStateOf(ArrayList(subscribedIds)) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = iris.ground,
        contentColor = iris.ink,
    ) {
        AmbientGlassBackground(Modifier.fillMaxHeight(0.82f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Text("订阅学院", style = MaterialTheme.typography.titleLarge)
                Text(
                    "已选 ${draft.size} 个，最多可订阅 $MAX_NOTICE_COLLEGES 个学院。",
                    Modifier.padding(vertical = 8.dp),
                    color = iris.slate,
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(CollegeCatalog.all, key = { it.id }) { college ->
                        val checked = college.id in draft
                        val enabled = checked || draft.size < MAX_NOTICE_COLLEGES
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(
                                value = checked,
                                enabled = enabled,
                                role = Role.Checkbox,
                                onValueChange = { select ->
                                    draft = ArrayList(if (select) draft + college.id else draft - college.id)
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                            Text(college.name, color = if (enabled) iris.ink else iris.grey)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    LiquidButton("取消", onClick = onDismiss, primary = false)
                    LiquidButton("确认订阅", onClick = { onConfirm(draft.toSet()) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DigestSettingsSheet(
    state: NoticesUiState,
    onEnabledChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    ModalBottomSheet(onDismissRequest = onDismiss, shape = sheetShape, containerColor = iris.ground, contentColor = iris.ink) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("午报设置", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("每日 ${state.digestTime} 校园通知午报", Modifier.weight(1f))
                LiquidSwitch(checked = state.digestEnabled, onCheckedChange = onEnabledChange, enabled = !state.testingDigest)
            }
            LiquidButton(
                text = if (state.testingDigest) "正在测试午报…" else "立即测试午报",
                onClick = onTest,
                enabled = !state.savingSubscriptions,
                loading = state.testingDigest,
                primary = false,
            )
            state.digestMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = iris.slate) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoticeReaderSheet(detail: NoticeDetailState, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val result = detail.result
    val body = when (result) {
        is ScrapeResult.TrustedData -> result.data
        is ScrapeResult.StaleCache -> result.cachedData
        else -> null
    }
    val originalUrl = body?.originalUrl.orEmpty().ifBlank { detail.item.url.ifBlank { detail.item.fallbackUrl } }
    var lightboxUrl by remember { mutableStateOf<String?>(null) }
    var inAppWebUrl by remember { mutableStateOf<String?>(null) }
    var downloadingUrl by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = iris.ground,
        contentColor = iris.ink,
    ) {
        AmbientGlassBackground(Modifier.fillMaxHeight(0.82f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NoticeSourceBadge(detail.item)
                    Text(
                        text = body?.date.orEmpty().ifBlank { detail.item.date },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.slate,
                    )
                    LiquidCircleButton(onClick = onDismiss, contentDescription = "关闭通知正文") {
                        Icon(Icons.Rounded.Close, null, Modifier.align(Alignment.Center).size(19.dp), tint = iris.ink)
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().hapticOverscroll(),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            text = body?.title.orEmpty().ifBlank { detail.item.title },
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (result == null) {
                        item {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = iris.iris, trackColor = iris.irisTint)
                            Text("正在读取正文…", Modifier.padding(top = 8.dp), color = iris.slate)
                        }
                    } else if (body != null) {
                        if (result is ScrapeResult.StaleCache) item { NoticeError("当前显示本地缓存。 ${result.refreshError}") }
                        items(body.paragraphs) { paragraph ->
                            Text(paragraph, style = MaterialTheme.typography.bodyLarge, color = iris.body)
                        }
                        if (body.paragraphs.isEmpty() && body.imageUrls.isNotEmpty()) {
                            item { Text("正文以图片形式发布。", color = iris.slate) }
                        }
                        items(body.imageUrls) { url ->
                            NoticeInlineImageCard(
                                url = url,
                                refererUrl = originalUrl,
                                onZoom = { lightboxUrl = url },
                                onOpenInApp = { inAppWebUrl = NoticeParser.toWebVpnUrl(url) },
                                onOpenExternal = { context.openNoticeUrl(url) },
                            )
                        }
                        if (body.attachments.isNotEmpty()) item { Text("附件", style = MaterialTheme.typography.titleMedium) }
                        items(body.attachments) { attachment ->
                            val isBusy = downloadingUrl == attachment.url
                            LiquidButton(
                                text = if (isBusy) "正在下载 ${attachment.name.ifBlank { "附件" }}…" else attachment.name.ifBlank { "下载附件" },
                                onClick = {
                                    if (downloadingUrl != null) return@LiquidButton
                                    downloadingUrl = attachment.url
                                    scope.launch {
                                        val res = downloadNoticeAttachment(
                                            context = context,
                                            rawUrl = attachment.url,
                                            displayName = attachment.name,
                                            refererUrl = originalUrl,
                                        )
                                        downloadingUrl = null
                                        res.onSuccess { (uri, mime, savedName) ->
                                            Toast.makeText(context, "已保存至 Download/科小喵/通知附件/$savedName", Toast.LENGTH_SHORT).show()
                                            runCatching {
                                                val openIntent = Intent(Intent.ACTION_VIEW)
                                                    .setDataAndType(uri, mime)
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                                context.startActivity(openIntent)
                                            }.onFailure {
                                                Toast.makeText(context, "已保存附件，可在文件管理器中打开", Toast.LENGTH_SHORT).show()
                                            }
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "附件下载失败，尝试在应用内打开", Toast.LENGTH_SHORT).show()
                                            inAppWebUrl = NoticeParser.toWebVpnUrl(attachment.url)
                                        }
                                    }
                                },
                                loading = isBusy,
                                enabled = downloadingUrl == null,
                                primary = false,
                                trailingIcon = Icons.Outlined.Download,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        item {
                            NoticeError(when (result) {
                                is ScrapeResult.AuthExpired -> result.detail
                                is ScrapeResult.NetworkOrParseError -> result.detail
                                else -> "暂时无法读取正文。"
                            })
                            LiquidButton("重新加载正文", onClick = onRetry, primary = false, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
                if (originalUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LiquidButton(
                            text = "应用内阅读原文",
                            onClick = { inAppWebUrl = NoticeParser.toWebVpnUrl(originalUrl) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        )
                        LiquidButton(
                            text = "浏览器打开",
                            onClick = { context.openNoticeUrl(originalUrl) },
                            primary = false,
                            trailingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        )
                    }
                }
            }
        }
    }
    lightboxUrl?.let { activeUrl ->
        NoticeImageLightboxDialog(
            url = activeUrl,
            refererUrl = originalUrl,
            onOpenExternal = { context.openNoticeUrl(activeUrl) },
            onDismiss = { lightboxUrl = null },
        )
    }
    inAppWebUrl?.let { targetUrl ->
        NoticeWebViewDialog(
            title = body?.title.orEmpty().ifBlank { detail.item.title },
            url = targetUrl,
            onOpenExternal = { context.openNoticeUrl(targetUrl) },
            onDismiss = { inAppWebUrl = null },
        )
    }
}

@Composable
private fun NoticeInlineImageCard(
    url: String,
    refererUrl: String,
    onZoom: () -> Unit,
    onOpenInApp: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    LaunchedEffect(url, refererUrl) {
        loading = true
        bitmap = loadRemoteImageBitmap(url, refererUrl)
        loading = false
    }
    val shape = CouiShape(16.dp, 2.5f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(iris.card)
            .border(0.75.dp, iris.outline, shape)
            .clickable(enabled = bitmap != null, onClick = onZoom)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            loading -> {
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = iris.iris, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            }
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = "通知图片，点击全屏缩放查看",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(CouiShape(12.dp, 2.5f)),
                    contentScale = ContentScale.Fit,
                )
                Text("点击图片可全屏双指缩放 / 双击放大", style = MaterialTheme.typography.labelSmall, color = iris.grey)
            }
            else -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidButton(
                        text = "应用内查看图片",
                        onClick = onOpenInApp,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                    LiquidButton(
                        text = "浏览器打开",
                        onClick = onOpenExternal,
                        primary = false,
                        trailingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeImageLightboxDialog(
    url: String,
    refererUrl: String,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(url, refererUrl) {
        loading = true
        bitmap = loadRemoteImageBitmap(url, refererUrl)
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(url) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                            onTap = { if (scale <= 1.05f) onDismiss() },
                        )
                    }
                    .pointerInput(url) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4.5f)
                            scale = nextScale
                            offset = if (nextScale <= 1.02f) Offset.Zero else offset + pan
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loading -> CircularProgressIndicator(color = Color.White)
                    bitmap != null -> Image(
                        bitmap = bitmap!!,
                        contentDescription = "通知原图预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                    else -> Text("图片加载失败，可点击右上角在浏览器查看", color = Color.White.copy(alpha = 0.85f))
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 42.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiquidButton(
                    text = "浏览器打开",
                    onClick = onOpenExternal,
                    primary = false,
                    trailingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                    height = 38.dp,
                )
                LiquidCircleButton(onClick = onDismiss, size = 40.dp, contentDescription = "关闭图片预览") {
                    Icon(Icons.Rounded.Close, null, Modifier.align(Alignment.Center).size(20.dp), tint = Color.White)
                }
            }
            Text(
                text = "双指捏合缩放 · 双击放大/还原",
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun NoticeWebViewDialog(
    title: String,
    url: String,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    var progress by remember(url) { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(iris.ground),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 42.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title.ifBlank { "通知原文" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LiquidButton(
                    text = "浏览器",
                    onClick = onOpenExternal,
                    primary = false,
                    height = 34.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                )
                LiquidCircleButton(onClick = onDismiss, size = 36.dp, contentDescription = "关闭原文阅读器") {
                    Icon(Icons.Rounded.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                }
            }
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = iris.iris,
                    trackColor = iris.chip,
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { viewCtx ->
                    WebView(viewCtx).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val target = request.url
                                val host = target.host.orEmpty().lowercase()
                                val isCampus = host == "haust.edu.cn" || host.endsWith(".haust.edu.cn")
                                if (!isCampus && (target.scheme == "https" || target.scheme == "http")) {
                                    context.openNoticeUrl(target.toString())
                                    return true
                                }
                                return false
                            }
                        }
                        loadUrl(url)
                    }
                },
                onRelease = { wv -> wv.stopLoading(); wv.destroy() },
            )
        }
    }
}

private suspend fun loadRemoteImageBitmap(rawUrl: String, refererUrl: String = ""): ImageBitmap? = withContext(Dispatchers.IO) {
    val safe = rawUrl.trim()
    if (!safe.startsWith("https://") && !safe.startsWith("http://")) return@withContext null
    val webVpn = NoticeParser.toWebVpnUrl(safe)
    val candidates = listOf(safe, webVpn).distinct()
    val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()

    for (candidate in candidates) {
        val loaded = runCatching {
            val conn = (URL(candidate).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                val cookie = cookieManager?.getCookie(candidate).orEmpty()
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                val ref = if (refererUrl.isNotBlank()) {
                    if (candidate == webVpn && webVpn != safe) NoticeParser.toWebVpnUrl(refererUrl) else refererUrl
                } else ""
                if (ref.isNotBlank()) setRequestProperty("Referer", ref)
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val contentType = conn.contentType.orEmpty().lowercase()
                if (contentType.contains("text/html") || contentType.contains("application/xhtml")) {
                    return@runCatching null
                }
                conn.inputStream.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) return@runCatching null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
        if (loaded != null) return@withContext loaded
    }
    null
}

@Composable
private fun NoticeError(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

private fun NoticeListItem.dateGroup(today: LocalDate): String = when {
    date == today.toString() -> "今天"
    date >= today.minusDays(7).toString() && date < today.toString() -> "近 7 天"
    else -> "更早"
}

private fun NoticeListItem.displayDate(today: LocalDate): String = when (date) {
    today.toString() -> "今天"
    today.minusDays(1).toString() -> "昨天"
    else -> if (date.startsWith("${today.year}-")) date.drop(5).replace('-', '/') else date
}

private val explicitStudent = Regex(
    "学生评教|全体学生|各位同学|同学们|在校生|学生选课|学生宿舍|校园招聘|双选会|(?:本科生|研究生|硕士生|博士生)(?!导师)",
)
private val academicNotice = Regex(
    "选课|退课|补选|重修|补考|缓考|期末|期中|考试|考场|成绩|绩点|学分|学籍|四六级|cet|普通话|体测|" +
        "转专业|辅修|毕业|答辩|学位|保研|推免|考研|调课|停课|补课|校历|评教|奖学金|助学金|学业|教学安排",
    RegexOption.IGNORE_CASE,
)
private val generalStudent = Regex(
    "学生|同学|本科|研究生|放假|开学|返校|迎新|军训|教材|导师双选|实习|就业|宣讲会|励志|助学贷款|勤工助学|" +
        "资助|评优|宿舍|公寓|澡堂|食堂|图书馆|自习|一卡通|校园卡|医保|体检|竞赛|大创|创新创业|挑战杯|蓝桥杯|" +
        "社团|志愿|团委|学生会|讲座|报告会|开放预约|检修|停水|停电|断网|校园网",
)
private val administrativeNotice = Regex(
    "招标|中标|评标|废标|流标|竞争性磋商|竞争性谈判|询价公告|询价采购|单一来源|政府采购|采购公告|采购项目|" +
        "比选公告|竞价公告|成交公告|维修改造工程|工程施工|工程监理|公务用车|资产清查|国有资产|固定资产|报废资产|" +
        "财务报销|预算申报|人事招聘|岗位招聘|公开招聘(?:专任)?(?:教师|辅导员|工作人员|博士)|人才引进",
)
private val facultyNotice = Regex(
    "教职工|教工|职称|岗位聘任|岗聘|聘期考核|年度考核|绩效工资|薪酬|工资调整|公积金|人事处|人事代理|高层次人才|" +
        "博士后|辅导员选聘|班主任考核|青年教师|专任教师|骨干教师|新进教师|教学名师|教师发展|师德师风|教师教学竞赛|" +
        "教师技能|教师培训|教代会|工会|女职工|离退休|老干部|干部任免|干部考察|任前公示|处级干部|科级干部|" +
        "民主生活会|党政联席|巡察|巡视|国家自然科学基金|国家社科基金|科研项目申报|横向课题|科研奖励|教学成果奖|" +
        "教改项目|一流课程申报|硕导遴选|博导遴选|导师遴选",
)
private val softAdministrative = Regex(
    "教师|师资|教授|人事|采购|竞价|课题申报|基金申报|教学团队|教研室|科技处|财务处|评审.*公示|监考教师",
)

private fun NoticeListItem.isStudentRelevant(): Boolean = when {
    explicitStudent.containsMatchIn(title) -> true
    administrativeNotice.containsMatchIn(title) || facultyNotice.containsMatchIn(title) -> false
    academicNotice.containsMatchIn(title) || generalStudent.containsMatchIn(title) -> true
    else -> !softAdministrative.containsMatchIn(title)
}

private fun Context.openNoticeUrl(url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) {
        Toast.makeText(this, "此链接无法打开。", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "未找到可打开链接的浏览器。", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, "此链接无法打开。", Toast.LENGTH_SHORT).show()
    }
}

private suspend fun downloadNoticeAttachment(
    context: Context,
    rawUrl: String,
    displayName: String,
    refererUrl: String,
): Result<Triple<Uri, String, String>> = withContext(Dispatchers.IO) {
    runCatching {
        val normalizedDirect = rawUrl.trim().let {
            if (it.startsWith("http://") && Uri.parse(it).host?.endsWith(".haust.edu.cn", ignoreCase = true) == true) {
                "https://" + it.removePrefix("http://")
            } else it
        }
        val vpnCandidate = NoticeParser.toWebVpnUrl(normalizedDirect)
        val candidates = listOf(normalizedDirect, vpnCandidate).filter { it.startsWith("https://") }.distinct()
        if (candidates.isEmpty()) error("附件地址无效")

        var lastError = "附件下载失败"
        for (candidate in candidates) {
            val conn = (java.net.URL(candidate).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", SchoolHttpClient.USER_AGENT)
                val host = Uri.parse(candidate).host.orEmpty().lowercase()
                if (host == "haust.edu.cn" || host.endsWith(".haust.edu.cn")) {
                    val cookie = runCatching { CookieManager.getInstance().getCookie(candidate) }.getOrNull().orEmpty()
                    if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                }
                val ref = if (refererUrl.isNotBlank()) {
                    if (host.contains("-s.haust.edu.cn")) NoticeParser.toWebVpnUrl(refererUrl) else refererUrl
                } else ""
                if (ref.isNotBlank()) setRequestProperty("Referer", ref)
            }
            try {
                if (conn.responseCode !in 200..299) {
                    lastError = "下载失败（HTTP ${conn.responseCode}）"
                    continue
                }
                val contentType = conn.contentType.orEmpty().substringBefore(';').trim().lowercase()
                if (contentType == "text/html" || contentType == "application/xhtml+xml") {
                    lastError = "需要登录校园 WebVPN 后再下载此附件"
                    continue
                }
                val safeName = displayName.trim()
                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                    .take(100)
                    .ifBlank { Uri.parse(candidate).lastPathSegment?.take(80).orEmpty().ifBlank { "通知附件_${System.currentTimeMillis()}" } }
                val ext = safeName.substringAfterLast('.', "").lowercase()
                val mime = contentType.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                    ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    ?: "application/octet-stream"

                val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/科小喵/通知附件")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("无法创建下载文件")
                    try {
                        resolver.openOutputStream(itemUri)?.use { out ->
                            conn.inputStream.use { input ->
                                val buf = ByteArray(16 * 1024)
                                var total = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    total += n
                                    if (total > 60L * 1024L * 1024L) error("附件体积超过 60 MB 限制")
                                    out.write(buf, 0, n)
                                }
                            }
                        } ?: error("无法写入下载文件")
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(itemUri, values, null, null)
                        itemUri
                    } catch (t: Throwable) {
                        runCatching { resolver.delete(itemUri, null, null) }
                        throw t
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = java.io.File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir,
                        "科小喵/通知附件",
                    ).apply { mkdirs() }
                    val file = java.io.File(dir, safeName)
                    java.io.FileOutputStream(file).use { out ->
                        conn.inputStream.use { input -> input.copyTo(out) }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
                return@runCatching Triple(savedUri, mime, safeName)
            } finally {
                conn.disconnect()
            }
        }
        error(lastError)
    }
}
