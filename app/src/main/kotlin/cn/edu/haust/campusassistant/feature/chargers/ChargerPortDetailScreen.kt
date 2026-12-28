package cn.edu.haust.campusassistant.feature.chargers

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.scraper.chargers.ChargerConnector
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationItem
import com.itos.coui.shape.CouiShape
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ChargerPortDetailScreen(
    row: ChargerSiteRow,
    device: ChargerStationItem,
    connector: ChargerConnector,
    portWatched: Boolean = false,
    bottomPadding: Dp = 16.dp,
    onTogglePortWatch: (() -> Unit)? = null,
    onJumpMiniProgram: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val idle = chargerIdleInk()
    val busy = chargerBusyInk()
    val fault = MaterialTheme.colorScheme.error

    val activeLive by ChargeLiveIslandController.activeTarget.collectAsStateWithLifecycle()
    LaunchedEffect(context) { ChargeLiveIslandController.loadTarget(context) }

    var showPermissionGuide by remember { mutableStateOf(false) }
    var showSubscribedGuide by remember { mutableStateOf(false) }

    BackHandler(onBack = {
        when {
            showPermissionGuide -> showPermissionGuide = false
            showSubscribedGuide -> showSubscribedGuide = false
            else -> onBack()
        }
    })

    val cid = connector.connectorId.trim()
    val statusUpper = connector.status.uppercase(Locale.ROOT)
    val (statusLabel, statusColor) = when (statusUpper) {
        "AVAILABLE" -> "空闲可用" to idle
        "CHARGING" -> "充电中" to busy
        "FAULT" -> "设备故障" to fault
        "OFFLINE" -> "离线" to iris.grey
        else -> "状态未知" to iris.grey
    }
    val description = remember(connector) { ChargerCore.describeCharge(connector) }
    val progressPct = if (statusUpper == "CHARGING") description.percent else 0
    val powerLabel = connector.power?.takeIf { it.isFinite() && it > 0 }?.let { "${it.roundToInt()} W" } ?: "—"
    val startClock = connector.chargingSince?.takeIf(String::isNotBlank)?.replace('T', ' ')?.take(16)
    val isPinned = activeLive?.stationId == device.stationId && activeLive?.connectorId == cid
    val jumpAppId = device.jump?.appId?.takeIf(String::isNotBlank) ?: row.jump?.appId?.takeIf(String::isNotBlank)

    Box(Modifier.fillMaxSize().background(iris.ground)) {
        LiquidDetailScaffold(
            title = "${row.name} · ${cid.ifBlank { "?" }}号口",
            subtitle = "设备 ${device.stationId} · ${row.providerName}",
            onBack = onBack,
        ) { insets ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = IrisDimens.SidePadding,
                    end = IrisDimens.SidePadding,
                    top = insets.calculateTopPadding() + 10.dp,
                    bottom = bottomPadding + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "port_hero") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(22.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SocketBadge(statusLabel, statusColor)
                                Text(
                                    text = if (statusUpper == "CHARGING") "$progressPct% / 12h" else "原号 $cid 号口",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = if (statusUpper == "CHARGING") busy else iris.grey,
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .background(iris.chip),
                                ) {
                                    val ratio = when (statusUpper) {
                                        "CHARGING" -> (progressPct / 100f).coerceIn(0.05f, 1f)
                                        "AVAILABLE" -> 1f
                                        else -> 0f
                                    }
                                    if (ratio > 0f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(ratio)
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .background(statusColor),
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = if (statusUpper == "CHARGING") description.sub
                                        else if (startClock != null) "开始时间：$startClock"
                                        else "12 小时满额断电保护基准",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = if (description.overtime && statusUpper == "CHARGING") busy else iris.grey,
                                    )
                                    Text(
                                        text = "上限 12 小时",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = iris.grey,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PortKpiBox(
                                    label = "已充时长",
                                    value = if (statusUpper == "CHARGING") description.elapsed else "—",
                                    accent = if (statusUpper == "CHARGING") busy else iris.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                PortKpiBox(
                                    label = "剩余估算",
                                    value = when {
                                        statusUpper != "CHARGING" -> "—"
                                        description.overtime -> "已超12h"
                                        else -> description.remaining.ifBlank { "—" }
                                    },
                                    accent = if (description.overtime && statusUpper == "CHARGING") busy else iris.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                PortKpiBox(
                                    label = "实时功率",
                                    value = powerLabel,
                                    accent = iris.iris,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                item(key = "port_live_island") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Bolt, null, tint = iris.iris, modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "充电实况岛（流体云 / 超级岛）",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    Text(
                                        text = if (isPinned) {
                                            "当前正在顶部实时跟踪本插口，每 5 分钟同步一次。"
                                        } else {
                                            "将本插口钉到系统状态栏，支持 Android 16 实况通知与 HyperOS 超级岛。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = iris.grey,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                            LiquidButton(
                                text = if (isPinned) "关闭充电实况岛" else "钉到充电实况岛",
                                onClick = {
                                    if (cid.isEmpty()) {
                                        Toast.makeText(context, "插口编号缺失", Toast.LENGTH_SHORT).show()
                                        return@LiquidButton
                                    }
                                    if (isPinned) {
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
                                            status = statusUpper,
                                            baseElapsedMinutes = connector.elapsedMinutes?.toInt() ?: -1,
                                            anchorAtMs = nowMs,
                                            startedWatchAtMs = nowMs,
                                            powerW = connector.power?.toInt() ?: -1,
                                            lastSyncAtMs = nowMs,
                                        )
                                        val started = ChargeLiveIslandController.startOrUpdate(context, target)
                                        if (started) {
                                            showSubscribedGuide = true
                                        } else {
                                            showPermissionGuide = true
                                        }
                                    }
                                },
                                primary = !isPinned,
                                height = 42.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                item(key = "port_watch") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Notifications, null, tint = iris.iris, modifier = Modifier.size(20.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "单口状态提醒",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    Text(
                                        text = if (onTogglePortWatch != null) {
                                            "当此插口变为可用或完成充电时，发送一次性通知提醒。"
                                        } else {
                                            "可通过上方「充电实况岛」自动盯口并接收完成提醒，或返回站点开启楼栋空闲提醒。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = iris.grey,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                            if (onTogglePortWatch != null) {
                                LiquidButton(
                                    text = if (portWatched) "取消单口提醒" else "盯这个插口",
                                    onClick = onTogglePortWatch,
                                    primary = !portWatched,
                                    height = 40.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                if (jumpAppId != null) {
                    item(key = "port_scan") {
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
    }

    if (showPermissionGuide) {
        AlertDialog(
            onDismissRequest = { showPermissionGuide = false },
            containerColor = iris.card,
            title = { Text("需要通知权限", fontWeight = FontWeight.Bold, color = iris.ink) },
            text = {
                Text(
                    text = "请在系统设置中为「科小喵」开启通知权限，才能在顶部状态栏展示充电实况岛并在充满/释放时提醒你。",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.body,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                LiquidButton(
                    text = "知道了",
                    onClick = { showPermissionGuide = false },
                    height = 38.dp,
                )
            },
        )
    }

    if (showSubscribedGuide) {
        AlertDialog(
            onDismissRequest = { showSubscribedGuide = false },
            containerColor = iris.card,
            title = { Text("已开启充电实况岛", fontWeight = FontWeight.Bold, color = iris.ink) },
            text = {
                Text(
                    text = "已将 ${row.name} $cid 号口钉到顶部状态栏，系统将每 5 分钟自动同步一次状态；若在小米 HyperOS / Android 16 上未显示胶囊，请确认已开启「焦点通知 / 实况通知」开关。",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.body,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                LiquidButton(
                    text = "好的",
                    onClick = { showSubscribedGuide = false },
                    height = 38.dp,
                )
            },
        )
    }
}

@Composable
private fun PortKpiBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(iris.ground)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = iris.grey,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
        )
    }
}
