package cn.edu.haust.campusassistant.feature.parcels

import cn.edu.haust.campusassistant.core.designsystem.LiquidSwitch
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.data.CampusDirectory
import cn.edu.haust.scraper.campusmap.MapCampusId
import com.itos.coui.shape.CouiShape

internal enum class ParcelCampusFilter(val label: String, val campus: MapCampusId?) {
    XIYUAN("西苑校区", MapCampusId.XIYUAN),
    KAIYUAN("开元校区", MapCampusId.KAIYUAN),
    ALL("全部校区", null),
}

/**
 * 1:1 对齐原版 `ParcelsPage.tsx` 与 SleepDown 光学交互的顺路取件码页面：
 * - 100% 本机离线解析，仅识别菜鸟/淘宝/快递取件通知并剔除验证码与聊天记录，绝不上传云端；
 * - 绑定原生 `ParcelNotificationListener` + `ParcelsViewModel` + 下课前 3 分钟顺路提醒；
 * - 统一采用 `LiquidDetailScaffold`、`LiquidButton`、`LiquidChip` 光学控件。
 */
@Composable
fun ParcelsScreen(
    onBack: () -> Unit,
    selectedCampus: MapCampusId = MapCampusId.XIYUAN,
    onSelectCampus: ((MapCampusId) -> Unit)? = null,
    onLocateStation: ((campus: MapCampusId, building: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val viewModel: ParcelsViewModel = hiltViewModel()
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current

    val parcels by viewModel.items.collectAsStateWithLifecycle()
    val remindersEnabled by viewModel.remindersEnabled.collectAsStateWithLifecycle()
    val schedulingStatus by viewModel.schedulingStatus.collectAsStateWithLifecycle()
    val captureEnabled by viewModel.captureEnabled.collectAsStateWithLifecycle()
    val listenerGranted by viewModel.listenerGranted.collectAsStateWithLifecycle()
    val listenerConnected by viewModel.listenerConnected.collectAsStateWithLifecycle()

    var pasteInput by remember { mutableStateOf("") }
    var campusFilter by remember(selectedCampus) {
        mutableStateOf(if (selectedCampus == MapCampusId.XIYUAN) ParcelCampusFilter.XIYUAN else ParcelCampusFilter.KAIYUAN)
    }
    var selectedStation by remember { mutableStateOf("全部") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activeCampus = campusFilter.campus ?: selectedCampus
    val campusProfile = remember(activeCampus) { CampusDirectory.profile(activeCampus) }
    val campusScopedParcels = remember(parcels, campusFilter) {
        val target = campusFilter.campus
        if (target == null) parcels
        else parcels.filter { parcel ->
            val stCampus = ParcelParser.stationCampus(parcel.station)
            stCampus == null || stCampus == target
        }
    }
    val otherCampusPendingCount = remember(parcels, campusFilter) {
        val target = campusFilter.campus ?: return@remember 0
        parcels.count { parcel ->
            !parcel.picked && ParcelParser.stationCampus(parcel.station).let { it != null && it != target }
        }
    }
    val pendingCount = campusScopedParcels.count { !it.picked }
    val pickedCount = campusScopedParcels.count { it.picked }
    val stations = remember(campusScopedParcels) {
        listOf("全部") + campusScopedParcels.map { it.station }.distinct()
    }
    val activeStation = if (selectedStation in stations) selectedStation else "全部"
    val visibleParcels = remember(campusScopedParcels, activeStation) {
        val list = if (activeStation == "全部") campusScopedParcels else campusScopedParcels.filter { it.station == activeStation }
        list.sortedBy { it.picked }
    }

    LiquidDetailScaffold(
        title = "顺路取件码",
        subtitle = "${campusFilter.label} · $pendingCount 件待取 · 纯本地识别",
        onBack = onBack,
        modifier = modifier,
        actions = {
            LiquidMorphMenuButton(
                buttonSize = 42.dp,
                badgeDot = !listenerGranted,
                items = listOf(
                    LiquidMorphMenuItem(
                        label = "刷新取件码",
                        icon = Icons.Outlined.Refresh,
                        onClick = {
                            val added = viewModel.refresh()
                            Toast.makeText(
                                context,
                                if (added > 0) "已同步 $added 件新包裹" else "取件码已是最新",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ),
                    LiquidMorphMenuItem(
                        label = "自动识别取件通知",
                        icon = Icons.Outlined.NotificationsActive,
                        badge = if (captureEnabled) "开" else "关",
                        selected = captureEnabled,
                        dividerBefore = true,
                        onClick = { viewModel.setCaptureEnabled(!captureEnabled) },
                    ),
                    LiquidMorphMenuItem(
                        label = "下课前 3 分钟提醒",
                        icon = Icons.Outlined.Alarm,
                        badge = if (remindersEnabled) "开" else "关",
                        selected = remindersEnabled,
                        onClick = { viewModel.setReminders(!remindersEnabled) },
                    ),
                    LiquidMorphMenuItem(
                        label = "系统通知使用权",
                        icon = Icons.Outlined.Security,
                        badge = if (listenerGranted) "已授权" else "去开启",
                        dividerBefore = true,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    ),
                ),
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = insets.calculateTopPadding() + 8.dp,
                bottom = insets.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶部隐私声明横幅
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(18.dp, 2.5f))
                        .background(iris.iris.copy(alpha = if (dark) 0.18f else 0.10f))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Outlined.Security,
                        contentDescription = null,
                        tint = iris.iris,
                        modifier = Modifier.size(18.dp).padding(top = 2.dp),
                    )
                    Text(
                        text = "所有取件码均在本机离线解析，仅读取菜鸟/淘宝取件通知并自动剔除验证码与聊天消息，绝不存储通知原文或上传云端，退出账号自动清空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.body,
                        lineHeight = 19.sp,
                    )
                }
            }

            // 菜鸟/淘宝通知自动识别 + 下课前 3 分钟顺路提醒
            item {
                IrisCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    "菜鸟 / 淘宝通知自动识别",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = iris.ink,
                                )
                                Text(
                                    text = when {
                                        !listenerGranted -> "尚未在系统设置勾选「科小喵 · 取件码自动识别」"
                                        !captureEnabled -> "系统已授权，当前处于暂停识别状态"
                                        listenerConnected -> "本机通知监听已就绪，收到取件通知自动归类"
                                        else -> "系统已授权，等待系统重连监听服务"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (listenerGranted && captureEnabled) iris.hueTeal else iris.grey,
                                )
                            }
                            LiquidSwitch(
                                checked = captureEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setCaptureEnabled(enabled)
                                },
                            )
                        }

                        if (!listenerGranted) {
                            LiquidButton(
                                text = "前往系统设置开启通知使用权",
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                primary = true,
                                height = 44.dp,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = iris.iris, modifier = Modifier.size(16.dp))
                                    Text("下课前 3 分钟顺路提醒", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = iris.ink)
                                }
                                Text(
                                    text = schedulingStatus.ifBlank { "结合本机课表，在下课前 3 分钟提醒待取包裹" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = iris.grey,
                                )
                            }
                            LiquidSwitch(
                                checked = remindersEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setReminders(enabled)
                                },
                            )
                        }
                    }
                }
            }

            // 校区切换与本校区驿站分布卡片
            item {
                IrisCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ParcelCampusFilter.entries.forEach { option ->
                                val label = if (option == ParcelCampusFilter.ALL && otherCampusPendingCount > 0) {
                                    "${option.label} (+$otherCampusPendingCount)"
                                } else {
                                    option.label
                                }
                                LiquidChip(
                                    text = label,
                                    selected = campusFilter == option,
                                    onClick = {
                                        campusFilter = option
                                        selectedStation = "全部"
                                        option.campus?.let { onSelectCampus?.invoke(it) }
                                    },
                                )
                            }
                        }
                        Text(
                            text = "${campusProfile.displayName}常用驿站（点击可在 3D 地图定位）",
                            style = MaterialTheme.typography.labelMedium,
                            color = iris.grey,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            campusProfile.expressStations.forEach { st ->
                                LiquidChip(
                                    text = st.label,
                                    selected = false,
                                    onClick = {
                                        if (onLocateStation != null) {
                                            onLocateStation(activeCampus, st.mapBuilding)
                                        } else {
                                            Toast.makeText(context, "${st.label}：${st.detail}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            }
                        }
                        if (otherCampusPendingCount > 0) {
                            Text(
                                text = "提示：另一校区还有 $otherCampusPendingCount 件待取包裹，点击上方「全部校区」可一并查看。",
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.iris,
                            )
                        }
                    }
                }
            }

            // 批量粘贴短信 / 通知识别卡片
            item {
                IrisCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("粘贴短信 / 通知批量识别", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = iris.ink)
                            LiquidChip(
                                text = "填${activeCampus.shortLabel}示例",
                                selected = false,
                                onClick = {
                                    pasteInput = ParcelParser.sampleSmsForCampus(activeCampus)
                                },
                            )
                        }
                        OutlinedTextField(
                            value = pasteInput,
                            onValueChange = { pasteInput = it },
                            placeholder = { Text("粘贴菜鸟、淘宝、顺丰、京东或驿站取件短信，支持一次粘贴多条…", color = iris.grey) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5,
                            shape = CouiShape(14.dp, 2.5f),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            LiquidButton(
                                text = "粘贴剪贴板",
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    if (text.isBlank()) {
                                        Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                                    } else {
                                        pasteInput = text
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                primary = false,
                                leadingIcon = Icons.Outlined.ContentPaste,
                                height = 44.dp,
                            )
                            LiquidButton(
                                text = "识别并加入待取",
                                onClick = {
                                    val added = viewModel.importPaste(pasteInput)
                                    when {
                                        added == null -> Toast.makeText(context, "未识别到有效取件码", Toast.LENGTH_SHORT).show()
                                        added == 0 -> Toast.makeText(context, "取件码已存在，无需重复添加", Toast.LENGTH_SHORT).show()
                                        else -> {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            pasteInput = ""
                                            Toast.makeText(context, "已识别并加入 $added 件待取包裹", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                enabled = pasteInput.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                primary = true,
                                height = 44.dp,
                            )
                        }
                    }
                }
            }

            // 驿站分组筛选 + 清理已取
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "待取包裹（$pendingCount 件待取）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        if (pickedCount > 0) {
                            LiquidChip(
                                text = "清除已取 ($pickedCount)",
                                selected = false,
                                accentColor = iris.hueRose,
                                onClick = viewModel::clearPicked,
                            )
                        }
                    }
                    if (stations.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            stations.forEach { station ->
                                LiquidChip(
                                    text = station,
                                    selected = station == activeStation,
                                    onClick = { selectedStation = station },
                                )
                            }
                        }
                    }
                }
            }

            if (visibleParcels.isEmpty()) {
                item {
                    IrisCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = iris.grey, modifier = Modifier.size(34.dp))
                            Text("暂无待取包裹", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = iris.ink)
                            Text(
                                "粘贴取件短信或开启上方菜鸟/淘宝自动识别后，取件码会自动按驿站归类。",
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.grey,
                            )
                        }
                    }
                }
            } else {
                items(visibleParcels, key = { it.id }) { parcel ->
                    ParcelCard(
                        parcel = parcel,
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("取件码", parcel.code))
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            Toast.makeText(context, "已复制取件码 ${parcel.code}", Toast.LENGTH_SHORT).show()
                        },
                        onTogglePicked = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.togglePicked(parcel.id)
                        },
                        onRemove = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.remove(parcel.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ParcelCard(
    parcel: LocalParcel,
    onCopy: () -> Unit,
    onTogglePicked: () -> Unit,
    onRemove: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    IrisCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (parcel.picked) iris.chip else iris.iris.copy(alpha = if (dark) 0.24f else 0.12f),
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = parcel.station,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (parcel.picked) iris.grey else iris.iris,
                        )
                    }
                    if (parcel.brand.isNotBlank()) {
                        Text(parcel.brand, style = MaterialTheme.typography.labelSmall, color = iris.grey)
                    }
                }
                LiquidCircleButton(onClick = onRemove, size = 34.dp, contentDescription = "删除取件码") {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = iris.grey)
                }
            }

            Text(
                text = parcel.code,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    textDecoration = if (parcel.picked) TextDecoration.LineThrough else TextDecoration.None,
                ),
                color = if (parcel.picked) iris.grey else iris.ink,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiquidButton(
                    text = "复制取件码",
                    onClick = onCopy,
                    modifier = Modifier.weight(1f),
                    primary = false,
                    leadingIcon = Icons.Outlined.ContentCopy,
                    height = 40.dp,
                )
                LiquidButton(
                    text = if (parcel.picked) "恢复待取" else "标记已取",
                    onClick = onTogglePicked,
                    modifier = Modifier.weight(1f),
                    primary = !parcel.picked,
                    accentColor = if (parcel.picked) Color.Unspecified else iris.hueTeal,
                    leadingIcon = Icons.Outlined.CheckCircle,
                    height = 40.dp,
                )
            }
        }
    }
}
