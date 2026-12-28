package cn.edu.haust.campusassistant.feature.chargers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LightIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidPill
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.data.ChargerAnnouncement
import cn.edu.haust.campusassistant.feature.profile.ContributorSupportHeaderPill
import cn.edu.haust.campusassistant.feature.profile.SponsorRecipient
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.chargers.ChargerSiteDetailResponse
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerSortMode
import cn.edu.haust.scraper.chargers.ChargerStationItem
import com.itos.coui.shape.CouiShape
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ChargerCampus(val label: String, val mapCampus: MapCampusId?) {
    KAIYUAN("开元校区", MapCampusId.KAIYUAN),
    XIYUAN("西苑校区", MapCampusId.XIYUAN),
    ALL("全校", null),
}

private val westCampusName = Regex("西苑|南院|北院")
private val eastCampusName = Regex("开元|嘉园|菁园|乾园|乾元|德园|公教|博园|致远|农医|小北门|工科[1-6一二三四五六]|文科[1-6一二三四五六]")
private val campusWhitespace = Regex("\\s+")

private fun ChargerSiteRow.campus(): MapCampusId {
    val station = Normalizer.normalize(rawName.ifBlank { name }, Normalizer.Form.NFKC)
        .replace(campusWhitespace, "")
    return when {
        westCampusName.containsMatchIn(station) -> MapCampusId.XIYUAN
        eastCampusName.containsMatchIn(station) -> MapCampusId.KAIYUAN
        lat?.let { it.isFinite() && it > 34.64 } == true -> MapCampusId.XIYUAN
        else -> MapCampusId.KAIYUAN
    }
}

@Composable
fun ChargersScreen(
    bottomPadding: Dp,
    onOpenMap: (MapCampusId) -> Unit,
    onLocateStation: (campus: MapCampusId, buildingName: String) -> Unit = { campus, _ -> onOpenMap(campus) },
    viewModel: ChargersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(lifecycle, viewModel) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.pollWatches()
            while (true) {
                delay(60_000L)
                viewModel.refresh(poll = true)
                viewModel.pollWatches()
            }
        }
    }
    LaunchedEffect(state.message, context, viewModel) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearMessage()
        }
    }

    ChargersPage(
        state = state,
        bottomPadding = bottomPadding,
        onRefresh = {
            viewModel.refresh(poll = false)
            scope.launch { viewModel.pollWatches() }
        },
        onToggleFavorite = viewModel::toggleFavorite,
        onToggleWatch = viewModel::toggleWatch,
        onOpenSite = viewModel::openSiteDetail,
        onCloseSite = viewModel::closeSiteDetail,
        onLocateStation = { row -> onLocateStation(row.campus(), row.name) },
        onOpenMap = onOpenMap,
    )
}

@Composable
fun ChargersContent(
    state: ChargersUiState,
    bottomPadding: Dp = 96.dp,
    initialFilter: String = "all",
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
    onToggleFavorite: (String) -> Unit = {},
    onOpenSite: (ChargerSiteRow) -> Unit = {},
    onCloseSite: () -> Unit = {},
    onLocateStation: (ChargerSiteRow) -> Unit = {},
    onOpenMap: () -> Unit = {},
) {
    ChargersPage(
        state = state,
        bottomPadding = bottomPadding,
        initialFilter = initialFilter,
        modifier = modifier,
        onRefresh = onRefresh,
        onToggleFavorite = onToggleFavorite,
        onToggleWatch = {},
        onOpenSite = onOpenSite,
        onCloseSite = onCloseSite,
        onLocateStation = onLocateStation,
        onOpenMap = { onOpenMap() },
    )
}

@Composable
private fun ChargersPage(
    state: ChargersUiState,
    bottomPadding: Dp,
    initialFilter: String = "all",
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleWatch: (ChargerSiteRow) -> Unit,
    onOpenSite: (ChargerSiteRow) -> Unit,
    onCloseSite: () -> Unit,
    onLocateStation: (ChargerSiteRow) -> Unit,
    onOpenMap: (MapCampusId) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("haust_charger_ui", Context.MODE_PRIVATE) }
    var campus by rememberSaveable {
        val saved = preferences.getString("campus", null)
        mutableStateOf(ChargerCampus.entries.firstOrNull { it.name == saved } ?: ChargerCampus.KAIYUAN)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var sortMode by rememberSaveable { mutableStateOf(ChargerSortMode.DISTANCE) }
    var navigationKey by rememberSaveable { mutableStateOf<String?>(null) }

    val snap = state.snapshot
    val campusRows = remember(snap.rows, campus) {
        val selectedCampus = campus.mapCampus
        if (selectedCampus == null) snap.rows else snap.rows.filter { it.campus() == selectedCampus }
    }
    val wholeSchool = campus == ChargerCampus.ALL
    val stationCount = if (wholeSchool) snap.totalStations else campusRows.size
    val deviceCount = if (wholeSchool) snap.totalDevices else campusRows.sumOf { it.deviceCount }
    val totalPorts = if (wholeSchool) snap.totalPorts else campusRows.sumOf { it.totalPorts }
    val freePorts = if (wholeSchool) snap.freePorts else campusRows.sumOf { it.freePorts }
    val chargingPorts = if (wholeSchool) snap.chargingPorts else campusRows.sumOf { it.chargingPorts }
    val favKeys = state.favorites
    val favFreeRows = remember(campusRows, favKeys) {
        campusRows.filter { it.key in favKeys && it.freePorts > 0 }
    }
    val favFreePorts = remember(favFreeRows) { favFreeRows.sumOf { it.freePorts } }

    val filteredRows = remember(campusRows, query, filter, sortMode, favKeys) {
        val kw = query.trim().lowercase()
        val matched = campusRows.filter { row ->
            when (filter) {
                "free" -> if (row.freePorts <= 0) return@filter false
                "fav" -> if (row.key !in favKeys) return@filter false
                "all" -> Unit
                else -> if (row.provider != filter) return@filter false
            }
            if (kw.isNotEmpty() && !("${row.name} ${row.rawName} ${row.providerName}".lowercase().contains(kw))) {
                return@filter false
            }
            true
        }
        val sorted = ChargerCore.sortRows(matched, sortMode)
        if (sortMode == ChargerSortMode.DISTANCE && filter == "all" && favKeys.isNotEmpty()) {
            val pinned = sorted.filter { it.key in favKeys }
            val others = sorted.filterNot { it.key in favKeys }
            pinned + others
        } else sorted
    }

    LiquidDetailScaffold(
        title = "充电桩",
        subtitle = if (snap.error != null && snap.rows.isEmpty()) "暂未取得站点数据"
            else "空闲 $freePorts / $totalPorts · ${filteredRows.size} 座站点",
        modifier = modifier.background(iris.ground),
        actions = {
            ContributorSupportHeaderPill(
                recipient = SponsorRecipient.QIANZE,
                onToast = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
            )
            LiquidCircleButton(
                onClick = { onOpenMap(campus.mapCampus ?: MapCampusId.KAIYUAN) },
                contentDescription = "在 3D 地图查看充电桩",
                size = 38.dp,
            ) {
                Icon(Icons.Outlined.Map, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.iris)
            }
            LiquidCircleButton(
                onClick = { if (!state.refreshing) onRefresh() },
                contentDescription = "刷新充电桩",
                size = 38.dp,
            ) {
                if (state.refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(17.dp),
                        color = iris.iris,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        Icons.Outlined.Refresh, null,
                        modifier = Modifier.align(Alignment.Center).size(18.dp),
                        tint = iris.ink,
                    )
                }
            }
        },
        headerExtra = {
            ChargerSearch(
                query = query,
                onQueryChange = { query = it },
                placeholder = if (campus == ChargerCampus.XIYUAN) "搜索楼栋，如 西苑3号楼 / 9号公寓"
                    else "搜索楼栋，如 乾园8 / 菁园",
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                end = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 10.dp,
                bottom = bottomPadding + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "service_announcement") {
                ChargerAnnouncementCarousel(
                    announcements = state.announcements,
                    onOpenLink = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure {
                            Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            item(key = "campus_filter") {
                LiquidSegmentedControl(
                    items = ChargerCampus.entries.map { it.label },
                    selectedIndex = campus.ordinal,
                    onSelect = { index ->
                        campus = ChargerCampus.entries[index]
                        preferences.edit().putString("campus", campus.name).apply()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.refreshing) {
                item(key = "loading_bar") {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = iris.iris,
                        trackColor = iris.chip,
                    )
                }
            }

            if (snap.error != null || snap.stale) {
                item(key = "cache_notice") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = iris.hueApricot.copy(alpha = 0.14f),
                        border = BorderStroke(0.8.dp, iris.hueApricot.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = when {
                                snap.localCache && snap.rows.isNotEmpty() -> "${snap.error ?: "刷新失败"}，当前显示本机离线缓存。"
                                snap.error != null -> snap.error
                                else -> "部分平台采集延迟，当前显示服务端上次同步数据。"
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                        )
                    }
                }
            }

            if (favFreeRows.isNotEmpty()) {
                item(key = "fav_free_banner") {
                    IrisCard(onClick = { filter = "fav" }, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(iris.hueTeal.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Bolt, null, tint = iris.hueTeal, modifier = Modifier.size(18.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("你收藏的站点现在有空闲", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                                val names = favFreeRows.take(2).joinToString("、") { it.name } +
                                    if (favFreeRows.size > 2) " 等 ${favFreeRows.size} 处" else ""
                                Text("$names · 共 $favFreePorts 个空闲口", style = MaterialTheme.typography.bodySmall, color = iris.grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = iris.faint, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            item(key = "kpi_grid") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard(stationCount.toString(), "充电站", iris.ink, Modifier.weight(1f))
                    KpiCard(totalPorts.toString(), "总接口", iris.ink, Modifier.weight(1f))
                    KpiCard(freePorts.toString(), "空闲中", chargerIdleInk(), Modifier.weight(1f))
                    KpiCard(chargingPorts.toString(), "充电中", iris.iris, Modifier.weight(1f))
                }
            }

            item(key = "telemetry") {
                val dotColor = when {
                    snap.error != null -> MaterialTheme.colorScheme.error
                    snap.stale -> iris.hueApricot
                    snap.rows.isEmpty() && snap.syncedAt.isNullOrBlank() -> iris.grey
                    else -> chargerIdleInk()
                }
                val label = when {
                    snap.localCache && snap.rows.isNotEmpty() -> "本地离线缓存"
                    snap.error != null -> "同步失败"
                    snap.stale -> "服务端缓存延迟"
                    snap.rows.isEmpty() && snap.syncedAt.isNullOrBlank() -> "等待站点同步"
                    else -> "电桩遥测在线"
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = iris.body)
                        if (!snap.localCache && snap.ageSec != null) {
                            Text("· ${snap.ageSec}s 前采集", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                        }
                    }
                    Text("$deviceCount 台设备", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                }
            }

            item(key = "filters_and_sort") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val options = listOf("fav" to "常用收藏", "all" to "全部", "free" to "仅空闲") +
                            ChargerCore.PROVIDER_ORDER.map { it to ChargerCore.providerLabel(it) }
                        options.forEach { (key, label) ->
                            val selected = filter == key
                            LiquidChip(
                                text = label,
                                selected = selected,
                                onClick = { filter = key },
                                accentColor = if (selected && dark) LightIrisPalette.iris else Color.Unspecified,
                                badge = if (key == "fav" && favKeys.isNotEmpty()) favKeys.size.toString() else null,
                            )
                        }
                    }

                    LiquidSegmentedControl(
                        items = ChargerSortMode.entries.map { "按${it.label}" },
                        selectedIndex = sortMode.ordinal,
                        onSelect = { sortMode = ChargerSortMode.entries[it] },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (filteredRows.isEmpty()) {
                item(key = "empty") {
                    IrisCard(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (filter == "fav") "暂无收藏充电站" else "暂无符合条件的充电站",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                            )
                            Text(
                                text = if (snap.rows.isEmpty()) "点击右上角刷新充电站数据。"
                                    else "可切换校区或运营商筛选，或清空关键词。",
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.grey,
                            )
                        }
                    }
                }
            } else {
                items(filteredRows, key = { it.key }) { row ->
                    StationCard(
                        row = row,
                        favorited = row.key in favKeys,
                        watched = row.key in state.watched,
                        watchBusyKey = state.watchBusyKey,
                        onClick = { onOpenSite(row) },
                        onToggleFavorite = { onToggleFavorite(row.key) },
                        onToggleWatch = { onToggleWatch(row) },
                        onNavigate = { navigationKey = row.key },
                        onShare = { shareStation(context, row, snap.localCache || snap.stale) },
                    )
                }
            }
        }
    }

    state.selectedSite?.takeIf { navigationKey == null }?.let { site ->
        SiteDetailDialog(
            row = site,
            detail = state.siteDetail,
            loading = state.siteDetailLoading,
            error = state.siteDetailError,
            favorited = site.key in favKeys,
            watched = site.key in state.watched,
            watchBusyKey = state.watchBusyKey,
            onToggleFavorite = { onToggleFavorite(site.key) },
            onToggleWatch = { onToggleWatch(site) },
            onNavigate = { navigationKey = site.key },
            onShare = { shareStation(context, site, snap.localCache || snap.stale) },
            onRetry = { onOpenSite(site) },
            onDismiss = onCloseSite,
        )
    }
    val navigationSite = state.selectedSite?.takeIf { it.key == navigationKey }
        ?: snap.rows.firstOrNull { it.key == navigationKey }
    if (navigationSite != null) {
        StationNavigation(
            row = navigationSite,
            onLocate = {
                navigationKey = null
                if (state.selectedSite != null) onCloseSite()
                onLocateStation(navigationSite)
            },
            onDismiss = { navigationKey = null },
        )
    }
}

@Composable
private fun KpiCard(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = color,
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = iris.grey)
        }
    }
}

@Composable
private fun ChargerSearch(query: String, onQueryChange: (String) -> Unit, placeholder: String) {
    val iris = IrisKeepsake.palette
    val focus = LocalFocusManager.current
    LiquidPill(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 13.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp), tint = iris.grey)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).semantics { contentDescription = "搜索充电楼栋" },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = iris.ink),
                singleLine = true,
                cursorBrush = SolidColor(iris.iris),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { input ->
                    Box {
                        if (query.isEmpty()) {
                            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = iris.grey,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        input()
                    }
                },
            )
            if (query.isNotEmpty()) {
                LiquidCircleButton(onClick = { onQueryChange("") }, size = 34.dp, contentDescription = "清空搜索") {
                    Icon(Icons.Outlined.Close, null, modifier = Modifier.align(Alignment.Center).size(16.dp), tint = iris.ink)
                }
            }
        }
    }
}

@Composable
private fun chargerIdleInk(): Color = if (LocalIsDarkTheme.current) Color(0xFF74DDB6) else Color(0xFF087652)

@Composable
private fun chargerBusyInk(): Color = if (LocalIsDarkTheme.current) Color(0xFFFFBB70) else Color(0xFF9B550B)

@Composable
private fun StationCard(
    row: ChargerSiteRow,
    favorited: Boolean,
    watched: Boolean,
    watchBusyKey: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatch: () -> Unit,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val idle = chargerIdleInk()
    val busy = chargerBusyInk()
    val providerTint = when (row.provider) {
        "zzsx" -> iris.hueIris
        "cdz" -> iris.hueBlue
        "leyaoyao" -> iris.hueTeal
        "isfdz" -> iris.hueApricot
        else -> iris.hueNeutral
    }
    val occupancy = ChargerCore.occupancyPercent(row.totalPorts, row.freePorts)
    val occupancyColor = when {
        row.totalPorts <= 0 -> iris.grey
        row.freePorts <= 0 -> MaterialTheme.colorScheme.error
        occupancy >= 90 -> busy
        else -> idle
    }
    val shape = CouiShape(20.dp, 2.5f)

    IrisCard(modifier = Modifier.fillMaxWidth(), shape = shape) {
        Column(Modifier.fillMaxWidth().clip(shape)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick)
                        .padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        row.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        SocketBadge(row.providerName, providerTint, ink = iris.body)
                        Icon(Icons.Outlined.LocationOn, null, tint = iris.grey, modifier = Modifier.size(13.dp))
                        Text(
                            ChargerCore.distanceLabel(row.distanceMeters),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.grey,
                        )
                    }
                }
                FavoriteStation(favorited, onToggleFavorite)
            }
            Column(
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SocketBadge("空闲 ${row.freePorts}", if (row.freePorts > 0) idle else iris.grey)
                    SocketBadge("充电中 ${row.chargingPorts}", busy)
                    Text(
                        "共 ${row.totalPorts} 口",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.fillMaxWidth().height(5.dp).background(iris.chip, CircleShape)) {
                    Box(Modifier.fillMaxWidth(occupancy / 100f).fillMaxHeight().background(occupancyColor, CircleShape))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = listOfNotNull(row.zoneLabel, "${row.deviceCount} 台设备").joinToString(" · "),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                    Text(
                        ChargerCore.occupancyHint(row),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = occupancyColor,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = iris.hairline, thickness = 0.6.dp)
            StationActions(
                watched = watched,
                busy = watchBusyKey != null,
                loading = watchBusyKey == row.key,
                onToggleWatch = onToggleWatch,
                onNavigate = onNavigate,
                onShare = onShare,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun SocketBadge(label: String, dot: Color, ink: Color = dot) {
    Row(
        modifier = Modifier.background(dot.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).background(dot, CircleShape))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = ink,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FavoriteStation(favorited: Boolean, onToggleFavorite: () -> Unit) {
    val iris = IrisKeepsake.palette
    LiquidCircleButton(
        onClick = onToggleFavorite,
        size = 36.dp,
        contentDescription = if (favorited) "取消收藏" else "收藏站点",
    ) {
        Icon(
            if (favorited) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            null,
            modifier = Modifier.align(Alignment.Center).size(17.dp),
            tint = if (favorited) iris.hueRose else iris.ink,
        )
    }
}

@Composable
private fun StationActions(
    watched: Boolean,
    busy: Boolean,
    loading: Boolean,
    onToggleWatch: () -> Unit,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val padding = PaddingValues(horizontal = 5.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LiquidButton(
            text = if (watched) "已订阅提醒" else "空闲提醒",
            onClick = onToggleWatch,
            modifier = Modifier.weight(1.1f),
            enabled = !busy,
            loading = loading,
            primary = watched,
            height = 40.dp,
            contentPadding = padding,
        )
        LiquidButton(
            text = "3D定位/导航",
            onClick = onNavigate,
            modifier = Modifier.weight(1.2f),
            primary = false,
            height = 40.dp,
            contentPadding = padding,
        )
        LiquidButton(
            text = "分享状态",
            onClick = onShare,
            modifier = Modifier.weight(0.9f),
            primary = false,
            height = 40.dp,
            contentPadding = padding,
        )
    }
}

@Composable
private fun SiteDetailDialog(
    row: ChargerSiteRow,
    detail: ChargerSiteDetailResponse?,
    loading: Boolean,
    error: String?,
    favorited: Boolean,
    watched: Boolean,
    watchBusyKey: String?,
    onToggleFavorite: () -> Unit,
    onToggleWatch: () -> Unit,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    var zone by rememberSaveable(row.key) { mutableStateOf("all") }
    val activeLive by ChargeLiveIslandController.activeTarget.collectAsStateWithLifecycle()
    LaunchedEffect(context) { ChargeLiveIslandController.loadTarget(context) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 16.dp),
            shape = CouiShape(24.dp, 2.5f),
            color = iris.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = iris.ink)
                        Text(
                            "${row.providerName} · 空闲 ${detail?.freePorts ?: row.freePorts} / ${detail?.totalPorts ?: row.totalPorts}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.grey,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FavoriteStation(favorited, onToggleFavorite)
                        LiquidCircleButton(onClick = onDismiss, size = 36.dp, contentDescription = "关闭") {
                            Icon(Icons.Outlined.Close, null, modifier = Modifier.align(Alignment.Center).size(17.dp), tint = iris.ink)
                        }
                    }
                }
                val totalCount = detail?.totalPorts ?: row.totalPorts
                val freeCount = detail?.freePorts ?: row.freePorts
                val chargingCount = detail?.chargingPorts ?: row.chargingPorts
                val faultCount = detail?.devices?.sumOf { d ->
                    d.connectors.orEmpty().count { it.status == "FAULT" || it.status == "OFFLINE" }
                } ?: (totalCount - freeCount - chargingCount).coerceAtLeast(0)
                val deviceCount = detail?.devices?.size?.takeIf { it > 0 } ?: row.deviceCount
                val updatedLabel = (detail?.generatedAt ?: detail?.devices?.firstOrNull { !it.syncedAt.isNullOrBlank() }?.syncedAt)
                    ?.replace('T', ' ')?.take(16)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SiteStatPill("空闲", "$freeCount", chargerIdleInk(), Modifier.weight(1f))
                    SiteStatPill("充电中", "$chargingCount", chargerBusyInk(), Modifier.weight(1f))
                    SiteStatPill("故障/离线", "$faultCount", if (faultCount > 0) MaterialTheme.colorScheme.error else iris.grey, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "共 $deviceCount 台设备 · $totalCount 个插座",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                    if (!updatedLabel.isNullOrBlank()) {
                        Text(
                            text = "更新 $updatedLabel",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.grey,
                        )
                    }
                }
                StationActions(
                    watched = watched,
                    busy = watchBusyKey != null,
                    loading = watchBusyKey == row.key,
                    onToggleWatch = onToggleWatch,
                    onNavigate = onNavigate,
                    onShare = onShare,
                )
                Surface(
                    shape = CouiShape(14.dp, 2.5f),
                    color = iris.ground,
                    border = BorderStroke(0.75.dp, iris.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("资费与使用须知", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = iris.ink)
                        Text(
                            "按电动车充电功率阶梯计费，扫码启动、充满自停；单口实时状态存在数秒延迟，请以现场指示灯为准。",
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.grey,
                        )
                    }
                }

                when {
                    loading -> {
                        Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = iris.iris, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    }
                    error != null -> {
                        Text("$error，当前显示列表统计。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        LiquidButton(text = "重试", onClick = onRetry, primary = false)
                    }
                    detail != null -> {
                        val zones = listOf("all", "north", "south")
                        val splitZones = detail.devices.any { it.zone == "north" } && detail.devices.any { it.zone == "south" }
                        if (splitZones) {
                            LiquidSegmentedControl(
                                items = listOf("全部设备", "北区", "南区"),
                                selectedIndex = zones.indexOf(zone),
                                onSelect = { zone = zones[it] },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (detail.devices.any { !it.connectors.isNullOrEmpty() }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SocketBadge("空闲", chargerIdleInk())
                                SocketBadge("充电中", chargerBusyInk())
                                SocketBadge("故障 / 离线", iris.grey)
                            }
                            Text(
                                text = "点击任意插口可开启/关闭顶部充电实况岛（支持超级岛与流体云）",
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                            )
                        }
                        activeLive?.let { live ->
                            Surface(
                                shape = CouiShape(14.dp, 2.5f),
                                color = iris.irisTint,
                                border = BorderStroke(0.75.dp, iris.iris.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "充电实况岛运行中 · ${live.displayName} ${live.connectorId}号口",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = iris.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "设备 ${live.stationId} · 每 5 分钟自动同步并盯口提醒",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = iris.grey,
                                        )
                                    }
                                    LiquidChip(
                                        text = "关闭",
                                        selected = false,
                                        onClick = {
                                            ChargeLiveIslandController.stop(context)
                                            Toast.makeText(context, "已关闭充电实况岛", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                        }
                        if (detail.devices.isEmpty()) {
                            Text("该站点未返回设备明细，请以现场指示灯为准。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                        }
                        detail.devices.filter {
                            !splitZones || zone == "all" || it.zone == zone || (zone == "north" && it.zone.isNullOrBlank())
                        }.forEach { device ->
                            DevicePortCard(
                                device = device,
                                activeLive = activeLive,
                                onToggleSocketLive = { connector ->
                                    val cid = connector.connectorId.trim()
                                    if (cid.isEmpty()) return@DevicePortCard
                                    val sameActive = activeLive != null &&
                                        activeLive?.stationId == device.stationId &&
                                        activeLive?.connectorId == cid
                                    if (sameActive) {
                                        ChargeLiveIslandController.stop(context)
                                        Toast.makeText(context, "已关闭 ${cid} 号口实况岛", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val nowMs = System.currentTimeMillis()
                                        val target = ChargeLiveIslandController.LiveTarget(
                                            provider = row.provider.ifBlank { device.provider },
                                            stationName = row.rawName.ifBlank { device.name },
                                            displayName = row.name,
                                            stationId = device.stationId,
                                            connectorId = cid,
                                            status = connector.status.uppercase(Locale.ROOT),
                                            baseElapsedMinutes = connector.elapsedMinutes?.toInt() ?: -1,
                                            anchorAtMs = nowMs,
                                            startedWatchAtMs = nowMs,
                                            powerW = connector.power?.toInt() ?: -1,
                                            lastSyncAtMs = nowMs,
                                        )
                                        val started = ChargeLiveIslandController.startOrUpdate(context, target)
                                        Toast.makeText(
                                            context,
                                            if (started) "已将 ${row.name} ${cid} 号口钉到充电实况岛"
                                            else "请先授予系统通知权限后重试",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationNavigation(row: ChargerSiteRow, onLocate: () -> Unit, onDismiss: () -> Unit) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val name = "${row.campus().fullName} ${row.name}"
    val target = Uri.encode(name)
    val point = remember(row.lat, row.lng) { stationNavigationPoint(row.lat, row.lng) }
    val amapApp = if (point != null) {
        "androidamap://route/plan/?sourceApplication=kexiaomiao&dlat=${point.latitude}&dlon=${point.longitude}&dname=$target&dev=1&t=2"
    } else {
        "androidamap://poi?sourceApplication=kexiaomiao&keywords=$target&dev=1"
    }
    val amapWeb = if (point != null) {
        "https://uri.amap.com/marker?position=${point.longitude},${point.latitude}&name=$target&src=kexiaomiao&callnative=1"
    } else {
        "https://uri.amap.com/search?keyword=$target&city=410300&callnative=1"
    }
    val baiduDestination = point?.let { Uri.encode("latlng:${it.latitude},${it.longitude}|name:$name") }
    val baiduApp = if (baiduDestination != null) {
        "baidumap://map/direction?destination=$baiduDestination&coord_type=wgs84&mode=walking&src=andr.haust.kexiaomiao"
    } else {
        "baidumap://map/place/search?query=$target&region=${Uri.encode("洛阳市")}&src=andr.haust.kexiaomiao"
    }
    val baiduWeb = if (baiduDestination != null) {
        "https://api.map.baidu.com/direction?destination=$baiduDestination&coord_type=wgs84&mode=walking&output=html&src=webapp.haust.kexiaomiao"
    } else {
        "https://map.baidu.com/search/$target/"
    }
    Dialog(onDismissRequest = onDismiss) {
        IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(24.dp, 2.5f)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("3D定位/导航", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(row.name, style = MaterialTheme.typography.bodySmall, color = iris.grey)
                    }
                    LiquidCircleButton(onClick = onDismiss, size = 36.dp, contentDescription = "关闭导航选项") {
                        Icon(Icons.Outlined.Close, null, modifier = Modifier.align(Alignment.Center).size(17.dp), tint = iris.ink)
                    }
                }
                LiquidButton(
                    text = "在 3D 地图定位",
                    onClick = onLocate,
                    leadingIcon = Icons.Outlined.Map,
                    modifier = Modifier.fillMaxWidth(),
                )
                LiquidButton(
                    text = if (point != null) "高德步行导航" else "在高德地图搜索",
                    onClick = { openStationMap(context, amapApp, amapWeb, onDismiss) },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                LiquidButton(
                    text = if (point != null) "百度步行导航" else "在百度地图搜索",
                    onClick = { openStationMap(context, baiduApp, baiduWeb, onDismiss) },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private data class StationNavigationPoint(val latitude: String, val longitude: String)

// Charger coordinates are GCJ-02. Use the v0.4.3 correction before opening a WGS-84 route.
private fun stationNavigationPoint(lat: Double?, lng: Double?): StationNavigationPoint? {
    if (lat == null || lng == null || !lat.isFinite() || !lng.isFinite()) return null
    if (abs(lat) > 90 || abs(lng) > 180 || (abs(lat) < 0.001 && abs(lng) < 0.001)) return null
    fun point(latitude: Double, longitude: Double) = StationNavigationPoint(
        String.format(Locale.US, "%.6f", latitude),
        String.format(Locale.US, "%.6f", longitude),
    )
    if (lng !in 72.004..137.8347 || lat !in 0.8293..55.8271) return point(lat, lng)

    val x = lng - 105.0
    val y = lat - 35.0
    val shared = (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
    val latitudeDelta = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x)) +
        shared + (20.0 * sin(y * PI) + 40.0 * sin(y * PI / 3.0)) * 2.0 / 3.0 +
        (160.0 * sin(y * PI / 12.0) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
    val longitudeDelta = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x)) +
        shared + (20.0 * sin(x * PI) + 40.0 * sin(x * PI / 3.0)) * 2.0 / 3.0 +
        (150.0 * sin(x * PI / 12.0) + 300.0 * sin(x * PI / 30.0)) * 2.0 / 3.0
    val radius = 6378245.0
    val eccentricity = 0.00669342162296594323
    val radians = lat / 180.0 * PI
    val latitudeSine = sin(radians)
    val magic = 1.0 - eccentricity * latitudeSine * latitudeSine
    val root = sqrt(magic)
    val correctedLatitude = lat - latitudeDelta * 180.0 / (radius * (1.0 - eccentricity) / (magic * root) * PI)
    val correctedLongitude = lng - longitudeDelta * 180.0 / (radius / root * cos(radians) * PI)
    return point(correctedLatitude, correctedLongitude)
}

private fun openStationMap(context: Context, appUrl: String, webUrl: String, onOpened: () -> Unit) {
    fun tryOpen(url: String): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (tryOpen(appUrl) || tryOpen(webUrl)) {
        onOpened()
    } else {
        Toast.makeText(context, "无法打开地图，请搜索楼栋名", Toast.LENGTH_SHORT).show()
    }
}

private fun shareStation(context: Context, row: ChargerSiteRow, cached: Boolean) {
    val summary = buildString {
        append("${row.campus().fullName} · ${row.name}（${row.providerName}）")
        append("\n空闲 ${row.freePorts} / ${row.totalPorts} 口 · 充电中 ${row.chargingPorts} 口")
        if (cached) append("\n数据来自缓存，请以现场为准。")
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, summary)
    }
    val chooser = Intent.createChooser(send, "分享状态").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }.onFailure {
        Toast.makeText(context, "无法打开分享面板", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DevicePortCard(
    device: ChargerStationItem,
    activeLive: ChargeLiveIslandController.LiveTarget? = null,
    onToggleSocketLive: (cn.edu.haust.scraper.chargers.ChargerConnector) -> Unit = {},
) {
    val iris = IrisKeepsake.palette
    val idle = chargerIdleInk()
    val busy = chargerBusyInk()
    val fault = MaterialTheme.colorScheme.error
    val connectors = device.connectors.orEmpty()
    val free = device.freePorts ?: connectors.count { it.status == "AVAILABLE" }
    val total = device.totalPorts ?: connectors.size
    val rec = connectors.firstOrNull { it.status == "AVAILABLE" }?.connectorId

    Surface(
        shape = CouiShape(16.dp, 2.5f),
        color = iris.ground,
        border = BorderStroke(0.8.dp, iris.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("设备 ${device.stationId}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                SocketBadge(
                    label = if (total > 0) "空闲 $free/$total" else "暂无端口",
                    dot = if (free > 0) idle else if (total > 0) busy else iris.grey,
                )
            }
            if (connectors.isEmpty()) {
                Text("该设备未返回单口明细，请以现场指示灯为准。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
            } else {
                val perRow = if (connectors.size <= 10) connectors.size.coerceAtLeast(1) else 10
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    connectors.chunked(perRow).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            rowItems.forEach { c ->
                                val isFree = c.status == "AVAILABLE"
                                val isCharging = c.status == "CHARGING"
                                val isPinned = activeLive?.stationId == device.stationId &&
                                    activeLive.connectorId == c.connectorId.trim()
                                val barColor = when (c.status) {
                                    "AVAILABLE" -> idle
                                    "CHARGING" -> busy
                                    "FAULT" -> fault
                                    else -> iris.faint
                                }
                                val fillRatio = if (isCharging) (ChargerCore.capProgress(c.elapsedMinutes) / 100f).coerceAtLeast(0.15f) else 1f
                                val status = when (c.status) {
                                    "AVAILABLE" -> "空闲"
                                    "CHARGING" -> "充电中"
                                    "FAULT" -> "故障"
                                    "OFFLINE" -> "离线"
                                    else -> "状态未知"
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button) { onToggleSocketLive(c) }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = "${c.connectorId} 号口，$status${if (isPinned) "，已钉到实况岛" else ""}"
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isPinned) iris.iris.copy(alpha = 0.20f) else iris.chip),
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(fillRatio)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(barColor.copy(alpha = if (isFree) 0.92f else 0.78f)),
                                        )
                                    }
                                    Text(
                                        text = if (isPinned) "●${c.connectorId}" else c.connectorId.ifBlank { "—" },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = if (isFree || isPinned) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            isPinned -> iris.iris
                                            isFree -> idle
                                            else -> iris.grey
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                            repeat(perRow - rowItems.size) {
                                Box(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (!rec.isNullOrBlank()) {
                Text("推荐 $rec 号口", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold, color = idle)
            }
        }
    }
}

@Composable
private fun SiteStatPill(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    Surface(
        modifier = modifier,
        shape = CouiShape(14.dp, 2.5f),
        color = iris.ground,
        border = BorderStroke(0.75.dp, iris.hairline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = iris.grey,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChargerAnnouncementCarousel(
    announcements: List<ChargerAnnouncement>,
    onOpenLink: (String) -> Unit,
) {
    val iris = IrisKeepsake.palette
    var detailItem by remember { mutableStateOf<ChargerAnnouncement?>(null) }
    val items = remember(announcements) {
        if (announcements.isNotEmpty()) announcements
        else listOf(ChargerAnnouncement(label = "服务公告", title = "空闲状态由各运营商同步，实际使用以现场为准。"))
    }
    val pagerState = rememberPagerState(pageCount = { items.size })

    LaunchedEffect(items.size) {
        if (items.size <= 1) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            val next = (pagerState.currentPage + 1) % items.size
            pagerState.animateScrollToPage(next)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { index ->
            val item = items[index]
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (item.linkUrl.isNotBlank() && announcements.isNotEmpty()) onOpenLink(item.linkUrl)
                        else if (announcements.isNotEmpty()) detailItem = item
                    },
                shape = CouiShape(16.dp, 2.5f),
                color = iris.card,
                border = BorderStroke(Dp.Hairline, iris.outline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Notifications, contentDescription = null, tint = iris.iris, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.label.ifBlank { "服务公告" }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = iris.ink)
                        Text(
                            text = item.title.ifBlank { "点击查看公告详情" },
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (announcements.isNotEmpty()) {
                        Text(
                            text = if (item.linkUrl.isNotBlank()) "打开 ›" else "全文 ›",
                            style = MaterialTheme.typography.labelSmall,
                            color = iris.iris,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        if (items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(items.size) { idx ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(width = if (active) 14.dp else 5.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(if (active) iris.iris else iris.hairline),
                    )
                }
            }
        }
    }

    detailItem?.let { current ->
        Dialog(onDismissRequest = { detailItem = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).widthIn(max = 420.dp),
                shape = CouiShape(24.dp, 2.5f),
                color = iris.card,
                border = BorderStroke(0.75.dp, iris.hairline),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(current.label.ifBlank { "充电服务公告" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = iris.ink)
                    Text(current.title, style = MaterialTheme.typography.bodyMedium, color = iris.body)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (current.linkUrl.isNotBlank()) {
                            LiquidButton(
                                text = "打开链接",
                                onClick = {
                                    detailItem = null
                                    onOpenLink(current.linkUrl)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        LiquidButton(
                            text = "知道了",
                            onClick = { detailItem = null },
                            primary = current.linkUrl.isBlank(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
