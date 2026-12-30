package cn.edu.haust.campusassistant.feature.electricity

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.rememberWinterColors
import cn.edu.haust.campusassistant.data.CampusDirectory
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.ElectricityRepository.RoomStep
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.electricity.DormOption
import cn.edu.haust.scraper.model.ScrapeResult
import com.itos.coui.shape.CouiShape
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val LOW_KWH = 30
private const val CAMPUS_APP_PACKAGE = "com.lantu.MobileCampus.haust"
private val meterOrder = listOf(ElectricityKind.AIRCON, ElectricityKind.LIGHTING)

@Composable
fun ElectricityScreen(
    modifier: Modifier = Modifier,
    selectedCampus: MapCampusId = MapCampusId.XIYUAN,
    viewModel: ElectricityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val campusProfile = remember(selectedCampus) { CampusDirectory.profile(selectedCampus) }
    var chosenMeter by rememberSaveable { mutableStateOf<ElectricityKind?>(null) }
    val kind = chosenMeter ?: if (state.cards[ElectricityKind.AIRCON]?.roomLabel == null &&
        state.cards[ElectricityKind.LIGHTING]?.roomLabel != null
    ) ElectricityKind.LIGHTING else ElectricityKind.AIRCON
    val card = state.cards[kind] ?: ElectricityCardState()
    val balance = card.balance
    val low = balance.hasLowElectricity()

    // MainShell's IrisSubpageScaffold already supplies the floating title and its progressive fade.
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = IrisDimens.SidePadding, end = IrisDimens.SidePadding, top = 12.dp, bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "meter_selector") {
            LiquidSegmentedControl(
                items = meterOrder.map { meter ->
                    if (meter != kind && state.cards[meter]?.balance.hasLowElectricity()) {
                        "${meter.shortLabel} · 电量偏低"
                    } else {
                        meter.shortLabel
                    }
                },
                selectedIndex = meterOrder.indexOf(kind),
                onSelect = { chosenMeter = meterOrder[it] },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "balance") { MeterHero(kind, card, state.ready, low) }
        val settingsError = state.settingsError
        if (settingsError != null) {
            item(key = "settings_error") { ElectricityMessage(settingsError, error = true) }
        } else if (!state.ready) {
            item(key = "settings_loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = iris.iris, trackColor = iris.chip)
            }
        }
        if (low || card.trend?.urgency == ElectricityTrendUrgency.CRITICAL) {
            item(key = "low_balance") {
                LowBalanceBanner(
                    daysRemaining = card.trend?.daysRemaining,
                    runOutDate = card.trend?.predictedRunOutDateLabel,
                    lowKwh = low,
                )
            }
        }
        item(key = "actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidButton(
                    text = if (card.loading) "查询中…" else "查询余额",
                    onClick = { viewModel.refresh(kind) },
                    modifier = Modifier.weight(1f),
                    enabled = card.roomLabel != null,
                    loading = card.loading,
                    leadingIcon = Icons.Outlined.Refresh,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                )
                LiquidButton(
                    text = "前往充值",
                    onClick = { openCampusApp(context) },
                    modifier = Modifier.weight(1f),
                    primary = false,
                    trailingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                )
            }
        }
        card.trend?.let { trend ->
            item(key = "power_trend") {
                ElectricityTrendCard(kind = kind, trend = trend)
            }
        }
        item(key = "room_binding") {
            RoomBindingCard(
                kind = kind,
                room = card.roomLabel,
                ready = state.ready,
                campusName = campusProfile.displayName,
                campusTip = campusProfile.electricityTip,
                onBind = { viewModel.openPicker(kind) },
            )
        }
    }
    state.picker?.let { picker ->
        RoomPicker(
            picker = picker,
            selectedCampus = selectedCampus,
            onSelect = viewModel::selectOption,
            onPrevious = viewModel::previousStep,
            onRetry = viewModel::retryOptions,
            onClose = viewModel::closePicker,
            onSave = viewModel::saveRoom,
        )
    }
}

@Composable
private fun MeterHero(kind: ElectricityKind, card: ElectricityCardState, ready: Boolean, low: Boolean) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val balance = card.balance
    val reading = when (balance) {
        is ScrapeResult.TrustedData -> balance.data
        is ScrapeResult.StaleCache -> balance.cachedData
        else -> null
    }
    val kwh = reading?.kwh?.takeIf(Double::isFinite)
    val yuan = reading?.yuan?.takeIf(Double::isFinite)
    val value = kwh ?: yuan
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 6 } }
    val dimWhite = Color.White.copy(alpha = 0.88f)
    val washFrom = if (low) iris.warnFrom else iris.powerFrom
    val washTo = if (low) iris.warnTo else iris.powerTo
    val wash = iris.copy(
        washTop = lerp(washFrom, Color.Black, if (dark) 0.06f else 0.28f),
        washBottom = lerp(washTo, Color.Black, if (dark) 0.10f else 0.36f),
    )

    CompositionLocalProvider(LocalIrisPalette provides wash) {
        IrisFocusWashCard(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 17.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(kind.meterName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = reading?.roomLabel?.ifBlank { card.roomLabel.orEmpty() }?.takeIf { it.isNotBlank() }
                        ?: card.roomLabel ?: if (ready) "尚未绑定宿舍" else "正在读取宿舍绑定",
                    style = MaterialTheme.typography.bodySmall,
                    color = dimWhite,
                )
                if (value != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = format.format(value),
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (kwh != null) "kWh" else "元",
                            modifier = Modifier.padding(bottom = 5.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = dimWhite,
                        )
                    }
                    Text(
                        text = when {
                            balance is ScrapeResult.StaleCache -> "上次读数 · ${balance.refreshError}"
                            kwh != null && yuan != null -> "剩余金额 ${format.format(yuan)} 元"
                            kwh != null -> "剩余电量"
                            else -> "剩余金额"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = dimWhite,
                    )
                } else {
                    Text(
                        text = if (card.loading) "正在查询…" else "暂无读数",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    balance?.message()?.takeIf { it.isNotBlank() }?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall, color = dimWhite)
                    }
                }
                if (card.loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.23f),
                    )
                }
            }
        }
    }
}

@Composable
private fun LowBalanceBanner(
    daysRemaining: Double? = null,
    runOutDate: String? = null,
    lowKwh: Boolean = true,
) {
    val iris = IrisKeepsake.palette
    val errorInk = MaterialTheme.colorScheme.error
    val shape = CouiShape(16.dp, 2.5f)
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(lerp(iris.card, iris.hueRose, 0.12f), shape)
            .border(0.6.dp, errorInk.copy(alpha = 0.35f), shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.WarningAmber, null, modifier = Modifier.size(20.dp), tint = errorInk)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (daysRemaining != null && daysRemaining <= 2.0) "预计 2 天内断电" else "电量偏低",
                style = MaterialTheme.typography.titleSmall,
                color = errorInk,
            )
            Text(
                text = when {
                    daysRemaining != null && daysRemaining <= 2.0 ->
                        "按近期耗电速率推算仅剩约 ${String.format(Locale.CHINA, "%.1f", daysRemaining)} 天${runOutDate?.let { "（预计 $it）" }.orEmpty()}，请尽快充值防止半夜断电。"
                    lowKwh -> "剩余电量已到 $LOW_KWH 度预警线，请及时充值。"
                    else -> "当前电费偏低，建议提前充值。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = iris.body,
            )
        }
    }
}

@Composable
internal fun ElectricityTrendCard(
    kind: ElectricityKind,
    trend: ElectricityTrendSummary,
) {
    val iris = IrisKeepsake.palette
    val colors = rememberWinterColors()
    val dark = LocalIsDarkTheme.current
    val accentColor = when (trend.urgency) {
        ElectricityTrendUrgency.CRITICAL -> colors.coral
        ElectricityTrendUrgency.SOON -> colors.amber
        ElectricityTrendUrgency.NORMAL -> colors.mint
        ElectricityTrendUrgency.UNKNOWN -> colors.blue
    }
    val statusBadge = when {
        trend.daysRemaining == null -> "采样积累中"
        trend.daysRemaining < 1.0 -> "不足 1 天"
        else -> "预计可用 ${String.format(Locale.CHINA, "%.1f", trend.daysRemaining)} 天"
    }
    val dailyLabel = trend.dailyUsage?.let {
        "${String.format(Locale.CHINA, "%.2f", it)} ${trend.unitLabel}/天"
    } ?: "待二次采样"
    val runOutLabel = trend.predictedRunOutDateLabel ?: "持续观察中"
    val dateFmt = remember { DateTimeFormatter.ofPattern("M/d", Locale.CHINA).withZone(CampusZone) }

    IrisCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "耗电曲线与断电预测",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = iris.ink,
                    )
                    Text(
                        text = "${kind.shortLabel} · 纯本机记录，自动过滤充值跳升",
                        style = MaterialTheme.typography.labelSmall,
                        color = iris.grey,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = accentColor.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = statusBadge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrendMetricPill("日均耗电", dailyLabel, Modifier.weight(1f))
                TrendMetricPill("预计断电日", runOutLabel, Modifier.weight(1f))
                TrendMetricPill("本地抄表", "${trend.sampleCount} 次", Modifier.weight(1f))
            }

            if (trend.points.size >= 2) {
                val lineColor = colors.blue
                val fillTop = lineColor.copy(alpha = if (dark) 0.28f else 0.18f)
                val gridColor = iris.hairline.copy(alpha = 0.55f)
                val rechargeColor = colors.mint
                val values = trend.points.map { it.value }
                val rawMin = values.minOrNull() ?: 0.0
                val rawMax = values.maxOrNull() ?: 1.0
                val span = (rawMax - rawMin).coerceAtLeast(1.0)
                val minVal = (rawMin - span * 0.12).coerceAtLeast(0.0)
                val maxVal = rawMax + span * 0.12
                val range = (maxVal - minVal).coerceAtLeast(1.0)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(126.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (dark) Color(0xFF141E33) else iris.ground)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val padY = 8.dp.toPx()
                        val usableH = (h - padY * 2).coerceAtLeast(1f)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        for (i in 0..2) {
                            val y = padY + usableH * (i / 2f)
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f, pathEffect = dash)
                        }

                        val coords = trend.points.mapIndexed { idx, pt ->
                            val x = if (trend.points.size == 1) w / 2f else w * idx.toFloat() / (trend.points.size - 1)
                            val ratio = ((pt.value - minVal) / range).toFloat().coerceIn(0f, 1f)
                            val y = padY + usableH * (1f - ratio)
                            Offset(x, y)
                        }

                        val linePath = Path().apply {
                            moveTo(coords.first().x, coords.first().y)
                            for (i in 1 until coords.size) {
                                val prev = coords[i - 1]
                                val cur = coords[i]
                                val midX = (prev.x + cur.x) / 2f
                                cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                            }
                        }
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(coords.last().x, h)
                            lineTo(coords.first().x, h)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(listOf(fillTop, Color.Transparent), 0f, h),
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        coords.forEachIndexed { idx, offset ->
                            val pt = trend.points[idx]
                            val isLast = idx == coords.lastIndex
                            val dotColor = if (pt.isRechargeJump) rechargeColor else lineColor
                            if (isLast || pt.isRechargeJump) {
                                drawCircle(dotColor.copy(alpha = 0.22f), radius = 6.5.dp.toPx(), center = offset)
                                drawCircle(dotColor, radius = 3.2.dp.toPx(), center = offset)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = dateFmt.format(Instant.ofEpochMilli(trend.points.first().timestampMs)),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                    Text(
                        text = if (trend.rechargeCount > 0) "绿点为自动识别的充值节点（共 ${trend.rechargeCount} 次）"
                        else "区间 ${String.format(Locale.CHINA, "%.1f", rawMin)}–${String.format(Locale.CHINA, "%.1f", rawMax)} ${trend.unitLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                    Text(
                        text = dateFmt.format(Instant.ofEpochMilli(trend.points.last().timestampMs)),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                }
            } else {
                Text(
                    text = "已记录当前余额（${String.format(Locale.CHINA, "%.1f", trend.currentValue)} ${trend.unitLabel}）。隔日或半天后再次查询，即可自动生成耗电曲线与预计断电天数。",
                    style = MaterialTheme.typography.bodySmall,
                    color = iris.grey,
                )
            }
        }
    }
}

@Composable
private fun TrendMetricPill(label: String, value: String, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (dark) Color(0xFF1A253E) else iris.ground)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = iris.grey, maxLines = 1)
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = iris.ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun RoomBindingCard(
    kind: ElectricityKind,
    room: String?,
    ready: Boolean,
    campusName: String,
    campusTip: String,
    onBind: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("宿舍绑定", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(campusName, style = MaterialTheme.typography.labelMedium, color = iris.iris, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = room ?: if (ready) "尚未绑定宿舍" else "正在读取宿舍绑定",
                style = MaterialTheme.typography.bodyMedium,
                color = iris.ink,
            )
            Text(kind.bindingHint, style = MaterialTheme.typography.bodySmall, color = iris.slate)
            Text(campusTip, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            LiquidButton(
                text = if (room == null) "绑定宿舍" else "更换宿舍",
                onClick = onBind,
                enabled = ready,
                primary = room == null,
                trailingIcon = Icons.Rounded.ChevronRight,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RoomPicker(
    picker: ElectricityPickerState,
    selectedCampus: MapCampusId,
    onSelect: (DormOption) -> Unit,
    onPrevious: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val step = picker.step
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !picker.saving,
            dismissOnClickOutside = !picker.saving,
        ),
    ) {
        IrisCard(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 16.dp),
            shape = CouiShape(24.dp, 2.5f),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            step?.let { "选择${it.fieldLabel}" } ?: "确认绑定宿舍",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(picker.kind.meterName, style = MaterialTheme.typography.labelMedium, color = iris.slate)
                    }
                    if (!picker.saving) {
                        LiquidCircleButton(onClick = onClose, size = 36.dp, contentDescription = "取消") {
                            Icon(Icons.Outlined.Close, null, modifier = Modifier.align(Alignment.Center).size(17.dp), tint = iris.ink)
                        }
                    }
                }
                if (picker.selected.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(iris.ground, CouiShape(14.dp, 2.5f)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        picker.kind.steps.zip(picker.selected).forEach { (selectedStep, option) ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(selectedStep.fieldLabel, style = MaterialTheme.typography.bodySmall, color = iris.slate)
                                Text(option.name, style = MaterialTheme.typography.bodySmall, color = iris.ink)
                            }
                        }
                    }
                }
                if (step != null) {
                    when (val options = picker.options) {
                        null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = iris.iris, trackColor = iris.chip)
                        is ScrapeResult.TrustedData -> {
                            val orderedOptions = remember(options.data, step, selectedCampus) {
                                if (step == RoomStep.CAMPUS || step == RoomStep.BUILDING) {
                                    CampusDirectory.prioritizeDormOptionsForCampus(options.data, selectedCampus)
                                } else {
                                    options.data
                                }
                            }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                                contentPadding = PaddingValues(vertical = 3.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(orderedOptions, key = { it.id }) { option ->
                                    val isCurrentCampus = (step == RoomStep.CAMPUS || step == RoomStep.BUILDING) &&
                                        CampusDirectory.matchesDormOptionForCampus(option.name, selectedCampus)
                                    LiquidButton(
                                        onClick = { onSelect(option) },
                                        modifier = Modifier.fillMaxWidth(),
                                        primary = false,
                                        shape = CouiShape(13.dp, 2.5f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(option.name, modifier = Modifier.weight(1f))
                                        if (isCurrentCampus) {
                                            Text(
                                                text = "当前校区",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = iris.iris,
                                                modifier = Modifier.padding(end = 4.dp),
                                            )
                                        }
                                        Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                        }
                        else -> {
                            ElectricityMessage(options.message(), error = options !is ScrapeResult.TrustedEmpty)
                            LiquidButton(text = "重新加载", onClick = onRetry, primary = false)
                        }
                    }
                }
                picker.saveError?.let { ElectricityMessage(it, error = true) }
                if (picker.selected.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidButton(
                            text = "上一步",
                            onClick = onPrevious,
                            enabled = !picker.saving,
                            primary = false,
                            modifier = Modifier.weight(1f),
                        )
                        if (step == null) {
                            LiquidButton(
                                text = if (picker.saving) "保存中…" else "保存宿舍",
                                onClick = onSave,
                                loading = picker.saving,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openCampusApp(context: Context) {
    val launched = runCatching {
        val app = context.packageManager.getLaunchIntentForPackage(CAMPUS_APP_PACKAGE) ?: return@runCatching false
        context.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
    if (!launched) {
        Toast.makeText(context, "未能打开「我i科大」，请确认已安装该应用", Toast.LENGTH_LONG).show()
    }
}

private val ElectricityKind.shortLabel: String
    get() = when (this) {
        ElectricityKind.AIRCON -> "空调电"
        ElectricityKind.LIGHTING -> "照明电"
    }

private val ElectricityKind.meterName: String
    get() = when (this) {
        ElectricityKind.AIRCON -> "空调专用电表"
        ElectricityKind.LIGHTING -> "照明 / 插座电表"
    }

private val ElectricityKind.bindingHint: String
    get() = when (this) {
        ElectricityKind.AIRCON -> "空调独立计费，请单独绑定空调电表。"
        ElectricityKind.LIGHTING -> "照明与插座共用，需单独绑定此电表。"
    }

private val RoomStep.fieldLabel: String
    get() = when (this) {
        RoomStep.CAMPUS -> "校区／园区"
        RoomStep.BUILDING -> "楼栋"
        RoomStep.FLOOR -> "楼层"
        RoomStep.ROOM -> "房间"
    }

private fun ScrapeResult<ElectricityReading>?.hasLowElectricity(): Boolean =
    (this as? ScrapeResult.TrustedData)?.data?.kwh?.let { it.isFinite() && it <= LOW_KWH } == true

@Composable
private fun ElectricityMessage(message: String, error: Boolean) {
    Text(
        text = message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (error) MaterialTheme.colorScheme.error else IrisKeepsake.palette.slate,
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun ScrapeResult<*>.message(): String = when (this) {
    is ScrapeResult.TrustedEmpty -> reason
    is ScrapeResult.AuthExpired -> detail
    is ScrapeResult.NetworkOrParseError -> detail
    is ScrapeResult.NotIntegrated -> "服务尚未接入"
    is ScrapeResult.StaleCache<*> -> refreshError
    is ScrapeResult.TrustedData<*> -> ""
}
