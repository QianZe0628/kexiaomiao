package cn.edu.haust.campusassistant.feature.home

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.database.AppSettings
import cn.edu.haust.campusassistant.core.database.ElectricityBalanceCache
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.fitness.FitnessRecords
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.readLegacyCampusCardBalance
import cn.edu.haust.campusassistant.feature.schedule.cleanCourseName
import cn.edu.haust.campusassistant.feature.schedule.SchoolLocalStorage
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import com.itos.coui.shape.CouiShape
import org.json.JSONArray
import java.time.LocalDate
import java.util.Locale

internal data class HomePowerSummary(
    val headline: String,
    val detail: String,
    val isLow: Boolean = false,
)

internal data class HomeCardSummary(
    val headline: String,
    val detail: String,
)

internal data class HomeSchoolSnapshot(
    val aircon: HomePowerSummary,
    val dorm: HomePowerSummary,
    val card: HomeCardSummary,
    val fitness: String?,
) {
    fun power(tab: HomePowerTab): HomePowerSummary = when (tab) {
        HomePowerTab.AIRCON -> aircon
        HomePowerTab.DORM -> dorm
    }
}

internal data class HomeParcelsSummary(
    val count: Int,
    val stations: String,
)

internal val homeFoodChoices: List<Pair<String, String>> = listOf(
    "嘉园一楼 · 麻辣香锅" to "开元校区 · 嘉园餐厅",
    "嘉园二楼 · 铁板炒饭" to "开元校区 · 嘉园餐厅",
    "菁园一楼 · 牛肉拉面" to "开元校区 · 菁园餐厅",
    "菁园二楼 · 脆皮鸡拌饭" to "开元校区 · 菁园餐厅",
    "乾园一楼 · 刀削面" to "开元校区 · 乾园餐厅",
    "西苑一楼 · 瓦罐煨汤" to "西苑校区 · 一食堂",
    "西苑二楼 · 黄焖鸡米饭" to "西苑校区 · 二食堂",
    "校外小吃街 · 烤冷面" to "周边美食 · 人气宵夜",
)

@Composable
internal fun rememberHomeSchoolData(
    username: String,
    enabled: Boolean,
    loadCard: Boolean,
): HomeSchoolSnapshot {
    val context = LocalContext.current
    val store = remember(context, enabled) { if (enabled) SchoolLocalStorage.from(context) else null }
    val settings = store?.settings?.collectAsState(initial = AppSettings())?.value
        ?.takeIf { username.isNotBlank() && it.activeUsername == username }
    val owner = store?.owner?.collectAsState()?.value?.takeIf { it.username == username }

    val fitness = key(store, owner) {
        val records = remember(store, owner) { FitnessRecords.observe(store, owner) }
        records?.collectAsState(initial = null)?.value?.records?.firstOrNull()?.total
            ?.toDoubleOrNull()?.takeIf(Double::isFinite)?.let { "体测最新 ${formatHomeAmount(it)} 分" }
    }
    val cardBalance = key(owner, loadCard) {
        produceState<Double?>(null, context, owner, loadCard) {
            if (loadCard && owner != null) {
                value = readLegacyCampusCardBalance(context, owner.username)
            }
        }.value
    }

    return HomeSchoolSnapshot(
        aircon = powerSummary(username, HomePowerTab.AIRCON, settings?.airconRoomJson, settings?.airconBalance),
        dorm = powerSummary(username, HomePowerTab.DORM, settings?.dormRoomJson, settings?.dormBalance),
        card = when {
            username.isBlank() -> HomeCardSummary("登录查看余额", "登录教务后查看")
            cardBalance != null -> HomeCardSummary("余额 ${String.format(Locale.SIMPLIFIED_CHINESE, "%.2f", cardBalance)} 元", "旧版校园卡缓存")
            else -> HomeCardSummary("余额未同步", "暂无本地校园卡读数")
        },
        fitness = fitness,
    )
}

private fun powerSummary(
    username: String,
    tab: HomePowerTab,
    roomJson: String?,
    balance: ElectricityBalanceCache?,
): HomePowerSummary {
    val label = if (tab == HomePowerTab.AIRCON) "空调电费" else "照明电费"
    val yuan = balance?.yuan
    val kwh = balance?.kwh
    val headline = when {
        yuan != null -> "$label ${formatHomeAmount(yuan)} 元"
        kwh != null -> "${label}余量 ${formatHomeAmount(kwh)} kWh"
        username.isBlank() -> "登录后查询"
        roomJson == null -> "待读取 $label"
        roomJson.isBlank() -> "尚未绑定宿舍"
        else -> "${label}未同步"
    }
    val detail = when {
        yuan != null && kwh != null -> "上次读数 · 余 ${formatHomeAmount(kwh)} kWh"
        yuan != null || kwh != null -> "上次读数"
        username.isBlank() -> label
        else -> "点击查看与绑定"
    }
    return HomePowerSummary(headline, detail, isLow = kwh != null && kwh <= 30.0)
}

private fun formatHomeAmount(value: Double): String = String.format(Locale.SIMPLIFIED_CHINESE, "%.1f", value)

@Composable
internal fun homeParcels(): HomeParcelsSummary {
    val context = LocalContext.current
    return remember {
        runCatching {
            val prefs = context.getSharedPreferences("haust_native_parcels_v1", Context.MODE_PRIVATE)
            val arr = JSONArray(prefs.getString("items", "[]"))
            var pending = 0
            val stations = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                if (!row.optBoolean("picked", false)) {
                    pending++
                    val st = row.optString("station").trim()
                    if (st.isNotBlank()) stations.add(st)
                }
            }
            HomeParcelsSummary(
                count = pending,
                stations = stations.take(2).joinToString(" · "),
            )
        }.getOrDefault(HomeParcelsSummary(0, ""))
    }
}

internal data class HomeNoticePreview(
    val title: String,
    val sourceName: String,
    val date: String,
)

@Composable
internal fun homeRecentNotices(): List<HomeNoticePreview> {
    val context = LocalContext.current
    return remember {
        runCatching {
            val prefs = context.getSharedPreferences(
                cn.edu.haust.campusassistant.core.push.PushContract.PREFS_NAME,
                Context.MODE_PRIVATE,
            )
            val arr = JSONArray(prefs.getString("notice_digest_fallback_json", "[]") ?: "[]")
            buildList {
                for (i in 0 until minOf(arr.length(), 3)) {
                    val row = arr.optJSONObject(i) ?: continue
                    val title = row.optString("title").trim()
                    if (title.isNotEmpty()) {
                        add(
                            HomeNoticePreview(
                                title = title,
                                sourceName = row.optString("sourceName").trim().ifBlank { "校园通知" },
                                date = row.optString("date").trim(),
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}

@Composable
internal fun HomeDropletSwitcher(
    selectedPage: Int,
    onSelect: (Int) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val labels = listOf("常用", "工具")
    Surface(
        shape = CircleShape,
        color = if (dark) iris.chip.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.055f),
        border = BorderStroke(0.5.dp, iris.hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { idx, label ->
                val active = idx == selectedPage
                val pillWidth by animateDpAsState(
                    targetValue = if (active) 70.dp else 56.dp,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                    label = "dropletWidth",
                )
                val bg by animateColorAsState(
                    targetValue = if (active) iris.card else Color.Transparent,
                    label = "dropletBg",
                )
                Box(
                    modifier = Modifier
                        .width(pillWidth)
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .then(
                            if (active) Modifier.border(0.5.dp, iris.hairline, CircleShape) else Modifier,
                        )
                        .clickable { onSelect(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) iris.ink else iris.grey,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeNoticesPreviewCard(
    notices: List<HomeNoticePreview>,
    onOpenNotices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HomeToolBadge(HomeModule.NOTICES, 32.dp)
                    Text("校园通知", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                    Surface(
                        shape = CircleShape,
                        color = if (notices.isNotEmpty()) iris.irisTint else iris.chip,
                    ) {
                        Text(
                            text = if (notices.isNotEmpty()) "${notices.size} 条最新" else "查看公告",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (notices.isNotEmpty()) iris.iris else iris.grey,
                        )
                    }
                }
                Text("全部 ›", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = iris.iris)
            }
            if (notices.isEmpty()) {
                Text(
                    "点击查看教务处、全校与已订阅学院最新公告",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.grey,
                )
            } else {
                notices.forEachIndexed { idx, n ->
                    if (idx > 0) HorizontalDivider(color = iris.hairline, thickness = 0.6.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenNotices)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(iris.iris))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = n.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOf(n.sourceName, n.date).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                                maxLines = 1,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = iris.faint, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeBentoTileCard(
    module: HomeModule,
    entry: HomeCardData,
    modifier: Modifier = Modifier,
    chargerRatio: Float? = null,
    quickBuildings: List<String> = emptyList(),
    onQuickBuilding: ((String) -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    IrisCard(modifier = modifier.heightIn(min = 152.dp), shape = CouiShape(20.dp, 2.5f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeToolBadge(module, 36.dp)
                when {
                    actionLabel != null && onAction != null -> {
                        LiquidChip(text = actionLabel, selected = false, onClick = onAction)
                    }
                    entry.accessory.isNotBlank() -> {
                        val badgeTint = if (dark) lerp(module.color, Color.White, 0.22f) else module.color
                        Surface(shape = CircleShape, color = module.color.copy(alpha = if (dark) 0.18f else 0.11f)) {
                            Text(
                                text = entry.accessory,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeTint,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Text(
                text = module.title,
                style = MaterialTheme.typography.labelMedium,
                color = iris.grey,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Text(
                text = entry.primary,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                    letterSpacing = (-0.2).sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = iris.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (chargerRatio != null) {
                LinearProgressIndicator(
                    progress = { chargerRatio.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = iris.hueTeal,
                    trackColor = iris.chip,
                )
            }
            if (quickBuildings.isNotEmpty() && onQuickBuilding != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    quickBuildings.forEach { b ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = iris.chip,
                            modifier = Modifier.clickable { onQuickBuilding(b) },
                        ) {
                            Text(
                                text = b,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = iris.ink,
                            )
                        }
                    }
                }
            } else if (module == HomeModule.MENTORS) {
                Surface(
                    shape = CircleShape,
                    color = iris.chip,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Outlined.Search, null, tint = iris.grey, modifier = Modifier.size(13.dp))
                        Text("搜姓名 / 方向", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                    }
                }
            } else if (entry.secondary.isNotBlank()) {
                Text(
                    text = entry.secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = iris.grey,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Apple Maps / iOS 26 soft-tinted squircle icon medallion:
 * subtle translucent category tint + hairline rim + crisp saturated vector glyph.
 */
@Composable
internal fun HomeToolBadge(
    module: HomeModule,
    size: Dp = 44.dp,
) {
    val dark = LocalIsDarkTheme.current
    val shape = CouiShape(size * 0.34f, 2.5f)
    val iconTint = if (dark) lerp(module.color, Color.White, 0.24f) else module.color
    val bgModifier = if (dark) {
        Modifier.background(
            Brush.linearGradient(
                listOf(
                    module.color.copy(alpha = 0.24f),
                    module.color.copy(alpha = 0.13f),
                ),
            ),
        )
    } else {
        Modifier.background(module.color.copy(alpha = 0.12f))
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .then(bgModifier)
            .border(
                width = 0.5.dp,
                color = module.color.copy(alpha = if (dark) 0.26f else 0.16f),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = module.icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.50f),
        )
    }
}

@Composable
internal fun HomeToolTile(
    module: HomeModule,
    entry: HomeCardData,
    modifier: Modifier = Modifier,
    onLongClick: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val view = LocalView.current
    IrisCard(
        modifier = modifier.height(114.dp),
        shape = CouiShape(20.dp, 2.5f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(
                    role = Role.Button,
                    onClick = entry.onOpen,
                    onLongClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onLongClick()
                    },
                    onLongClickLabel = "自定义常用",
                )
                .padding(vertical = 11.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
        ) {
            HomeToolBadge(module, 42.dp)
            Text(
                text = module.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = iris.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (entry.accessory.isNotBlank()) {
                Text(
                    text = entry.accessory,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = iris.grey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun HomeInfoCard(
    module: HomeModule,
    entry: HomeCardData,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HomeToolBadge(module, 44.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = module.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = iris.grey,
                        fontWeight = FontWeight.Medium,
                    )
                    if (entry.accessory.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(module.color.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = entry.accessory,
                                style = MaterialTheme.typography.labelSmall,
                                color = module.color,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Text(
                    text = entry.primary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.secondary.isNotBlank()) {
                    Text(
                        text = entry.secondary,
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.grey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (actionLabel != null && onAction != null) {
                LiquidButton(
                    text = actionLabel,
                    onClick = onAction,
                    primary = false,
                    height = 36.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                )
            } else {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = iris.faint, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun HomePowerCard(
    tab: HomePowerTab,
    summary: HomePowerSummary,
    onTabChange: (HomePowerTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val accent = if (summary.isLow) iris.hueRose else Color(0xFF10967D)
    val accentText = if (dark) lerp(accent, Color.White, 0.24f) else accent
    var swipeAccum by remember(tab) { mutableFloatStateOf(0f) }

    IrisCard(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(tab) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount },
                    onDragEnd = {
                        if (swipeAccum <= -48f && tab == HomePowerTab.AIRCON) {
                            onTabChange(HomePowerTab.DORM)
                        } else if (swipeAccum >= 48f && tab == HomePowerTab.DORM) {
                            onTabChange(HomePowerTab.AIRCON)
                        }
                        swipeAccum = 0f
                    },
                )
            },
        shape = CouiShape(22.dp, 2.5f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val iconShape = CouiShape(12.dp, 2.5f)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(iconShape)
                            .background(accent.copy(alpha = if (dark) 0.20f else 0.12f))
                            .border(0.5.dp, accent.copy(alpha = if (dark) 0.28f else 0.18f), iconShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = HomeModule.POWER.icon,
                            contentDescription = null,
                            tint = accentText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "宿舍电费",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = iris.ink,
                        )
                        if (summary.isLow) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(iris.hueRose.copy(alpha = if (dark) 0.20f else 0.12f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "余量偏低",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (dark) lerp(iris.hueRose, Color.White, 0.22f) else iris.hueRose,
                                )
                            }
                        }
                    }
                }

                // Crisp iOS 26 segmented "空调 / 照明" pill
                Surface(
                    shape = CircleShape,
                    color = if (dark) iris.chip else Color.Black.copy(alpha = 0.05f),
                    border = BorderStroke(0.5.dp, iris.hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(2.5.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HomePowerTab.entries.forEach { item ->
                            val selected = item == tab
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) iris.card else Color.Transparent,
                                label = "powerTabBg",
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .then(
                                        if (selected) Modifier.border(0.5.dp, iris.hairline, CircleShape) else Modifier,
                                    )
                                    .clickable(role = Role.Tab) { onTabChange(item) }
                                    .padding(horizontal = 11.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (item == HomePowerTab.AIRCON) "空调" else "照明",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) accentText else iris.grey,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = summary.headline,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = "tnum",
                    letterSpacing = (-0.4).sp,
                ),
                fontWeight = FontWeight.Bold,
                color = if (summary.isLow) accentText else iris.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = summary.detail,
                    color = iris.grey,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    HomePowerTab.entries.forEach { item ->
                        val active = item == tab
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 14.dp else 5.dp,
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                            label = "powerDotW",
                        )
                        Box(
                            modifier = Modifier
                                .size(width = dotWidth, height = 5.dp)
                                .clip(CircleShape)
                                .background(if (active) accentText else iris.faint.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeScheduleCard(
    todayClasses: List<CourseItem>,
    today: LocalDate,
    week: Int?,
    data: CampusSnapshot,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeToolBadge(HomeModule.SCHEDULE, 32.dp)
                    Text("今日课表", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                }
                Text(
                    text = week?.let { "第 $it 周 · ${todayClasses.size} 节" } ?: "${todayClasses.size} 节",
                    style = MaterialTheme.typography.labelMedium,
                    color = iris.grey,
                )
            }
            if (todayClasses.isEmpty()) {
                Text(
                    text = if (data.username.isBlank()) "登录教务后自动展示今日课程" else "今天没有安排课程，好好休息～",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.grey,
                )
            } else {
                todayClasses.take(3).forEach { course ->
                    val time = PeriodSchedule.timesFor(course.startPeriod, today)?.first?.toString()?.take(5).orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(iris.courseColorFor(course.name)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cleanCourseName(course.name),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    "第${course.startPeriod}-${course.endPeriod}节",
                                    time.takeIf(String::isNotBlank),
                                    course.room.takeIf(String::isNotBlank),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (todayClasses.size > 3) {
                    Text("还有 ${todayClasses.size - 3} 门课程，点击查看全部", style = MaterialTheme.typography.labelSmall, color = iris.iris)
                }
            }
        }
    }
}

@Composable
internal fun HomeCampusCardDialog(
    summary: HomeCardSummary,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { HomeToolBadge(HomeModule.CARD, 46.dp) },
        title = { Text("校园卡", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(summary.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = iris.ink)
                Text(summary.detail, style = MaterialTheme.typography.bodySmall, color = iris.grey, lineHeight = 20.sp)
            }
        },
        confirmButton = { LiquidButton(text = "知道了", onClick = onDismiss) },
    )
}
