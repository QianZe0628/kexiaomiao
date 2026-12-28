package cn.edu.haust.campusassistant.feature.chargers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.scraper.chargers.ChargerConnector
import cn.edu.haust.scraper.chargers.ChargerSiteContentItem
import cn.edu.haust.scraper.chargers.ChargerSiteDetailResponse
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationItem
import com.itos.coui.shape.CouiShape

@Composable
internal fun ChargerSiteDetailScreen(
    row: ChargerSiteRow,
    detail: ChargerSiteDetailResponse?,
    loading: Boolean,
    error: String?,
    favorited: Boolean,
    watched: Boolean,
    watchBusy: Boolean,
    watchLoading: Boolean,
    siteNoticeText: String? = null,
    siteContent: ChargerSiteContentItem? = null,
    bottomPadding: Dp = 16.dp,
    onToggleFavorite: () -> Unit,
    onToggleWatch: () -> Unit,
    onLocateMap: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onOpenPort: (ChargerStationItem, ChargerConnector) -> Unit,
    onJumpMiniProgram: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    var zone by rememberSaveable(row.key) { mutableStateOf("all") }
    val activeLive by ChargeLiveIslandController.activeTarget.collectAsStateWithLifecycle()
    LaunchedEffect(context) { ChargeLiveIslandController.loadTarget(context) }

    BackHandler(onBack = onBack)

    val totalCount = detail?.totalPorts ?: row.totalPorts
    val freeCount = detail?.freePorts ?: row.freePorts
    val chargingCount = detail?.chargingPorts ?: row.chargingPorts
    val faultCount = detail?.devices?.sumOf { d ->
        d.connectors.orEmpty().count { it.status == "FAULT" || it.status == "OFFLINE" }
    } ?: (totalCount - freeCount - chargingCount).coerceAtLeast(0)
    val deviceCount = detail?.devices?.size?.takeIf { it > 0 } ?: row.deviceCount
    val updatedLabel = (detail?.generatedAt ?: detail?.devices?.firstOrNull { !it.syncedAt.isNullOrBlank() }?.syncedAt)
        ?.replace('T', ' ')?.take(16)
    val jumpAppId = remember(detail, row) {
        detail?.devices?.firstNotNullOfOrNull { it.jump?.appId?.takeIf(String::isNotBlank) }
            ?: row.jump?.appId?.takeIf(String::isNotBlank)
    }
    val deviceIds = remember(detail, row) {
        val ids = detail?.devices?.map { it.stationId }?.filter(String::isNotBlank).orEmpty()
        ids.ifEmpty { row.stationIds }
    }
    val navTarget = "${row.campus().fullName} ${row.name}"
    val navPoint = remember(row.lat, row.lng) { stationNavigationPoint(row.lat, row.lng) }

    val zones = listOf("all", "north", "south")
    val splitZones = remember(detail) {
        detail != null &&
            detail.devices.any { it.zone == "north" } &&
            detail.devices.any { it.zone == "south" }
    }
    val visibleDevices = remember(detail, splitZones, zone) {
        detail?.devices.orEmpty().filter {
            !splitZones || zone == "all" || it.zone == zone || (zone == "north" && it.zone.isNullOrBlank())
        }
    }

    Box(Modifier.fillMaxSize().background(iris.ground)) {
        LiquidDetailScaffold(
            title = row.name,
            subtitle = "${row.providerName} · 空闲 $freeCount / $totalCount",
            onBack = onBack,
            actions = {
                FavoriteStation(favorited, onToggleFavorite)
                LiquidCircleButton(
                    onClick = onRetry,
                    contentDescription = "刷新站点",
                    size = 36.dp,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = iris.ink,
                        modifier = Modifier.align(Alignment.Center).size(17.dp),
                    )
                }
            },
        ) { insets ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = IrisDimens.SidePadding,
                    end = IrisDimens.SidePadding,
                    top = insets.calculateTopPadding() + 10.dp,
                    bottom = bottomPadding + (if (jumpAppId != null) 78.dp else 20.dp),
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "site_summary") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SiteStatPill("空闲", "$freeCount", chargerIdleInk(), Modifier.weight(1f))
                                SiteStatPill("充电中", "$chargingCount", chargerBusyInk(), Modifier.weight(1f))
                                SiteStatPill(
                                    "故障/离线",
                                    "$faultCount",
                                    if (faultCount > 0) MaterialTheme.colorScheme.error else iris.grey,
                                    Modifier.weight(1f),
                                )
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
                        }
                    }
                }

                item(key = "site_actions_chips") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SiteActionChip(
                            icon = if (favorited) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                            label = if (favorited) "已收藏" else "收藏楼栋",
                            accent = if (favorited) iris.hueRose else iris.ink,
                            onClick = onToggleFavorite,
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.Notifications,
                            label = when {
                                watchLoading -> "同步中…"
                                watched -> "已订阅提醒"
                                else -> "空了提醒我一次"
                            },
                            accent = if (watched) iris.iris else iris.ink,
                            enabled = !watchBusy,
                            onClick = onToggleWatch,
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.ContentCopy,
                            label = "复制楼栋与设备号",
                            onClick = {
                                val text = buildString {
                                    append("${row.campus().fullName} ${row.name}")
                                    if (deviceIds.isNotEmpty()) append("\n设备号：${deviceIds.joinToString("、")}")
                                }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("充电站信息", text))
                                Toast.makeText(context, "已复制楼栋与设备号", Toast.LENGTH_SHORT).show()
                            },
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.Map,
                            label = "高德步行导航",
                            onClick = {
                                val encoded = Uri.encode(navTarget)
                                val app = if (navPoint != null) {
                                    "androidamap://route/plan/?sourceApplication=kexiaomiao&dlat=${navPoint.latitude}&dlon=${navPoint.longitude}&dname=$encoded&dev=1&t=2"
                                } else {
                                    "androidamap://poi?sourceApplication=kexiaomiao&keywords=$encoded&dev=1"
                                }
                                val web = if (navPoint != null) {
                                    "https://uri.amap.com/marker?position=${navPoint.longitude},${navPoint.latitude}&name=$encoded&src=kexiaomiao&callnative=1"
                                } else {
                                    "https://uri.amap.com/search?keyword=$encoded&city=410300&callnative=1"
                                }
                                openStationMap(context, app, web) {}
                            },
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.Map,
                            label = "百度步行导航",
                            onClick = {
                                val encoded = Uri.encode(navTarget)
                                val dest = navPoint?.let { Uri.encode("latlng:${it.latitude},${it.longitude}|name:$navTarget") }
                                val app = if (dest != null) {
                                    "baidumap://map/direction?destination=$dest&coord_type=wgs84&mode=walking&src=andr.haust.kexiaomiao"
                                } else {
                                    "baidumap://map/place/search?query=$encoded&region=${Uri.encode("洛阳市")}&src=andr.haust.kexiaomiao"
                                }
                                val web = if (dest != null) {
                                    "https://api.map.baidu.com/direction?destination=$dest&coord_type=wgs84&mode=walking&output=html&src=webapp.haust.kexiaomiao"
                                } else {
                                    "https://map.baidu.com/search/$encoded/"
                                }
                                openStationMap(context, app, web) {}
                            },
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.Map,
                            label = "在 3D 地图定位",
                            onClick = onLocateMap,
                        )
                        SiteActionChip(
                            icon = Icons.Outlined.Share,
                            label = "分享状态",
                            onClick = onShare,
                        )
                    }
                }

                item(key = "site_notice") {
                    Surface(
                        shape = CouiShape(14.dp, 2.5f),
                        color = iris.card,
                        border = BorderStroke(0.75.dp, iris.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = siteContent?.noticeTitle?.takeIf(String::isNotBlank) ?: "资费与使用须知",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                            if (siteContent != null && siteContent.rate.isNotBlank()) {
                                Text(
                                    text = siteContent.rate,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.iris,
                                )
                            }
                            siteContent?.rateDetails?.forEach { line ->
                                if (line.isNotBlank()) {
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = iris.slate,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                            val noticeLines = siteContent?.noticeLines?.filter(String::isNotBlank).orEmpty()
                            if (noticeLines.isNotEmpty()) {
                                noticeLines.forEach { line ->
                                    Text(
                                        text = "• $line",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = iris.grey,
                                        lineHeight = 18.sp,
                                    )
                                }
                            } else {
                                Text(
                                    text = siteNoticeText?.takeIf(String::isNotBlank)
                                        ?: "按电动车充电功率阶梯计费，扫码启动、充满自停；单口实时状态存在数秒延迟，请以现场指示灯为准。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = iris.grey,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }

                when {
                    loading -> {
                        item(key = "site_loading") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    color = iris.iris,
                                    modifier = Modifier.size(30.dp),
                                    strokeWidth = 2.5.dp,
                                )
                            }
                        }
                    }
                    error != null -> {
                        item(key = "site_error") {
                            IrisCard(Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "$error，当前显示列表统计。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    LiquidButton(text = "重试", onClick = onRetry, primary = false, height = 38.dp)
                                }
                            }
                        }
                    }
                    detail != null -> {
                        if (splitZones) {
                            item(key = "site_zone_switch") {
                                LiquidSegmentedControl(
                                    items = listOf("全部设备", "北区", "南区"),
                                    selectedIndex = zones.indexOf(zone).coerceAtLeast(0),
                                    onSelect = { zone = zones[it] },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        if (detail.devices.any { !it.connectors.isNullOrEmpty() }) {
                            item(key = "site_legend") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SocketBadge("空闲", chargerIdleInk())
                                        SocketBadge("充电中", chargerBusyInk())
                                        SocketBadge("故障 / 离线", iris.grey)
                                    }
                                    Text(
                                        text = "点击任意插口查看 12 小时进度、单口提醒与实况岛控制",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = iris.grey,
                                    )
                                }
                            }
                        }

                        activeLive?.let { live ->
                            item(key = "site_live_banner") {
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
                        }

                        if (visibleDevices.isEmpty()) {
                            item(key = "site_empty_devices") {
                                Text(
                                    text = "该站点未返回设备明细，请以现场指示灯为准。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = iris.grey,
                                )
                            }
                        } else {
                            items(visibleDevices, key = { "${it.provider}|${it.stationId}" }) { device ->
                                DevicePortCard(
                                    device = device,
                                    activeLive = activeLive,
                                    onToggleSocketLive = { connector ->
                                        onOpenPort(device, connector)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (jumpAppId != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(iris.ground.copy(alpha = 0.94f))
                    .padding(horizontal = IrisDimens.SidePadding, vertical = 12.dp)
                    .padding(bottom = bottomPadding.coerceAtMost(24.dp)),
            ) {
                LiquidButton(
                    text = "去扫码充电",
                    leadingIcon = Icons.Outlined.QrCodeScanner,
                    onClick = {
                        onJumpMiniProgram?.invoke()
                        openChargerMiniProgram(context, jumpAppId)
                    },
                    primary = true,
                    height = 46.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SiteActionChip(
    icon: ImageVector,
    label: String,
    accent: Color = IrisKeepsake.palette.ink,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = CircleShape,
        color = iris.card,
        border = BorderStroke(0.75.dp, iris.hairline),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = if (enabled) accent else iris.grey, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) accent else iris.grey,
                maxLines = 1,
            )
        }
    }
}

internal fun openChargerMiniProgram(context: Context, appId: String) {
    val clean = appId.trim()
    if (clean.isEmpty()) {
        Toast.makeText(context, "未配置小程序跳转信息", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = Uri.parse("weixin://dl/business/?appid=${Uri.encode(clean)}")
    val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "无法唤起微信扫码小程序，请打开微信扫描设备二维码", Toast.LENGTH_SHORT).show()
    }
}
