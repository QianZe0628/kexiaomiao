package cn.edu.haust.campusassistant.feature.chargers

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import cn.edu.haust.campusassistant.core.designsystem.LocalVisualEffectMode
import cn.edu.haust.campusassistant.core.designsystem.MotionDurations
import cn.edu.haust.campusassistant.core.designsystem.VisualEffectMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.PredictiveBackContainer
import cn.edu.haust.campusassistant.core.designsystem.sharedDetailBounds
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.scraper.chargers.ChargerConnector
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationItem
import com.itos.coui.shape.CouiShape
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(CampusZone)

internal fun formatChargerClock(rawIso: String?): String? {
    val text = rawIso?.trim()?.takeIf(String::isNotBlank) ?: return null
    val instant = runCatching { Instant.parse(text) }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(text).toInstant() }.getOrNull()
    if (instant != null) return clockFormatter.format(instant)
    val match = Regex("""(\d{2}:\d{2})""").find(text)
    return match?.groupValues?.getOrNull(1)
}

internal fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { runCatching { context.startActivity(fallback) } }
}

internal fun openPromotedNotificationSettings(context: Context) {
    val candidates = buildList {
        if (Build.VERSION.SDK_INT >= 36) {
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
        add(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    openAppNotificationSettings(context)
}

internal fun canPostPromotedNotificationsCompat(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 36) return true
    val nm = context.getSystemService(NotificationManager::class.java) ?: return true
    return runCatching { nm.canPostPromotedNotifications() }.getOrDefault(true)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ChargerPortDetailScreen(
    row: ChargerSiteRow,
    device: ChargerStationItem,
    connector: ChargerConnector,
    portWatched: Boolean = false,
    watchBusy: Boolean = false,
    bottomPadding: Dp = 16.dp,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    predictiveBackEnabled: Boolean = true,
    onRefresh: () -> Unit = {},
    onTogglePortWatch: (() -> Unit)? = null,
    onJumpMiniProgram: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val haptics = rememberNativeHaptics()
    val idle = chargerIdleInk()
    val busy = chargerBusyInk()
    val fault = chargerFaultInk()
    val muted = Color(0xFF8E8E93)

    val activeLive by ChargeLiveIslandController.activeTarget.collectAsStateWithLifecycle()
    LaunchedEffect(context) { ChargeLiveIslandController.loadTarget(context) }

    var showPermissionGuide by remember { mutableStateOf(false) }
    var showSubscribedGuide by remember { mutableStateOf(false) }
    var showPromotedGuide by remember { mutableStateOf(false) }

    val modalOpen = showPermissionGuide || showSubscribedGuide || showPromotedGuide

    val cid = connector.connectorId.trim()
    val statusUpper = connector.status.uppercase(Locale.ROOT)
    val pageTitle = when (statusUpper) {
        "AVAILABLE" -> "空闲可用"
        "CHARGING" -> "充电详情"
        else -> "插口详情"
    }
    val (statusLabel, statusColor) = when (statusUpper) {
        "AVAILABLE" -> "空闲可用" to idle
        "CHARGING" -> "充电中" to busy
        "FAULT" -> "设备故障" to fault
        "OFFLINE" -> "离线" to muted
        else -> "状态未知" to muted
    }
    val description = remember(connector) { ChargerCore.describeCharge(connector) }
    val progressPct = if (statusUpper == "CHARGING") description.percent else 0
    val hasPower = connector.power != null && connector.power!!.isFinite() && connector.power!! > 0.0
    val powerValue = if (hasPower) "${connector.power!!.roundToInt()}" else "—"
    val startClockHHmm = remember(connector.chargingSince) { formatChargerClock(connector.chargingSince) ?: "—" }
    val isPinned = activeLive?.stationId == device.stationId && activeLive?.connectorId == cid
    val jump = device.jump ?: row.jump
    val jumpAppId = jump?.appId?.takeIf(String::isNotBlank)
    val jumpName = jump?.name?.takeIf(String::isNotBlank) ?: row.providerName
    val canPromoted = remember(context) { canPostPromotedNotificationsCompat(context) }

    val startLive = {
        if (cid.isEmpty()) {
            haptics.perform(HapticKind.REJECT)
            Toast.makeText(context, "插口编号缺失", Toast.LENGTH_SHORT).show()
        } else if (isPinned) {
            haptics.perform(HapticKind.HEAVY)
            ChargeLiveIslandController.stop(context)
            Toast.makeText(context, "已关闭 $cid 号口实况岛", Toast.LENGTH_SHORT).show()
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
                haptics.perform(HapticKind.CONFIRM)
                showSubscribedGuide = true
            } else {
                haptics.perform(HapticKind.REJECT)
                showPermissionGuide = true
            }
        }
    }

    val heroSharedMod = Modifier.sharedDetailBounds(
        sharedTransitionScope, animatedVisibilityScope, "charger_port_${row.key}_${device.stationId}_$cid",
    )

    PredictiveBackContainer(
        enabled = predictiveBackEnabled && !modalOpen,
        onBack = onBack,
        modifier = Modifier.fillMaxSize().background(iris.ground),
    ) {
        LiquidDetailScaffold(
            title = pageTitle,
            subtitle = "${device.stationId} · ${cid.ifBlank { "?" }} 号口",
            onBack = onBack,
            modifier = Modifier.background(iris.ground),
            actions = {
                LiquidCircleButton(
                    onClick = onRefresh,
                    contentDescription = "刷新插口详情",
                    size = 38.dp,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = iris.ink,
                        modifier = Modifier.align(Alignment.Center).size(18.dp),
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
                    bottom = bottomPadding + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "port_strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(iris.chip)
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(idle))
                            Text(
                                text = "校园充电实时同步",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.Medium,
                                color = iris.slate,
                            )
                        }
                        SocketBadge(statusLabel, statusColor)
                    }
                }

                item(key = "port_hero") {
                    IrisCard(Modifier.fillMaxWidth().then(heroSharedMod), shape = CouiShape(20.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            // Title block
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${device.stationId} · ${cid.ifBlank { "?" }} 号口",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 19.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = iris.ink,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(chargerProviderColor(row.provider)),
                                    )
                                    Text(
                                        text = "${row.providerName} · ${row.name}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                        color = iris.grey,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // State box
                            when (statusUpper) {
                                "AVAILABLE" -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(idle.copy(alpha = 0.11f))
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        ) {
                                            Box(Modifier.size(8.dp).clip(CircleShape).background(idle))
                                            Text(
                                                text = "空闲可用",
                                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = idle,
                                            )
                                        }
                                        Text(
                                            text = "插枪后扫码启动",
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(idle.copy(alpha = 0.16f))
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = idle,
                                        )
                                    }
                                }
                                "CHARGING" -> {
                                    val barTone = if (description.overtime) fault else idle
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = iris.ground,
                                        border = BorderStroke(0.75.dp, iris.hairline),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                ) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(busy))
                                                    Text(
                                                        text = "正在充电中",
                                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                                        fontWeight = FontWeight.Bold,
                                                        color = iris.ink,
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(iris.chip)
                                                        .padding(horizontal = 9.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = description.elapsed,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 12.sp,
                                                            fontFeatureSettings = "tnum",
                                                        ),
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = iris.ink,
                                                    )
                                                }
                                            }

                                            Text(
                                                text = buildAnnotatedString {
                                                    withStyle(
                                                        SpanStyle(
                                                            fontSize = 22.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = barTone,
                                                        ),
                                                    ) {
                                                        append(description.elapsed)
                                                    }
                                                    withStyle(
                                                        SpanStyle(
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Normal,
                                                            color = iris.grey,
                                                        ),
                                                    ) {
                                                        append(" / 12 小时")
                                                    }
                                                },
                                                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                                            )

                                            Text(
                                                text = description.sub,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                                fontWeight = FontWeight.SemiBold,
                                                color = barTone,
                                            )

                                            val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
                                            val animatedProgress by animateFloatAsState(
                                                targetValue = (progressPct / 100f).coerceIn(0.04f, 1f),
                                                animationSpec = if (lowPower) snap() else tween(MotionDurations.Data),
                                                label = "PortDetailProgress",
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(CircleShape)
                                                    .background(iris.chip),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth(animatedProgress)
                                                        .fillMaxHeight()
                                                        .clip(CircleShape)
                                                        .background(barTone),
                                                )
                                            }

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = "已走 $progressPct%（按预计 12 小时算）",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    color = iris.grey,
                                                )
                                                Text(
                                                    text = "预计最多充 12 小时",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                    color = iris.grey,
                                                )
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(iris.chip)
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                                        Text(
                                            text = "当前插口$statusLabel，请以现场指示灯为准。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = iris.slate,
                                        )
                                    }
                                }
                            }

                            // Inline single-port watch row
                            if (onTogglePortWatch != null) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = iris.ground,
                                    border = BorderStroke(0.75.dp, iris.hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = if (portWatched) "已盯着这个充电口" else "这个口空了提醒我一次",
                                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = iris.ink,
                                            )
                                            Text(
                                                text = "单口空闲监测 · 实时同步至自建后端",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                color = iris.grey,
                                            )
                                        }
                                        LiquidChip(
                                            text = when {
                                                watchBusy -> "同步中…"
                                                portWatched -> "取消提醒"
                                                else -> "提醒我一次"
                                            },
                                            selected = portWatched,
                                            leadingIcon = Icons.Outlined.Notifications,
                                            onClick = { if (!watchBusy) onTogglePortWatch() },
                                        )
                                    }
                                }
                            }

                            // Inline Live Island row
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = iris.ground,
                                border = BorderStroke(0.75.dp, iris.hairline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (isPinned) "灵动岛充电实况运行中" else "灵动岛实况跟踪",
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = iris.ink,
                                        )
                                        Text(
                                            text = if (isPinned) "每 5 分钟同步一次，释放自动提醒"
                                            else "状态栏 / 超级岛实时显示 12 小时进度",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = iris.grey,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (Build.VERSION.SDK_INT >= 36 && !canPromoted) {
                                            LiquidChip(
                                                text = "胶囊权限",
                                                selected = false,
                                                onClick = { showPromotedGuide = true },
                                            )
                                        }
                                        LiquidChip(
                                            text = if (isPinned) "关闭实况" else "开启实况",
                                            selected = isPinned,
                                            onClick = startLive,
                                        )
                                    }
                                }
                            }

                            // 2-column telemetry boxes
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PortMetricBox(
                                    label = "实时功率",
                                    value = powerValue,
                                    unit = " W",
                                    hint = if (hasPower) "采集器实时上报" else "平台未提供实时功率",
                                    modifier = Modifier.weight(1f),
                                )
                                PortMetricBox(
                                    label = "起充参考",
                                    value = startClockHHmm,
                                    unit = "",
                                    hint = if (startClockHHmm != "—") "采集器记录起充时刻" else "平台未提供起充时刻",
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // 4-row KV detail list
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = iris.ground,
                                border = BorderStroke(0.75.dp, iris.hairline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                                    PortKvRow("端口编号", "${cid.ifBlank { "?" }} 号口")
                                    HorizontalDivider(color = iris.hairline, thickness = 0.6.dp)
                                    PortKvRow("所属设备", device.stationId)
                                    HorizontalDivider(color = iris.hairline, thickness = 0.6.dp)
                                    PortKvRow(
                                        "已充时长",
                                        if (statusUpper == "CHARGING") ChargerCore.elapsedLabel(description.minutes) else "—",
                                    )
                                    HorizontalDivider(color = iris.hairline, thickness = 0.6.dp)
                                    PortKvRow("所属站点", "${row.name}（${row.providerName}）")
                                }
                            }

                            // CTA stack
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (jumpAppId != null) {
                                    LiquidButton(
                                        text = "打开「$jumpName」去扫码",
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
                                LiquidButton(
                                    text = "复制设备与插口号",
                                    leadingIcon = Icons.Outlined.ContentCopy,
                                    onClick = {
                                        val text = "${row.name} · ${device.stationId} · ${cid.ifBlank { "?" }} 号口"
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("充电桩插口", text))
                                        Toast.makeText(context, "已复制设备与插口号", Toast.LENGTH_SHORT).show()
                                    },
                                    primary = false,
                                    height = 42.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                item(key = "port_note") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "数据与时长说明",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                            Text(
                                text = "已充时长由后端采集器按实际占用推算。「预计最多充 12 小时」为参考上界，实际充满断电时间因电池容量与充电器功率而异，请以现场指示灯为准。",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 19.sp),
                                color = iris.grey,
                            )
                        }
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
            dismissButton = {
                LiquidButton("稍后再说", { showPermissionGuide = false }, primary = false, height = 38.dp)
            },
            confirmButton = {
                LiquidButton(
                    text = "去开启权限",
                    onClick = {
                        showPermissionGuide = false
                        openAppNotificationSettings(context)
                    },
                    height = 38.dp,
                )
            },
        )
    }

    if (showPromotedGuide) {
        AlertDialog(
            onDismissRequest = { showPromotedGuide = false },
            containerColor = iris.card,
            title = { Text("开启灵动岛 / 实况胶囊权限", fontWeight = FontWeight.Bold, color = iris.ink) },
            text = {
                Text(
                    text = "Android 16 需要在系统设置中允许「科小喵」发布实况/推广通知，才能把充电进度显示为顶部状态栏胶囊。",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.body,
                    lineHeight = 19.sp,
                )
            },
            dismissButton = {
                LiquidButton("知道了", { showPromotedGuide = false }, primary = false, height = 38.dp)
            },
            confirmButton = {
                LiquidButton(
                    text = "打开实况设置",
                    onClick = {
                        showPromotedGuide = false
                        openPromotedNotificationSettings(context)
                    },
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
            dismissButton = {
                LiquidButton(
                    text = "检查权限",
                    onClick = {
                        showSubscribedGuide = false
                        openPromotedNotificationSettings(context)
                    },
                    primary = false,
                    height = 38.dp,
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
private fun PortMetricBox(
    label: String,
    value: String,
    unit: String,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = iris.ground,
        border = BorderStroke(0.75.dp, iris.hairline),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = iris.grey,
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = iris.ink)) {
                        append(value)
                    }
                    if (unit.isNotEmpty()) {
                        withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = iris.grey)) {
                            append(unit)
                        }
                    }
                },
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = iris.grey,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PortKvRow(label: String, value: String) {
    val iris = IrisKeepsake.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = iris.grey,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = iris.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
