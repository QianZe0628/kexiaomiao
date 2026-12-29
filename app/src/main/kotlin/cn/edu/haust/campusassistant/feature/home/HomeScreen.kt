package cn.edu.haust.campusassistant.feature.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import kotlinx.coroutines.CancellationException
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidExpandableSearchBar
import cn.edu.haust.campusassistant.core.designsystem.LiquidPill
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.schedule.cleanCourseName
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.data.ChaoxingSummary
import cn.edu.haust.campusassistant.data.ChargerSnapshot
import cn.edu.haust.campusassistant.feature.academics.ExamOccurrence
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.campusassistant.feature.main.DataStatus
import cn.edu.haust.campusassistant.feature.map.Campus3DMapView
import cn.edu.haust.campusassistant.feature.map.CampusMapRepository
import cn.edu.haust.campusassistant.feature.map.LoadedCampusGeoData
import cn.edu.haust.campusassistant.feature.map.MapCameraMode
import cn.edu.haust.campusassistant.feature.map.openWalkingNavigation
import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.eams.LiveSessionBuilder
import cn.edu.haust.scraper.eams.PeriodSchedule
import cn.edu.haust.scraper.eams.ScheduledLiveSlot
import cn.edu.haust.scraper.model.DataTrustLevel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PoiDockCategory(val label: String) {
    EXPRESS("快递"),
    BATH("澡堂"),
    CHARGER("充电桩"),
}

internal enum class HomePowerTab(val label: String) {
    AIRCON("空调电费"),
    DORM("宿舍照明"),
}

@Composable
fun HomeScreen(
    data: CampusSnapshot,
    chaoxingSummary: ChaoxingSummary = ChaoxingSummary(),
    chargerSnapshot: ChargerSnapshot = ChargerSnapshot(),
    today: LocalDate,
    termStart: LocalDate?,
    week: Int?,
    busy: Boolean,
    refreshing: Boolean,
    bottomPadding: Dp,
    campusMapRepository: CampusMapRepository,
    mapPaused: Boolean = false,
    backHandlerEnabled: Boolean = true,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onOpenMap: () -> Unit = {},
    onOpenClassrooms: () -> Unit = {},
    onOpenClassroomsForBuilding: (campus: String, building: String) -> Unit = { _, _ -> onOpenClassrooms() },
    onOpenNotices: () -> Unit = {},
    onOpenElectricity: () -> Unit = {},
    onOpenSchedule: () -> Unit = {},
    onOpenExams: () -> Unit = onOpenSchedule,
    onOpenFitness: () -> Unit = {},
    onOpenFood: () -> Unit = {},
    onOpenParcels: () -> Unit = {},
    onOpenUjing: () -> Unit = {},
    onOpenMentors: () -> Unit = {},
    onOpenAssistant: () -> Unit = {},
    onOpenGrades: () -> Unit = onOpenExams,
    onOpenElectives: () -> Unit = {},
    onOpenEvaluation: () -> Unit = {},
    onOpenHekehui: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    onOpenChargers: () -> Unit = {},
    onOpenChaoxing: () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val hardwareAccelerated = LocalView.current.isHardwareAccelerated

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    val signedIn = data.username.isNotBlank()
    val canRefresh = signedIn && !busy && !refreshing
    val todayClasses = remember(data.courses.items, today, week) {
        data.courses.items.filter { it.dayOfWeek == today.dayOfWeek.value && week in it.weeks }
            .sortedBy { it.startPeriod }
    }
    val slots = remember(data.courses.items, termStart, today) {
        termStart?.let {
            LiveSessionBuilder.build(
                data.courses.items,
                it,
                today.atStartOfDay(CampusZone).toInstant().toEpochMilli(),
                remindLeadMinutes = 0,
                daysAhead = 28,
            )
        }.orEmpty()
    }
    val nextSlot = slots.firstOrNull { it.startAtMs <= now && now < it.endAtMs }
        ?: slots.firstOrNull { it.startAtMs > now }
    val exams = remember(data.exams.items) { examOccurrences(data.exams.items) }
    val nextExam = exams.firstOrNull { it.isUpcoming(now) }

    // 1:1 Legacy Home state: map-first by default, sheet slides up full-screen on swipe or tap
    var campusId by rememberSaveable { mutableStateOf(MapCampusId.KAIYUAN) }
    var cameraMode by rememberSaveable { mutableStateOf(MapCameraMode.TILT_25D) }
    var resetSeq by remember { mutableIntStateOf(0) }
    var focusCoord by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var focusCoordSeq by remember { mutableIntStateOf(0) }
    var fastCodeOpen by rememberSaveable { mutableStateOf(false) }
    var loadedMap by remember { mutableStateOf<LoadedCampusGeoData?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedPoi by remember { mutableStateOf<CampusBuildingPoi?>(null) }
    var poiDockExpanded by rememberSaveable { mutableStateOf(false) }
    var expandedPoiCategory by rememberSaveable { mutableStateOf<PoiDockCategory?>(null) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val drawerState = rememberSaveableStateHolder()
    var powerTab by rememberSaveable { mutableStateOf(HomePowerTab.AIRCON) }

    fun applyUserLocation() {
        val loc = readBestLastKnownLocation(context)
        if (loc == null) {
            Toast.makeText(context, "未获取到定位，已复位校园全景", Toast.LENGTH_SHORT).show()
            selectedPoi = null
            expandedPoiCategory = null
            resetSeq += 1
            return
        }
        val lat = loc.latitude
        val lng = loc.longitude
        val detected = when {
            lng in 112.398..112.435 && lat in 34.590..34.620 -> MapCampusId.KAIYUAN
            lng in 112.355..112.380 && lat in 34.652..34.675 -> MapCampusId.XIYUAN
            else -> null
        }
        if (detected != null) {
            if (detected != campusId) campusId = detected
            selectedPoi = null
            expandedPoiCategory = null
            focusCoord = lat to lng
            focusCoordSeq += 1
        } else {
            Toast.makeText(context, "当前不在河科大校区内，已复位全景", Toast.LENGTH_SHORT).show()
            selectedPoi = null
            expandedPoiCategory = null
            resetSeq += 1
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) {
            applyUserLocation()
        } else {
            Toast.makeText(context, "未授予定位权限，已复位校园全景", Toast.LENGTH_SHORT).show()
            resetSeq += 1
        }
    }

    fun triggerLocateUser() {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            applyUserLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    val chargerAreaPois = remember(campusId) {
        if (campusId == MapCampusId.KAIYUAN) {
            listOf(
                CampusBuildingPoi(id = "poi-chg-jiayuan", name = "嘉园充电桩区", category = "charger", height = 8.0, lng = 112.4104, lat = 34.6054, campusId = MapCampusId.KAIYUAN, desc = "嘉园各宿舍楼下电动自行车充电点", isPoi = true),
                CampusBuildingPoi(id = "poi-chg-jingyuan", name = "菁园充电桩区", category = "charger", height = 8.0, lng = 112.4133, lat = 34.5974, campusId = MapCampusId.KAIYUAN, desc = "菁园各宿舍楼下电动自行车充电点", isPoi = true),
                CampusBuildingPoi(id = "poi-chg-qianyuan", name = "乾园充电桩区", category = "charger", height = 8.0, lng = 112.4218, lat = 34.6024, campusId = MapCampusId.KAIYUAN, desc = "乾园宿舍楼周边电动自行车充电点", isPoi = true),
            )
        } else {
            emptyList()
        }
    }

    val searchMatches = remember(loadedMap, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else loadedMap?.pois.orEmpty()
            .filter { it.name.contains(q, ignoreCase = true) || it.desc.contains(q, ignoreCase = true) }
            .take(6)
    }
    val expressPois = remember(loadedMap) {
        loadedMap?.pois.orEmpty().filter { it.category == "express" || it.name.contains("快递") || it.name.contains("菜鸟") }
    }
    val bathPois = remember(loadedMap) {
        loadedMap?.pois.orEmpty().filter { it.category == "bath" || it.name.contains("浴") || it.name.contains("澡堂") }
    }

    val mapBackdrop = if (hardwareAccelerated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberLayerBackdrop()
    } else {
        null
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val totalHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val openTopPx = 0f
        val closedTopPx = totalHeightPx
        val openThresholdPx = with(density) { 80.dp.toPx() }
        val closeThresholdPx = with(density) { 110.dp.toPx() }
        val sheetOffset = remember { Animatable(if (sheetOpen) openTopPx else closedTopPx) }

        fun settleSheet(open: Boolean, initialVelocity: Float = 0f) {
            sheetOpen = open
            scope.launch {
                sheetOffset.animateTo(
                    targetValue = if (open) openTopPx else closedTopPx,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                    initialVelocity = initialVelocity,
                )
            }
        }

        val homeHaptics = rememberNativeHaptics()
        PredictiveBackHandler(enabled = backHandlerEnabled && (sheetOpen || selectedPoi != null || expandedPoiCategory != null)) { progressFlow ->
            val closingSheet = sheetOpen
            var ticked = false
            try {
                progressFlow.collect { event ->
                    val p = event.progress.coerceIn(0f, 1f)
                    if (!ticked && p >= 0.25f) {
                        ticked = true
                        homeHaptics.perform(HapticKind.TICK)
                    }
                    if (closingSheet) {
                        scope.launch { sheetOffset.snapTo((p * totalHeightPx * 0.45f).coerceIn(0f, closedTopPx)) }
                    }
                }
                homeHaptics.perform(HapticKind.TICK)
                when {
                    closingSheet -> settleSheet(open = false)
                    selectedPoi != null -> selectedPoi = null
                    expandedPoiCategory != null -> expandedPoiCategory = null
                }
            } catch (_: CancellationException) {
                if (closingSheet) settleSheet(open = true)
            }
        }

        val drawerPullDownConnection = remember(closedTopPx, closeThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    // When the sheet is already pulled down partially and the user drags back up,
                    // slide the sheet back toward 0 before scrolling the list.
                    if (source == NestedScrollSource.UserInput && available.y < 0f && sheetOffset.value > 0f) {
                        val next = (sheetOffset.value + available.y).coerceAtLeast(0f)
                        val consumedY = next - sheetOffset.value
                        scope.launch { sheetOffset.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // When the LazyColumn is at the top and cannot scroll further down,
                    // pulling down slides the entire card sheet smoothly back to the 3D map.
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        val next = (sheetOffset.value + available.y).coerceIn(0f, closedTopPx)
                        val consumedY = next - sheetOffset.value
                        if (consumedY > 0f) {
                            scope.launch { sheetOffset.snapTo(next) }
                            return Offset(0f, consumedY)
                        }
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (sheetOffset.value > 0f) {
                        val shouldClose = sheetOffset.value > closeThresholdPx || available.y > 420f
                        settleSheet(open = !shouldClose, initialVelocity = available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        LaunchedEffect(sheetOpen, totalHeightPx) {
            sheetOffset.animateTo(
                targetValue = if (sheetOpen) openTopPx else closedTopPx,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
            )
        }

        // 1. Full-screen 3D Campus Map: keep WebGL WebView outside layerBackdrop so Android never
        // stalls the GPU with per-frame WebGL framebuffer readback; pause WebView when covered/inactive.
        Box(modifier = Modifier.fillMaxSize()) {
            Campus3DMapView(
                repository = campusMapRepository,
                campusId = campusId,
                viewTilt = cameraMode.tilt,
                viewBearing = cameraMode.bearing,
                resetSeq = resetSeq,
                focusPoi = selectedPoi,
                focusCoord = focusCoord,
                focusCoordSeq = focusCoordSeq,
                paused = mapPaused || sheetOpen,
                modifier = Modifier.fillMaxSize(),
                onLoaded = { loadedMap = it },
                onSelectPoi = { poi ->
                    selectedPoi = poi
                    expandedPoiCategory = null
                },
                onTapEmpty = {
                    selectedPoi = null
                    expandedPoiCategory = null
                },
            )
        }

        // 2. Map-mode Top Floating Controls + Bottom POI Dock (legacy Home.tsx)
        CompositionLocalProvider(LocalLiquidBackdrop provides null) {
            AnimatedVisibility(
                visible = !sheetOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    // Top floating bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = IrisDimens.SidePadding, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val isSearching = searchExpanded || searchQuery.isNotEmpty()
                        val dateAlpha by animateFloatAsState(
                            targetValue = if (isSearching) 0f else 1f,
                            animationSpec = androidx.compose.animation.core.tween(180),
                            label = "homeDatePillAlpha",
                        )
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            val searchWidth by androidx.compose.animation.core.animateDpAsState(
                                targetValue = if (isSearching) maxWidth else 44.dp,
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
                                label = "homeSearchBarWidth",
                            )
                            if (dateAlpha > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .graphicsLayer {
                                            alpha = dateAlpha
                                            val s = 0.94f + 0.06f * dateAlpha
                                            scaleX = s
                                            scaleY = s
                                        },
                                ) {
                                    LiquidPill(
                                        onClick = {
                                            selectedPoi = null
                                            resetSeq += 1
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        ) {
                                            val shortDay = when (today.dayOfWeek.value) {
                                                1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"
                                                5 -> "周五"; 6 -> "周六"; else -> "周日"
                                            }
                                            Text(
                                                text = shortDay,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = iris.ink,
                                            )
                                            Text(
                                                text = "${today.format(shortDateFormatter)} · ${week?.let { "第 ${it} 周" } ?: "校历"}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontSize = 13.sp,
                                                color = iris.grey,
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(searchWidth),
                            ) {
                                LiquidExpandableSearchBar(
                                    query = searchQuery,
                                    onQueryChange = { searchQuery = it },
                                    placeholder = "查找教学楼、快递点、澡堂…",
                                    expanded = searchExpanded,
                                    onExpandedChange = { next ->
                                        searchExpanded = next
                                        if (!next) searchQuery = ""
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        if (searchMatches.isNotEmpty()) {
                            IrisCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    searchMatches.forEach { poi ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedPoi = poi
                                                    searchQuery = ""
                                                }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(iris.irisTint)
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                            ) {
                                                Text(
                                                    text = CampusMapCatalog.categoryLabels[poi.category] ?: "地点",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = iris.iris,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            Text(
                                                text = poi.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Icon(Icons.Rounded.ChevronRight, null, tint = iris.faint, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    nextSlot?.let { slot ->
                                        val ongoing = slot.startAtMs <= now
                                        LiquidPill(
                                            onClick = {
                                                val matched = loadedMap?.pois?.let { pois ->
                                                    CampusMapCatalog.matchBuilding(slot.room, pois)
                                                }
                                                if (matched != null) selectedPoi = matched else sheetOpen = true
                                            },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(if (ongoing) iris.hueTeal.copy(alpha = 0.20f) else iris.irisTint),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.LocationOn,
                                                        contentDescription = null,
                                                        tint = if (ongoing) iris.hueTeal else iris.iris,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                }
                                                Column(Modifier.widthIn(max = 176.dp)) {
                                                    Text(
                                                        text = cleanCourseName(slot.name),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = iris.ink,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = listOfNotNull(
                                                            if (ongoing) "上课中" else slot.timeText.substringBefore("–"),
                                                            slot.room.takeIf(String::isNotBlank),
                                                        ).joinToString(" · "),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = iris.grey,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    nextExam?.let { exam ->
                                        LiquidPill(onClick = onOpenExams) {
                                            Row(
                                                modifier = Modifier.padding(start = 8.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(iris.hueRose.copy(alpha = 0.14f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Outlined.EventNote,
                                                        contentDescription = null,
                                                        tint = iris.hueRose,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                }
                                                Text(
                                                    text = exam.exam.courseName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = iris.ink,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.widthIn(max = 128.dp),
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(iris.hueRose)
                                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = exam.countdown(now).replace(" ", "").take(6),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Right vertical 42dp action stack matching v0.3.5 (通知 / 刷新 / 校区 / 视角 / 定位)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    LiquidCircleButton(
                                        onClick = onOpenNotices,
                                        size = 42.dp,
                                        contentDescription = "校园通知",
                                    ) {
                                        Icon(Icons.Outlined.Notifications, null, tint = iris.ink, modifier = Modifier.align(Alignment.Center).size(19.dp))
                                    }
                                    LiquidCircleButton(
                                        onClick = { if (canRefresh) onRefresh() else onLogin() },
                                        size = 42.dp,
                                        contentDescription = "刷新校园数据",
                                        modifier = if (refreshing) Modifier.alpha(0.55f) else Modifier,
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, tint = iris.ink, modifier = Modifier.align(Alignment.Center).size(19.dp))
                                    }
                                    LiquidCircleButton(
                                        onClick = {
                                            campusId = if (campusId == MapCampusId.KAIYUAN) MapCampusId.XIYUAN else MapCampusId.KAIYUAN
                                            selectedPoi = null
                                            expandedPoiCategory = null
                                        },
                                        size = 42.dp,
                                        contentDescription = "切换校区",
                                    ) {
                                        Text(
                                            text = campusId.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = iris.ink,
                                            modifier = Modifier.align(Alignment.Center),
                                        )
                                    }
                                    LiquidCircleButton(
                                        onClick = {
                                            val entries = MapCameraMode.entries
                                            cameraMode = entries[(cameraMode.ordinal + 1) % entries.size]
                                        },
                                        size = 42.dp,
                                        contentDescription = "切换 2.5D / 3D / 2D 视角",
                                    ) {
                                        Text(
                                            text = cameraMode.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = iris.ink,
                                            modifier = Modifier.align(Alignment.Center),
                                        )
                                    }
                                    LiquidCircleButton(
                                        onClick = { triggerLocateUser() },
                                        size = 42.dp,
                                        contentDescription = "定位我在校园中的位置",
                                    ) {
                                        Icon(Icons.Outlined.LocationOn, null, tint = iris.ink, modifier = Modifier.align(Alignment.Center).size(19.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Map Dock (legacy home-map-dock): selected building card OR POI capsules + compact swipe-up pill
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = bottomPadding + 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val poi = selectedPoi
                        if (poi != null) {
                            IrisCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(iris.irisTint)
                                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                                            ) {
                                                Text(
                                                    text = "${poi.campusId.shortLabel}校区 · ${CampusMapCatalog.categoryLabels[poi.category] ?: "校园地点"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = iris.iris,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            Text(
                                                text = poi.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = iris.ink,
                                            )
                                        }
                                        LiquidCircleButton(onClick = { selectedPoi = null }, contentDescription = "关闭") {
                                            Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                                        }
                                    }
                                    val buildingTip = poi.desc.ifBlank { CampusMapCatalog.getBuildingGuideTip(poi.name) }
                                    if (buildingTip.isNotBlank()) {
                                        Text(
                                            text = buildingTip,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = iris.body,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        if (poi.category in setOf("teaching", "lab", "library")) {
                                            LiquidButton(
                                                text = "查空教室",
                                                onClick = { onOpenClassroomsForBuilding("${poi.campusId.shortLabel}校区", poi.name) },
                                                modifier = Modifier.weight(1f),
                                                height = 40.dp,
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                            )
                                        } else {
                                            LiquidButton(
                                                text = "打开课表",
                                                onClick = onOpenSchedule,
                                                modifier = Modifier.weight(1f),
                                                primary = false,
                                                height = 40.dp,
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                            )
                                        }
                                        LiquidButton(
                                            text = "高德导航",
                                            onClick = { openWalkingNavigation(context, poi, preferBaidu = false) },
                                            modifier = Modifier.weight(1f),
                                            primary = false,
                                            height = 40.dp,
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                        )
                                        LiquidButton(
                                            text = "百度",
                                            onClick = { openWalkingNavigation(context, poi, preferBaidu = true) },
                                            primary = false,
                                            height = 40.dp,
                                            contentPadding = PaddingValues(horizontal = 14.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            // Unclipped staggered spring pop-up POI dock (zero rectangular shadow clipping!)
                            val activeCategory = expandedPoiCategory
                            val dockExpandProgress by animateFloatAsState(
                                targetValue = if (poiDockExpanded) 1f else 0f,
                                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                                label = "poiDockExpand",
                            )
                            val toggleRotation by animateFloatAsState(
                                targetValue = if (poiDockExpanded) 180f else 0f,
                                animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium),
                                label = "poiDockToggleRot",
                            )
                            // 底部同基线布局：^ 卡片居中贴底，快捷入口胶囊与展开列表靠右下角贴齐，视觉更稳重和谐
                            Box(modifier = Modifier.fillMaxWidth()) {
                                // 简洁克制的磨砂上滑胶囊（仅胶囊自身响应上滑手势，避免拖动地图误触）
                                Surface(
                                    onClick = { sheetOpen = true },
                                    shape = CircleShape,
                                    color = if (dark) Color(0xCC1E1E24) else Color(0xE8FFFFFF),
                                    contentColor = iris.ink,
                                    shadowElevation = 6.dp,
                                    border = androidx.compose.foundation.BorderStroke(
                                        0.6.dp,
                                        if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f),
                                    ),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .pointerInput(closedTopPx, openThresholdPx) {
                                            val velocityTracker = VelocityTracker()
                                            var totalDrag = 0f
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    velocityTracker.resetTracking()
                                                    totalDrag = 0f
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                    totalDrag += dragAmount
                                                    if (totalDrag < 0f) {
                                                        change.consume()
                                                        scope.launch {
                                                            sheetOffset.snapTo((closedTopPx + totalDrag).coerceIn(openTopPx, closedTopPx))
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    val vy = velocityTracker.calculateVelocity().y
                                                    if (totalDrag < -openThresholdPx || vy < -420f) {
                                                        settleSheet(open = true, initialVelocity = vy)
                                                    } else {
                                                        settleSheet(open = false, initialVelocity = vy)
                                                    }
                                                },
                                                onDragCancel = {
                                                    settleSheet(open = sheetOpen)
                                                },
                                            )
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowUp, null, tint = iris.ink.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
                                        Text(
                                            text = "卡片",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = iris.ink.copy(alpha = 0.88f),
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.align(Alignment.BottomEnd),
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                if (poiDockExpanded || dockExpandProgress > 0.01f) {
                                    AnimatedContent(
                                        targetState = activeCategory,
                                        transitionSpec = {
                                            (fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                                                scaleIn(
                                                    initialScale = 0.92f,
                                                    transformOrigin = TransformOrigin(1f, 1f),
                                                    animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium),
                                                )) togetherWith
                                                (fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                                                    scaleOut(
                                                        targetScale = 0.92f,
                                                        transformOrigin = TransformOrigin(1f, 1f),
                                                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
                                                    )) using SizeTransform(clip = false)
                                        },
                                        contentAlignment = Alignment.BottomEnd,
                                        label = "poiCategorySwitch",
                                    ) { cat ->
                                        when (cat) {
                                            PoiDockCategory.EXPRESS -> {
                                                Box(
                                                    modifier = Modifier.graphicsLayer {
                                                        clip = false
                                                        val p = dockExpandProgress.coerceIn(0f, 1f)
                                                        alpha = p
                                                        translationY = (1f - p) * 18.dp.toPx()
                                                        val s = 0.90f + 0.10f * p
                                                        scaleX = s
                                                        scaleY = s
                                                        transformOrigin = TransformOrigin(1f, 1f)
                                                    },
                                                ) {
                                                    HomeExpandedPoiCapsule(
                                                        items = expressPois,
                                                        onBack = { expandedPoiCategory = null },
                                                        onSelect = { item ->
                                                            selectedPoi = item
                                                            expandedPoiCategory = null
                                                        },
                                                    )
                                                }
                                            }
                                            PoiDockCategory.BATH -> {
                                                Box(
                                                    modifier = Modifier.graphicsLayer {
                                                        clip = false
                                                        val p = dockExpandProgress.coerceIn(0f, 1f)
                                                        alpha = p
                                                        translationY = (1f - p) * 18.dp.toPx()
                                                        val s = 0.90f + 0.10f * p
                                                        scaleX = s
                                                        scaleY = s
                                                        transformOrigin = TransformOrigin(1f, 1f)
                                                    },
                                                ) {
                                                    HomeExpandedPoiCapsule(
                                                        items = bathPois,
                                                        onBack = { expandedPoiCategory = null },
                                                        onSelect = { item ->
                                                            selectedPoi = item
                                                            expandedPoiCategory = null
                                                        },
                                                    )
                                                }
                                            }
                                            PoiDockCategory.CHARGER -> {
                                                Box(
                                                    modifier = Modifier.graphicsLayer {
                                                        clip = false
                                                        val p = dockExpandProgress.coerceIn(0f, 1f)
                                                        alpha = p
                                                        translationY = (1f - p) * 18.dp.toPx()
                                                        val s = 0.90f + 0.10f * p
                                                        scaleX = s
                                                        scaleY = s
                                                        transformOrigin = TransformOrigin(1f, 1f)
                                                    },
                                                ) {
                                                    HomeExpandedPoiCapsule(
                                                        items = chargerAreaPois,
                                                        onBack = { expandedPoiCategory = null },
                                                        onSelect = { item ->
                                                            selectedPoi = item
                                                            expandedPoiCategory = null
                                                        },
                                                        moreLabel = "全部 ›",
                                                        onMore = {
                                                            expandedPoiCategory = null
                                                            onOpenChargers()
                                                        },
                                                    )
                                                }
                                            }
                                            null -> {
                                                // Bottom-to-top staggered spring pop-up (index 0 = bottommost nearest toggle)
                                                @Composable
                                                fun StaggeredPoiItem(
                                                    staggerFromBottom: Int,
                                                    content: @Composable () -> Unit,
                                                ) {
                                                    val delayFrac = staggerFromBottom * 0.08f
                                                    val p = ((dockExpandProgress - delayFrac) / (1f - delayFrac).coerceAtLeast(0.2f))
                                                        .coerceIn(0f, 1f)
                                                    Box(
                                                        modifier = Modifier.graphicsLayer {
                                                            clip = false
                                                            alpha = p
                                                            translationY = (1f - p) * (16.dp.toPx() + staggerFromBottom * 6.dp.toPx())
                                                            val s = 0.84f + 0.16f * p
                                                            scaleX = s
                                                            scaleY = s
                                                            transformOrigin = TransformOrigin(1f, 0.85f)
                                                        },
                                                    ) {
                                                        content()
                                                    }
                                                }

                                                Column(
                                                    horizontalAlignment = Alignment.End,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    StaggeredPoiItem(staggerFromBottom = 4) {
                                                        HomePoiCapsule(
                                                            label = "取件",
                                                            icon = Icons.Outlined.QrCode2,
                                                            accent = iris.hueApricot,
                                                            onClick = { fastCodeOpen = true },
                                                        )
                                                    }
                                                    if (expressPois.isNotEmpty()) {
                                                        StaggeredPoiItem(staggerFromBottom = 3) {
                                                            HomePoiCapsule(
                                                                label = "快递",
                                                                icon = Icons.Outlined.LocationOn,
                                                                accent = iris.hueApricot,
                                                                onClick = { expandedPoiCategory = PoiDockCategory.EXPRESS },
                                                            )
                                                        }
                                                    }
                                                    if (bathPois.isNotEmpty()) {
                                                        StaggeredPoiItem(staggerFromBottom = 2) {
                                                            HomePoiCapsule(
                                                                label = "澡堂",
                                                                icon = Icons.Outlined.WbSunny,
                                                                accent = iris.hueBlue,
                                                                onClick = { expandedPoiCategory = PoiDockCategory.BATH },
                                                            )
                                                        }
                                                    }
                                                    StaggeredPoiItem(staggerFromBottom = 1) {
                                                        HomePoiCapsule(
                                                            label = "空教室",
                                                            icon = Icons.Outlined.GridView,
                                                            accent = iris.hueBlue,
                                                            onClick = onOpenClassrooms,
                                                        )
                                                    }
                                                    StaggeredPoiItem(staggerFromBottom = 0) {
                                                        HomePoiCapsule(
                                                            label = "充电桩",
                                                            icon = Icons.Outlined.Bolt,
                                                            accent = iris.hueTeal,
                                                            onClick = {
                                                                if (chargerAreaPois.isNotEmpty()) {
                                                                    expandedPoiCategory = PoiDockCategory.CHARGER
                                                                } else {
                                                                    onOpenChargers()
                                                                }
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                LiquidCircleButton(
                                    onClick = {
                                        if (poiDockExpanded) expandedPoiCategory = null
                                        poiDockExpanded = !poiDockExpanded
                                    },
                                    size = 42.dp,
                                    contentDescription = if (poiDockExpanded) "收起地图快捷入口" else "展开地图快捷入口",
                                ) {
                                    Icon(
                                        imageVector = if (poiDockExpanded) Icons.Outlined.Close else Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = iris.ink,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(20.dp)
                                            .graphicsLayer { rotationZ = if (poiDockExpanded) 0f else toggleRotation },
                                    )
                                }
                            }
                            }
                        }
                    }
                }
            }
        }

        // 3. Full-Screen Legacy Iris Keepsake Card Sheet (slides smoothly over the 3D map)
        if (sheetOpen || sheetOffset.value < totalHeightPx) {
            val sheetShape = RoundedCornerShape(topStart = IrisDimens.RadiusSheet, topEnd = IrisDimens.RadiusSheet)
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, sheetOffset.value.roundToInt()) }
                    .shadow(
                        elevation = 20.dp,
                        shape = sheetShape,
                        clip = false,
                        ambientColor = if (dark) Color.Black.copy(alpha = 0.55f) else Color(0xFF5A3E8C).copy(alpha = 0.16f),
                    ),
                shape = sheetShape,
                color = iris.ground,
                contentColor = iris.ink,
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .nestedScroll(drawerPullDownConnection),
                ) {
                    // Drag handle to pull down back to 3D map (supports both tap and velocity drag)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(closedTopPx, closeThresholdPx) {
                                val velocityTracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = { velocityTracker.resetTracking() },
                                    onVerticalDrag = { change, dragAmount ->
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                        val next = (sheetOffset.value + dragAmount).coerceIn(0f, closedTopPx)
                                        scope.launch { sheetOffset.snapTo(next) }
                                    },
                                    onDragEnd = {
                                        val vy = velocityTracker.calculateVelocity().y
                                        if (sheetOffset.value > closeThresholdPx || vy > 420f) {
                                            settleSheet(open = false, initialVelocity = vy)
                                        } else {
                                            settleSheet(open = true, initialVelocity = vy)
                                        }
                                    },
                                    onDragCancel = {
                                        settleSheet(open = sheetOpen)
                                    },
                                )
                            }
                            .clickable { settleSheet(open = false) }
                            .padding(top = 10.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 38.dp, height = 4.dp)
                                .clip(CircleShape)
                                .background(iris.faint.copy(alpha = 0.7f)),
                        )
                    }

                    drawerState.SaveableStateProvider("home-drawer") {
                        HomeDrawerContent(
                            data = data,
                            chaoxingSummary = chaoxingSummary,
                            chargerSnapshot = chargerSnapshot,
                            today = today,
                            now = now,
                            week = week,
                            signedIn = signedIn,
                            busy = busy,
                            refreshing = refreshing,
                            canRefresh = canRefresh,
                            todayClasses = todayClasses,
                            nextSlot = nextSlot,
                            nextExam = nextExam,
                            powerTab = powerTab,
                            onPowerTabChange = { powerTab = it },
                            bottomPadding = bottomPadding,
                            onCloseSheet = { sheetOpen = false },
                            onRefresh = onRefresh,
                            onLogin = onLogin,
                            onOpenSchedule = onOpenSchedule,
                            onOpenExams = onOpenExams,
                            onOpenFitness = onOpenFitness,
                            onOpenFood = onOpenFood,
                            onOpenParcels = onOpenParcels,
                            onOpenUjing = onOpenUjing,
                            onOpenMentors = onOpenMentors,
                            onOpenAssistant = onOpenAssistant,
                            onOpenNotices = onOpenNotices,
                            onOpenElectricity = onOpenElectricity,
                            onOpenClassrooms = onOpenClassrooms,
                            onOpenClassroomsForBuilding = onOpenClassroomsForBuilding,
                            onOpenChargers = onOpenChargers,
                            onOpenChaoxing = onOpenChaoxing,
                            onOpenGrades = onOpenGrades,
                            onOpenElectives = onOpenElectives,
                            onOpenEvaluation = onOpenEvaluation,
                            onOpenHekehui = onOpenHekehui,
                            onOpenGuide = onOpenGuide,
                            onOpenQuickCode = { fastCodeOpen = true },
                            campusShortLabel = campusId.shortLabel,
                            loadSchoolServices = true,
                        )
                    }
                }
            }
        }

        if (fastCodeOpen) {
            FastCodeDialog(onDismiss = { fastCodeOpen = false })
        }
    }
}

@Composable
private fun HomeExpandedPoiCapsule(
    items: List<CampusBuildingPoi>,
    onBack: () -> Unit,
    onSelect: (CampusBuildingPoi) -> Unit,
    moreLabel: String? = null,
    onMore: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    LiquidPill(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LiquidCircleButton(
                onClick = onBack,
                size = 32.dp,
                contentDescription = "返回",
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, Modifier.align(Alignment.Center), tint = iris.ink)
            }
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.forEach { item ->
                    LiquidChip(
                        text = item.name.replace("快递点", "").replace("充电桩区", ""),
                        selected = false,
                        onClick = { onSelect(item) },
                    )
                }
                if (moreLabel != null && onMore != null) {
                    LiquidChip(
                        text = moreLabel,
                        selected = false,
                        onClick = onMore,
                        accentColor = iris.iris,
                    )
                }
            }
        }
    }
}

@Suppress("MissingPermission")
private fun readBestLastKnownLocation(context: Context): Location? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
    var best: Location? = null
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
        if (best == null || loc.accuracy < best.accuracy) best = loc
    }
    return best
}

private val htmlTagPattern = Regex("<[^>]+>")
internal fun stripHtmlTags(raw: String): String = raw.replace(htmlTagPattern, " ").replace(Regex("\\s+"), " ").trim()

@Composable
private fun HomePoiCapsule(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    LiquidPill(onClick = onClick) {
        Row(
            modifier = Modifier.padding(start = 8.dp, top = 7.dp, end = 12.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = iris.ink,
            )
        }
    }
}

