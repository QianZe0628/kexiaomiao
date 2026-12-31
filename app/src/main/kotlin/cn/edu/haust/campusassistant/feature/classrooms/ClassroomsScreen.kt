package cn.edu.haust.campusassistant.feature.classrooms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.core.designsystem.couiProgressiveTopFade
import cn.edu.haust.campusassistant.core.designsystem.rememberOpticalBackdrop
import cn.edu.haust.campusassistant.feature.main.MainShellViewModel
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.classrooms.ClassroomMeta
import cn.edu.haust.scraper.classrooms.ClassroomParser
import cn.edu.haust.scraper.classrooms.ClassroomRoomStatus
import com.itos.coui.shape.CouiShape
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONException

private val dateLabels = listOf("今天", "明天", "后天")
private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val classroomShape = CouiShape(20.dp, 2.5f)

@Composable
fun ClassroomsScreen(
    initialCampusHint: String? = null,
    initialBuildingHint: String? = null,
    onBack: (() -> Unit)? = null,
    onLocateOnMap: (campus: String, building: String) -> Unit,
    onCampusChanged: ((MapCampusId) -> Unit)? = null,
    modifier: Modifier = Modifier,
    viewModel: ClassroomsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shellViewModel: MainShellViewModel = hiltViewModel()
    val login by shellViewModel.login.collectAsStateWithLifecycle()
    var loginRequested by rememberSaveable { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(initialCampusHint, initialBuildingHint) {
        if (!initialCampusHint.isNullOrBlank() || !initialBuildingHint.isNullOrBlank()) {
            viewModel.applyLocationHint(initialCampusHint, initialBuildingHint)
        }
    }
    LaunchedEffect(loginRequested, login.visible) {
        if (loginRequested && !login.visible) {
            loginRequested = false
            viewModel.refresh()
        }
    }

    val mapCampus = MapCampusId.entries.firstOrNull { it.shortLabel in state.selectedCampus }
    val campusPois by produceState<cn.edu.haust.campusassistant.feature.map.LoadedCampusGeoData?>(initialValue = null, mapCampus) {
        value = null
        if (mapCampus != null) {
            value = try {
                shellViewModel.campusMapRepository.loadCampus(mapCampus)
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
    }
    val pois = campusPois?.takeIf { it.campusId == mapCampus }?.pois.orEmpty()
    val buildingTarget = remember(state.selectedBuilding, pois) {
        CampusMapCatalog.matchBuilding(state.selectedBuilding, pois)
    }

    var selectedSlots by rememberSaveable { mutableStateOf(intArrayOf(state.selectedSlotIndex)) }
    var onlyLongFree by rememberSaveable { mutableStateOf(false) }
    val anchor = selectedSlots.first()
    val results = remember(state.rooms, selectedSlots, onlyLongFree) {
        state.rooms.map { room -> ClassroomResult(room, room.availableRun(anchor)) }
            .partition { result ->
                selectedSlots.all { result.room.freeSlots.getOrNull(it) == true } &&
                    (!onlyLongFree || result.run.count >= 2)
            }
    }
    val (freeRooms, otherRooms) = results
    val groups = remember(freeRooms) {
        freeRooms.groupBy { it.room.building to it.room.floorOrder }.entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))
    }
    val busy = state.loadingMeta || state.loadingDay
    val campusToday = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    val selectedDayIndex = dateLabels.indices.firstOrNull {
        campusToday.plusDays(it.toLong()).toString() == state.selectedDateIso
    } ?: -1
    val week = state.meta?.let { ClassroomParser.findWeekForDate(it.weeks, state.selectedDateIso) }
    val weekday = weekdays[ClassroomParser.weekdayOfDate(state.selectedDateIso) - 1]
    val iris = IrisKeepsake.palette
    val buildingLabel = if (state.selectedBuilding.isBlank()) "按楼栋与节次查询"
    else "${state.selectedBuilding} · ${state.selectedCampus.removeSuffix("校区")} · $weekday"

    LiquidDetailScaffold(
        title = "空闲教室",
        subtitle = buildingLabel,
        onBack = onBack,
        modifier = modifier,
        actions = {
            LiquidMorphMenuButton(
                buttonSize = 42.dp,
                badgeDot = onlyLongFree,
                items = listOf(
                    LiquidMorphMenuItem(
                        label = "切换教学楼",
                        icon = Icons.Outlined.MeetingRoom,
                        badge = state.selectedBuilding.takeIf { it.isNotBlank() },
                        enabled = state.meta != null && !state.loadingMeta && !state.authRequired,
                        onClick = { pickerOpen = true },
                    ),
                    LiquidMorphMenuItem(
                        label = "在 3D 地图定位",
                        icon = Icons.Outlined.LocationOn,
                        enabled = buildingTarget != null && !state.loadingMeta,
                        onClick = { buildingTarget?.let { onLocateOnMap(state.selectedCampus, it.name) } },
                    ),
                    LiquidMorphMenuItem(
                        label = "仅看连空 ≥2 节",
                        icon = Icons.Outlined.Schedule,
                        selected = onlyLongFree,
                        dividerBefore = true,
                        onClick = { onlyLongFree = !onlyLongFree },
                    ),
                    LiquidMorphMenuItem(
                        label = "刷新教室状态",
                        icon = Icons.Outlined.Refresh,
                        badge = if (busy) "查询中" else null,
                        enabled = !busy,
                        onClick = { viewModel.refresh() },
                    ),
                ),
            )
        },
        headerExtra = if (state.meta != null && !state.authRequired) {
            {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidSegmentedControl(
                        items = dateLabels,
                        selectedIndex = selectedDayIndex,
                        onSelect = { if (!busy && it != selectedDayIndex) viewModel.selectDateOffset(it.toLong()) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ClassroomParser.SLOTS.forEach { slot ->
                            LiquidChip(
                                text = slot.shortLabel,
                                selected = slot.index in selectedSlots,
                                modifier = Modifier.weight(1f).semantics { contentDescription = slot.label },
                                onClick = {
                                    val current = selectedSlots
                                    selectedSlots = if (slot.index in current) {
                                        if (current.size > 1) current.filterNot { it == slot.index }.toIntArray() else current
                                    } else (current + slot.index).sortedArray()
                                    viewModel.selectSlot(selectedSlots.first())
                                },
                            )
                        }
                    }
                }
            }
        } else null,
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = insets.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
                when {
                    busy -> item("loading") {
                        ClassroomStateCard(if (state.loadingMeta) "正在加载校区与教学楼" else "正在查询空闲教室", loading = true)
                    }
                    state.authRequired -> item("auth") {
                        ClassroomStateCard("登录后可查询空闲教室", state.error.orEmpty()) {
                            LiquidButton("去登录教务账号", onClick = {
                                shellViewModel.openLogin()
                                loginRequested = shellViewModel.login.value.visible
                            })
                        }
                    }
                    state.error != null -> item("error") {
                        ClassroomStateCard("空闲教室查询失败", state.error.orEmpty()) {
                            LiquidButton("重试", onClick = viewModel::refresh, primary = false)
                        }
                    }
                    state.emptyConfirmed && state.rooms.isEmpty() -> item("empty") {
                        val selectedBuilding = state.selectedBuilding
                        val title = if (selectedBuilding.isBlank()) "暂无可查询的教学楼" else "${selectedBuilding}当日暂无空闲教室"
                        ClassroomStateCard(title, "可切换日期或教学楼后再次查询。")
                    }
                    state.rooms.isEmpty() -> item("no-result") {
                        ClassroomStateCard("暂无查询结果", "选择教学楼后查看可用教室。")
                    }
                    else -> {
                        item("summary") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val dayLabel = week?.let { "第 ${it.weekOfSemester} 教学周 · $weekday" } ?: weekday
                                    val periodLabel = if (selectedSlots.size == 1) {
                                        val slot = ClassroomParser.SLOTS[anchor]
                                        "${slot.startTime}–${slot.endTime}"
                                    } else "已选 ${selectedSlots.size} 大节"
                                    Text(dayLabel, style = MaterialTheme.typography.labelSmall, color = iris.grey)
                                    Text(
                                        "${freeRooms.size} 间空闲 · $periodLabel",
                                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                        color = iris.ink,
                                    )
                                }
                                LiquidChip("连空 2 节+", onlyLongFree, { onlyLongFree = !onlyLongFree })
                            }
                        }
                        if (freeRooms.isEmpty()) {
                            item("no-matches") {
                                ClassroomStateCard("所选条件下暂无空闲教室", "可调整节次或查看其他时段的空闲情况。")
                            }
                        }
                        groups.forEach { (key, group) ->
                            val (building, floor) = key
                            item("group:$building:$floor") {
                                ClassroomGroupHeading(
                                    listOf(building, group.first().room.floorLabel).filter(String::isNotBlank).joinToString(" · "),
                                    group.size,
                                )
                            }
                            items(group, key = { "free:${it.room.building}:${it.room.name}" }) { result ->
                                val room = result.room
                                val target = remember(room, pois, buildingTarget) {
                                    CampusMapCatalog.matchBuilding("${room.building} ${room.name}", pois) ?: buildingTarget
                                }
                                ClassroomRowCard(room, result.run.label, true, selectedSlots, target?.name, onLocateOnMap)
                            }
                        }
                        if (otherRooms.isNotEmpty()) {
                            item("other") { ClassroomGroupHeading("其他时段可用教室", otherRooms.size) }
                            items(otherRooms, key = { "other:${it.room.building}:${it.room.name}" }) { result ->
                                val room = result.room
                                val target = remember(room, pois, buildingTarget) {
                                    CampusMapCatalog.matchBuilding("${room.building} ${room.name}", pois) ?: buildingTarget
                                }
                                val periods = ClassroomParser.SLOTS.filter { room.freeSlots.getOrNull(it.index) == true }
                                val label = when {
                                    periods.isEmpty() -> "当日无空闲"
                                    selectedSlots.all { room.freeSlots.getOrNull(it) == true } -> result.run.label
                                    else -> periods.take(2).joinToString("、") { it.shortLabel } +
                                        (if (periods.size > 2) " 等节空闲" else " 节空闲")
                                }
                                ClassroomRowCard(room, label, false, selectedSlots, target?.name, onLocateOnMap)
                            }
                        }
                    }
                }
            }
        }

    if (pickerOpen) {
        state.meta?.let { meta ->
            ClassroomBuildingPicker(
                meta = meta,
                campus = state.selectedCampus,
                building = state.selectedBuilding,
                loading = state.loadingMeta,
                error = state.error,
                onSelectCampus = { nextCampus ->
                    viewModel.selectCampus(nextCampus)
                    MapCampusId.entries.firstOrNull { it.shortLabel in nextCampus }?.let { onCampusChanged?.invoke(it) }
                },
                onSelectBuilding = {
                    if (it != state.selectedBuilding) viewModel.selectBuilding(it)
                    pickerOpen = false
                },
                onDismiss = { pickerOpen = false },
            )
        }
    }
}

@Composable
private fun ClassroomBuildingPicker(
    meta: ClassroomMeta,
    campus: String,
    building: String,
    loading: Boolean,
    error: String?,
    onSelectCampus: (String) -> Unit,
    onSelectBuilding: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    Dialog(onDismissRequest = onDismiss) {
        CompositionLocalProvider(LocalLiquidBackdrop provides null) {
            IrisCard(Modifier.fillMaxWidth(), shape = classroomShape) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("选择教学楼", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        LiquidCircleButton(onClick = onDismiss, contentDescription = "关闭") {
                            Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp))
                        }
                    }
                    if (meta.campuses.size > 1) {
                        LiquidSegmentedControl(
                            items = meta.campuses,
                            selectedIndex = meta.campuses.indexOf(campus),
                            onSelect = { if (!loading) onSelectCampus(meta.campuses[it]) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (loading) {
                        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(26.dp), color = iris.iris, strokeWidth = 2.dp)
                    } else {
                        error?.let { Text(it, color = iris.hueRose, style = MaterialTheme.typography.bodySmall) }
                        if (meta.buildings.isEmpty()) {
                            Text("该校区暂无可选教学楼", color = iris.grey, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(meta.buildings, key = { it }) { option ->
                                    LiquidChip(option, option == building, { onSelectBuilding(option) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassroomGroupHeading(title: String, count: Int) {
    val iris = IrisKeepsake.palette
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title, Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = iris.ink,
        )
        Text(
            "$count 间",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = iris.grey,
        )
    }
}

@Composable
private fun ClassroomRowCard(
    room: ClassroomRoomStatus,
    availability: String,
    matches: Boolean,
    selectedSlots: IntArray,
    mapTarget: String?,
    onLocate: (String, String) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val freeInk = if (LocalIsDarkTheme.current) Color(0xFF75DEC0) else Color(0xFF137258)
    val details = listOf(room.roomType, if (room.seat > 0) "${room.seat} 座" else "")
        .filter(String::isNotBlank).joinToString(" · ")
    IrisCard(
        modifier = Modifier.fillMaxWidth(),
        shape = classroomShape,
        onClick = if (mapTarget != null) ({ onLocate(room.campus, mapTarget) }) else null,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        room.compactName.ifBlank { room.name },
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (details.isNotEmpty()) {
                        Text(details, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = iris.grey)
                    }
                }
                Text(
                    availability,
                    modifier = Modifier
                        .background(if (matches) freeInk.copy(alpha = 0.14f) else iris.chip, CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (matches) freeInk else iris.slate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (mapTarget != null) {
                    Icon(Icons.Outlined.LocationOn, "在 3D 地图定位", Modifier.size(16.dp), tint = iris.iris)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ClassroomParser.SLOTS.forEach { slot ->
                    val free = room.freeSlots.getOrNull(slot.index)
                    val active = slot.index in selectedSlots
                    val status = when (free) {
                        true -> "空闲"
                        false -> "占用"
                        null -> "未知"
                    }
                    val outline = if (active) iris.iris.copy(alpha = 0.58f) else iris.hairline
                    Row(
                        Modifier.weight(1f)
                            .background(if (free == true) freeInk.copy(alpha = if (active) 0.18f else 0.10f) else iris.chip, CircleShape)
                            .border(0.75.dp, outline, CircleShape)
                            .semantics { contentDescription = "${slot.label} $status" }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(4.dp).background(if (free == true) freeInk else iris.grey, CircleShape))
                        Text(
                            slot.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = if (free == true) freeInk else iris.slate,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassroomStateCard(
    title: String,
    detail: String = "",
    loading: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth(), shape = classroomShape) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(26.dp), color = iris.iris, strokeWidth = 2.dp)
            Text(title, style = MaterialTheme.typography.titleSmall, color = iris.ink, textAlign = TextAlign.Center)
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = iris.grey, textAlign = TextAlign.Center)
            }
            action?.invoke()
        }
    }
}

private data class ClassroomResult(val room: ClassroomRoomStatus, val run: AvailableRun)
private data class AvailableRun(val label: String, val count: Int)

private fun ClassroomRoomStatus.availableRun(anchor: Int): AvailableRun {
    val slots = ClassroomParser.SLOTS
    val available = slots.indices.filter { freeSlots.getOrNull(it) == true }
    if (available.isEmpty()) return AvailableRun("当日无空闲", 0)
    if (available.size == slots.size) return AvailableRun("全天空闲", slots.size)
    val startAt = available.firstOrNull { it >= anchor } ?: available.first()
    var start = startAt
    var end = startAt
    while (start > 0 && freeSlots.getOrNull(start - 1) == true) start--
    while (end < slots.lastIndex && freeSlots.getOrNull(end + 1) == true) end++
    val label = if (start == end) "空至" else "连空至"
    return AvailableRun("$label ${slots[end].endTime}", end - start + 1)
}
