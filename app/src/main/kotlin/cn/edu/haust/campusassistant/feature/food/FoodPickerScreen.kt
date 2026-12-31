package cn.edu.haust.campusassistant.feature.food

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.DarkIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidPill
import cn.edu.haust.campusassistant.core.designsystem.LocalIrisPalette
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.core.designsystem.SleepDownMotionSpecs
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.scraper.campusmap.MapCampusId
import com.itos.coui.shape.CouiShape
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal enum class FoodTab(val label: String) {
    All("全部"), Canteen("食堂"), Nearby("校外"), Extra("外卖饮"), Favorites("我的收藏")
}

internal enum class FoodCampusScope(val label: String, val campus: MapCampusId?) {
    XIYUAN("西苑校区", MapCampusId.XIYUAN),
    KAIYUAN("开元校区", MapCampusId.KAIYUAN),
    ALL("全校", null),
}

private const val MaxWheelSlices = 8
private const val FullTurn = 360f
private val WheelSpinEasing = CubicBezierEasing(1f / 3f, 1f, 2f / 3f, 1f)

internal fun foodFiltersFor(tab: FoodTab, scope: FoodCampusScope): List<String> = when (tab) {
    FoodTab.Canteen -> when (scope) {
        FoodCampusScope.XIYUAN -> listOf("全部西苑食堂")
        FoodCampusScope.KAIYUAN -> listOf("全部开元食堂", "嘉园", "菁园", "乾园")
        FoodCampusScope.ALL -> listOf("全部食堂", "嘉园", "菁园", "乾园", "西苑")
    }
    FoodTab.Nearby -> when (scope) {
        FoodCampusScope.XIYUAN -> listOf("西苑及洛阳周边", "涧西/万达", "老城/西工", "洛阳周边", "宝藏待探")
        FoodCampusScope.KAIYUAN -> listOf("全部开元校外", "龙翔街", "洛宜路", "学子街", "泉舜/正大", "宝藏待探")
        FoodCampusScope.ALL -> listOf("全部校外", "龙翔街", "洛宜路", "学子街", "泉舜/正大", "涧西/万达", "宝藏待探")
    }
    FoodTab.Extra -> listOf("全部", "外卖", "奶茶", "冰品甜点", "宿舍料理", "减脂/猎奇")
    else -> emptyList()
}

internal fun FoodSpot.matchesScope(scope: FoodCampusScope): Boolean {
    val target = scope.campus ?: return true
    val inferred = inferredCampus()
    return inferred == null || inferred == target
}

internal fun FoodSpot.matchesFilter(tab: FoodTab, scope: FoodCampusScope, filter: Int, favorites: Set<String>): Boolean {
    if (tab != FoodTab.Favorites && !matchesScope(scope)) return false
    val location = "$name $canteen $address"
    val labels = foodFiltersFor(tab, scope)
    val chosenLabel = labels.getOrNull(filter).orEmpty()
    return when (tab) {
        FoodTab.All -> true
        FoodTab.Favorites -> id in favorites
        FoodTab.Canteen -> category == "canteen" &&
            (filter == 0 || chosenLabel.isBlank() || chosenLabel in location)
        FoodTab.Nearby -> category in setOf("offcampus", "wishlist") && when {
            filter == 0 -> true
            chosenLabel == "泉舜/正大" -> "泉舜" in location || "正大" in location
            chosenLabel == "涧西/万达" -> "涧西" in location || "万达" in location || "青滇路" in location
            chosenLabel == "老城/西工" -> "老城" in location || "西工" in location || "十字街" in location
            chosenLabel == "宝藏待探" -> category == "wishlist"
            else -> chosenLabel in location
        }
        FoodTab.Extra -> when (filter) {
            1 -> category == "delivery"
            2 -> category == "drink"
            3 -> category == "dessert"
            4 -> category == "diy"
            5 -> category in setOf("fitness", "quirky")
            else -> category !in setOf("canteen", "offcampus", "wishlist")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodPickerScreen(
    onBack: () -> Unit,
    onLocateBuilding: (campus: String?, building: String) -> Unit,
    selectedCampus: MapCampusId = MapCampusId.XIYUAN,
    onSelectCampus: ((MapCampusId) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember(context) { context.getSharedPreferences("haust_native_food_v1", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf(emptyList<FoodSpot>()) }
    var custom by remember { mutableStateOf(emptyList<FoodSpot>()) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()) }
    var blocked by remember { mutableStateOf(prefs.getStringSet("blocked", emptySet()).orEmpty().toSet()) }
    var campusScope by rememberSaveable(selectedCampus) {
        mutableStateOf(if (selectedCampus == MapCampusId.XIYUAN) FoodCampusScope.XIYUAN else FoodCampusScope.KAIYUAN)
    }
    var tab by rememberSaveable { mutableStateOf(FoodTab.All) }
    var favoritesMode by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var listMode by rememberSaveable { mutableStateOf(false) }
    var mildOnly by rememberSaveable { mutableStateOf(false) }
    var showBlocked by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var lastSyncOnline by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(true) }
    var submitting by rememberSaveable { mutableStateOf(false) }
    var current by remember { mutableStateOf<FoodSpot?>(null) }
    var rolling by remember { mutableStateOf(false) }
    var wheelSeed by remember { mutableIntStateOf(0) }
    val wheelRotation = remember { Animatable(0f) }
    val pointerTick = remember { mutableIntStateOf(0) }
    var spinningSlices by remember { mutableStateOf<List<FoodSpot>?>(null) }
    var details by remember { mutableStateOf<FoodSpot?>(null) }
    var lightbox by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        catalog = loadFoodCatalog(prefs)
        custom = loadPrivateDishes(prefs)
        val online = syncFoodCatalog(prefs, force = false)
        if (!online.isNullOrEmpty()) catalog = online
        lastSyncOnline = !online.isNullOrEmpty()
        syncing = false
    }

    val allItems = remember(catalog, custom) {
        val official = catalog.mapTo(hashSetOf()) { it.name.trim() to it.canteen.trim() }
        custom.filterNot { it.name.trim() to it.canteen.trim() in official } + catalog
    }
    val activeTab = if (favoritesMode) FoodTab.Favorites else tab
    val showingList = listMode || favoritesMode
    val activeFilterLabels = remember(activeTab, campusScope) { foodFiltersFor(activeTab, campusScope) }
    val safeFilter = filter.coerceIn(0, (activeFilterLabels.lastIndex).coerceAtLeast(0))
    val pool = remember(allItems, blocked, favorites, activeTab, campusScope, safeFilter, mildOnly, query, showingList) {
        allItems.filter { dish ->
            dish.id !in blocked && (!mildOnly || dish.spicy != "spicy") &&
                dish.matchesFilter(activeTab, campusScope, safeFilter, favorites) &&
                (!showingList || "${dish.name} ${dish.canteen} ${dish.address} ${dish.note} ${dish.menu.joinToString()}"
                    .contains(query.trim(), ignoreCase = true))
        }
    }
    val loadedSlices = remember(pool, wheelSeed) { pool.shuffled().take(MaxWheelSlices) }
    val wheelSlices = spinningSlices ?: loadedSlices

    fun favorite(dish: FoodSpot) {
        val added = dish.id !in favorites
        favorites = if (added) favorites + dish.id else favorites - dish.id
        prefs.edit().putStringSet("favorites", favorites).apply()
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun closeDetails() {
        details = null
        spinningSlices = null
    }

    fun block(dish: FoodSpot) {
        blocked = if (dish.id in blocked) blocked - dish.id else blocked + dish.id
        prefs.edit().putStringSet("blocked", blocked).apply()
        if (current?.id == dish.id) current = null
        if (blocked.isEmpty()) showBlocked = false
        closeDetails()
    }

    fun draw() {
        val slices = spinningSlices ?: loadedSlices
        if (rolling || slices.isEmpty() || showingList || submitting || details != null || lightbox != null) return
        val eligible = slices.indices.filter { slices[it].id != current?.id }
        val winnerIndex = if (eligible.isEmpty()) slices.indices.random() else eligible.random()
        val sliceAngle = FullTurn / slices.size
        val winnerCenter = if (slices.size == 1) 0f else (winnerIndex + 0.5f) * sliceAngle
        val jitter = if (slices.size == 1) 0f else (Random.nextFloat() - 0.5f) * sliceAngle * 0.45f
        val startAngle = wheelRotation.value % FullTurn
        val distanceToWinner = (2 * FullTurn - winnerCenter - jitter - startAngle) % FullTurn
        val targetAngle = startAngle + Random.nextInt(5, 7) * FullTurn + distanceToWinner
        spinningSlices = slices
        rolling = true
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        scope.launch {
            try {
                wheelRotation.snapTo(startAngle)
                var lastTick = (startAngle / sliceAngle).toInt()
                wheelRotation.animateTo(targetAngle, tween(3200, easing = WheelSpinEasing)) {
                    val tick = (value / sliceAngle).toInt()
                    if (tick != lastTick) {
                        lastTick = tick
                        pointerTick.intValue++
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                current = slices[winnerIndex]
                details = current
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            } finally {
                rolling = false
                if (details == null) spinningSlices = null
            }
        }
    }

    ShakeToDraw(!showingList && !submitting && details == null && lightbox == null) { draw() }

    LiquidDetailScaffold(
        title = "今天吃什么",
        subtitle = "${campusScope.label} · ${activeTab.label} · ${pool.size} 家候选",
        onBack = onBack,
        modifier = modifier,
        actions = {
            LiquidPill(onClick = { if (!rolling) submitting = true }) {
                Row(
                    Modifier.height(38.dp).padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(15.dp))
                    Text("投稿美食", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            FoodHeart(
                favorite = favoritesMode,
                onFavorite = {
                    if (!rolling) {
                        favoritesMode = !favoritesMode
                        showBlocked = false
                    }
                },
                description = if (favoritesMode) "退出我的收藏" else "查看我的收藏",
            )
        },
        floatingBottom = if (showingList) null else ({
            LiquidButton(
                text = if (rolling) "转盘正在旋转…" else if (current == null) "开始转盘" else "再转一次",
                onClick = ::draw,
                enabled = wheelSlices.isNotEmpty() && !rolling,
                loading = rolling,
                height = 54.dp,
                shape = CouiShape(20.dp, 2.5f),
                floating = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }),
    ) { insets ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().hapticOverscroll()
                    .then(if (showingList) Modifier.navigationBarsPadding() else Modifier),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = insets.calculateTopPadding() + 8.dp,
                    bottom = insets.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!favoritesMode) FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FoodCampusScope.entries.forEach { option ->
                                LiquidChip(
                                    text = option.label,
                                    selected = campusScope == option,
                                    onClick = {
                                        if (!rolling && campusScope != option) {
                                            campusScope = option
                                            filter = 0
                                            current = null
                                            option.campus?.let { onSelectCampus?.invoke(it) }
                                        }
                                    },
                                )
                            }
                        }
                        if (!favoritesMode) FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FoodTab.entries.filter { it != FoodTab.Favorites }.forEach { option ->
                                LiquidChip(
                                    text = option.label,
                                    selected = tab == option,
                                    onClick = {
                                        if (!rolling && tab != option) {
                                            tab = option
                                            filter = 0
                                            current = null
                                            showBlocked = false
                                        }
                                    },
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            activeFilterLabels.forEachIndexed { index, label ->
                                LiquidChip(text = label, selected = safeFilter == index, onClick = {
                                    if (!rolling && safeFilter != index) {
                                        filter = index
                                        current = null
                                    }
                                })
                            }
                            LiquidChip(text = "不吃辣", selected = mildOnly, onClick = {
                                if (!rolling) {
                                    mildOnly = !mildOnly
                                    current = null
                                }
                            })
                        }
                    }
                }
                item("mode") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (favoritesMode) "我的收藏" else if (showingList) "美食榜单" else "幸运抽签",
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (syncing) "正在同步目录…" else if (lastSyncOnline) "美食目录已同步" else "正在使用本地目录",
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.body,
                            )
                        }
                        if (!favoritesMode) LiquidButton(
                            text = if (showingList) "回转盘" else "全部榜单",
                            onClick = { listMode = !listMode }, enabled = !rolling, primary = false,
                            contentPadding = PaddingValues(horizontal = 11.dp), height = 38.dp,
                        )
                        LiquidCircleButton(
                            contentDescription = "刷新美食目录",
                            onClick = {
                                if (!syncing && !rolling) {
                                    syncing = true
                                    scope.launch {
                                        try {
                                            val refreshed = syncFoodCatalog(prefs, force = true)
                                            lastSyncOnline = !refreshed.isNullOrEmpty()
                                            if (!refreshed.isNullOrEmpty()) catalog = refreshed
                                        } finally {
                                            syncing = false
                                        }
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.align(Alignment.Center).size(18.dp))
                        }
                    }
                }
                if (!showingList) {
                    item("wheel") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            FoodRoulette(
                                dishes = wheelSlices,
                                poolSize = pool.size,
                                rolling = rolling,
                                rotation = { wheelRotation.value },
                                pointerTick = { pointerTick.intValue },
                                onSpin = ::draw,
                                onShuffle = {
                                    current = null
                                    wheelSeed++
                                },
                            )
                            current?.takeUnless { rolling }?.let { dish ->
                                LiquidButton(
                                    text = "查看抽中美食 · ${dish.name}", onClick = { details = dish },
                                    modifier = Modifier.fillMaxWidth(), height = 42.dp, primary = false,
                                )
                            }
                        }
                    }
                } else {
                    item("search") {
                        OutlinedTextField(
                            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("搜索店名、区域或推荐菜") }, shape = CouiShape(16.dp, 2.5f),
                        )
                    }
                    if (pool.isEmpty()) item("empty") {
                        Text(if (favoritesMode && favorites.isEmpty()) "点亮爱心，把喜欢的美食收进这里。" else "当前筛选下没有美食。", color = iris.grey)
                    }
                    items(pool, key = { it.id }) { dish ->
                        val target = dish.mapTarget()
                        DishRow(
                            dish, dish.id in favorites, onOpen = { details = dish }, onFavorite = { favorite(dish) },
                            onPhoto = { lightbox = dish.photos to 0 },
                            onLocate = target?.let { { onLocateBuilding(it.campus, it.building) } },
                        )
                    }
                }
                if (showingList && blocked.isNotEmpty()) {
                    item("blocked") {
                        LiquidButton(
                            text = if (showBlocked) "收起屏蔽名单" else "管理已屏蔽美食（${blocked.size}）",
                            onClick = { showBlocked = !showBlocked }, primary = false,
                        )
                    }
                    if (showBlocked) items(allItems.filter { it.id in blocked }, key = { "blocked-${it.id}" }) { dish ->
                        IrisCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(dish.name, Modifier.weight(1f))
                                LiquidButton(text = "恢复", onClick = { block(dish) }, primary = false, height = 38.dp)
                            }
                        }
                    }
                }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding())
                    .then(if (showingList) Modifier.navigationBarsPadding() else Modifier),
            )
        }
    }

    if (submitting) FoodSubmissionSheet(
        defaultCampus = campusScope.campus ?: selectedCampus,
        onClose = { submitting = false },
        onStore = { dish ->
            run {
                val next = listOf(dish) + custom.filterNot { it.id == dish.id }
                savePrivateDishes(prefs, next)
                custom = next
            }
        },
        onDone = { message ->
            submitting = false
            scope.launch { snackbar.showSnackbar(message) }
        },
    )
    details?.let { dish ->
        val target = dish.mapTarget()
        FoodDetails(dish, dish.id in favorites, onClose = ::closeDetails, onFavorite = { favorite(dish) },
            onBlock = { block(dish) }, onPhoto = { lightbox = dish.photos to it },
            onLocate = target?.let {
                {
                    closeDetails()
                    onLocateBuilding(it.campus, it.building)
                }
            },
            onSpinAgain = if (!showingList && current?.id == dish.id && loadedSlices.isNotEmpty()) ({
                closeDetails()
                draw()
            }) else null,
            onDelete = if (dish.id.startsWith("custom-")) ({
                val next = custom.filterNot { it.id == dish.id }
                closeDetails()
                if (current?.id == dish.id) current = null
                if (dish.id in favorites) favorite(dish)
                scope.launch { savePrivateDishes(prefs, next); custom = next }
            }) else null)
    }
    lightbox?.let { (photos, index) -> FoodLightbox(photos, index) { lightbox = null } }
}

private val LightWheelSlices = listOf(
    Color(0xFFFDD38B), Color(0xFFF6AECF), Color(0xFFC7CDFF), Color(0xFFAEE7C2),
    Color(0xFFFFBA8E), Color(0xFFA8DDEF), Color(0xFFDDBDF8), Color(0xFFFFB2B7),
)
private val DarkWheelSlices = listOf(
    Color(0xFF66481D), Color(0xFF67324C), Color(0xFF424979), Color(0xFF285747),
    Color(0xFF6A3E2B), Color(0xFF285568), Color(0xFF523964), Color(0xFF6B333B),
)
private val WheelPointerAccent = Color(0xFFC8463F)

@Composable
private fun FoodRoulette(
    dishes: List<FoodSpot>,
    poolSize: Int,
    rolling: Boolean,
    rotation: () -> Float,
    pointerTick: () -> Int,
    onSpin: () -> Unit,
    onShuffle: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val shape = CouiShape(20.dp, 2.5f)
    LiquidGlassCard(Modifier.fillMaxWidth(), shape = shape) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (dishes.isEmpty()) {
                Text(
                    "这个分类暂时没有候选", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = iris.ink,
                    modifier = Modifier.padding(top = 22.dp),
                )
                Text("换个分类或关闭「不吃辣」", color = iris.body, modifier = Modifier.padding(bottom = 22.dp))
                return@Column
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("已装填 ${dishes.size} / $poolSize 家候选", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = iris.body)
                if (poolSize > dishes.size) {
                    LiquidButton(text = "换一批", onClick = onShuffle, enabled = !rolling, primary = false, height = 36.dp)
                }
            }
            Box(
                Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val radius = size.minDimension / 2f - 3.dp.toPx()
                    drawCircle(Brush.sweepGradient(listOf(iris.outline, iris.card, iris.outline), center), radius)
                    drawCircle(iris.outline, radius, style = Stroke(1.dp.toPx()))
                    repeat(24) { index ->
                        val angle = index * 2 * PI / 24
                        val rimPosition = center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (radius - 4.dp.toPx())
                        drawCircle(if (index % 2 == 0) Color(0xFFF1AA65) else iris.card, 1.5.dp.toPx(), rimPosition)
                    }
                }
                FoodWheelRotor(
                    dishes, rotation,
                    Modifier.matchParentSize().then(if (rolling) Modifier.preferredFrameRate(120f) else Modifier),
                )
                FoodWheelPointer(pointerTick, Modifier.align(Alignment.TopCenter))
                LiquidButton(
                    text = if (rolling) "转动中" else "开吃",
                    onClick = onSpin,
                    enabled = !rolling,
                    height = 66.dp,
                    modifier = Modifier.size(66.dp),
                    accentColor = WheelPointerAccent,
                    contentPadding = PaddingValues(0.dp),
                )
            }
            Text(
                if (rolling) "等转盘停下" else "摇一摇手机，也能转盘",
                style = MaterialTheme.typography.bodySmall, color = iris.body, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FoodWheelRotor(dishes: List<FoodSpot>, rotation: () -> Float, modifier: Modifier = Modifier) {
    val dark = LocalIsDarkTheme.current
    val iris = IrisKeepsake.palette
    val colors = if (dark) DarkWheelSlices else LightWheelSlices
    val labelColor = if (dark) Color(0xFFF8F5F5) else Color(0xFF352426)
    val measurer = rememberTextMeasurer(cacheSize = MaxWheelSlices)
    Box(
        modifier
            .semantics { contentDescription = dishes.joinToString("、", prefix = "转盘候选：") { it.name } }
            .graphicsLayer { rotationZ = rotation() }
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension / 2f - 12.dp.toPx()
                val hubClearance = 40.dp.toPx()
                val labelRadius = (hubClearance + radius - 5.dp.toPx()) / 2f
                val diameter = Size(radius * 2, radius * 2)
                val topLeft = center - Offset(radius, radius)
                val sweep = FullTurn / dishes.size
                val labels = dishes.map {
                    measurer.measure(
                        text = it.name,
                        style = TextStyle(color = labelColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = (radius - hubClearance - 7.dp.toPx()).toInt().coerceAtLeast(1)),
                    )
                }
                onDrawBehind {
                    if (radius <= 0f) return@onDrawBehind
                    dishes.indices.forEach { index ->
                        val start = -90f + index * sweep
                        drawArc(colors[index], start, sweep, useCenter = true, topLeft = topLeft, size = diameter)
                        if (dishes.size > 1) {
                            val radians = start * PI / 180
                            val end = center + Offset(cos(radians).toFloat(), sin(radians).toFloat()) * radius
                            drawLine(iris.card.copy(alpha = 0.60f), center, end, strokeWidth = 1.dp.toPx())
                        }
                    }
                    labels.forEachIndexed { index, label ->
                        val angle = if (dishes.size == 1) -90f else -90f + (index + 0.5f) * sweep
                        val radians = angle * PI / 180
                        val anchor = center + Offset(cos(radians).toFloat(), sin(radians).toFloat()) * labelRadius
                        val tilt = when {
                            dishes.size == 1 -> 0f
                            angle > 90f -> angle - 180f
                            else -> angle
                        }
                        rotate(tilt, pivot = anchor) {
                            drawText(label, topLeft = anchor - Offset(label.size.width / 2f, label.size.height / 2f))
                        }
                    }
                    drawCircle(iris.card.copy(alpha = 0.8f), radius, style = Stroke(1.dp.toPx()))
                }
            },
    )
}

@Composable
private fun FoodWheelPointer(pointerTick: () -> Int, modifier: Modifier = Modifier) {
    val tick = pointerTick()
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        if (tick > 0) {
            tilt.snapTo(-12f)
            tilt.animateTo(0f, SleepDownMotionSpecs.bouncySpring)
        }
    }
    Canvas(
        modifier.size(29.dp, 33.dp).graphicsLayer {
            rotationZ = tilt.value
            transformOrigin = TransformOrigin(0.5f, 0.18f)
        },
    ) {
        val pointer = Path().apply {
            moveTo(2.dp.toPx(), 3.dp.toPx())
            lineTo(size.width - 2.dp.toPx(), 3.dp.toPx())
            lineTo(size.width / 2f, size.height - 4.dp.toPx())
            close()
        }
        drawPath(pointer, WheelPointerAccent)
        drawPath(pointer, Color.White.copy(alpha = 0.84f), style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun ShakeToDraw(enabled: Boolean, onShake: () -> Unit) {
    val manager = LocalContext.current.getSystemService(SensorManager::class.java)
    val action by rememberUpdatedState(onShake)
    val sensor = remember(manager) { manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    LifecycleResumeEffect(enabled, sensor) {
        val listener = object : SensorEventListener {
            private var lastShake = -2200L
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val strength = event.values.sumOf { (it * it).toDouble() }
                val now = SystemClock.elapsedRealtime()
                if (strength >= 32 * 32 && now - lastShake > 2200) {
                    lastShake = now
                    action()
                }
            }
        }
        if (enabled && sensor != null) manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onPauseOrDispose { manager?.unregisterListener(listener) }
    }
}

@Composable
private fun DishRow(
    dish: FoodSpot,
    favorite: Boolean,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onPhoto: () -> Unit,
    onLocate: (() -> Unit)?,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            dish.photos.firstOrNull()?.let { source ->
                FoodPhoto(source, "放大${dish.name}的照片", Modifier.size(64.dp).clip(CouiShape(14.dp)).clickable(onClick = onPhoto))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(dish.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                Text(listOf(dish.canteen.ifBlank { foodCategories[dish.category].orEmpty() }, dish.priceHint).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = iris.grey)
                if (dish.note.isNotBlank()) Text(dish.note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FoodHeart(favorite, onFavorite = onFavorite)
                if (onLocate != null) FoodMapButton(onLocate)
            }
        }
    }
}

@Composable
private fun FoodHeart(
    favorite: Boolean,
    description: String = if (favorite) "取消收藏" else "收藏美食",
    onFavorite: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    LiquidCircleButton(onClick = onFavorite, size = IrisDimens.ControlSize, contentDescription = description) {
        Icon(
            if (favorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            null, Modifier.align(Alignment.Center).size(19.dp),
            tint = if (favorite) iris.iris else iris.body,
        )
    }
}

@Composable
private fun FoodMapButton(onLocate: () -> Unit) {
    LiquidCircleButton(onClick = onLocate, contentDescription = "在 3D 校园地图中查看") {
        Icon(Icons.Outlined.LocationOn, null, Modifier.align(Alignment.Center).size(19.dp), tint = IrisKeepsake.palette.iris)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FoodDetails(
    dish: FoodSpot, favorite: Boolean, onClose: () -> Unit, onFavorite: () -> Unit,
    onBlock: () -> Unit, onPhoto: (Int) -> Unit, onLocate: (() -> Unit)?,
    onSpinAgain: (() -> Unit)?, onDelete: (() -> Unit)?,
) {
    val iris = IrisKeepsake.palette
    val tags = listOfNotNull(
        foodCategories[dish.category],
        dish.priceHint.takeIf(String::isNotBlank),
        when (dish.spicy) {
            "spicy" -> "偏辣"
            "mild" -> "不辣"
            "optional" -> "可选辣度"
            else -> null
        },
    )
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = onSpinAgain != null),
        shape = CouiShape(26.dp, 2.5f),
        containerColor = iris.card,
    ) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            dish.photos.firstOrNull()?.let { source ->
                item {
                    FoodPhoto(
                        source, "放大${dish.name}的照片",
                        Modifier.fillMaxWidth().height(168.dp).clip(CouiShape(18.dp)).clickable { onPhoto(0) },
                    )
                }
                if (dish.photos.size > 1) item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        dish.photos.drop(1).forEachIndexed { index, photo ->
                            FoodPhoto(
                                photo, "放大照片 ${index + 2}",
                                Modifier.size(72.dp, 56.dp).clip(CouiShape(10.dp)).clickable { onPhoto(index + 1) },
                            )
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(dish.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    FoodHeart(favorite, onFavorite = onFavorite)
                }
                val location = listOf(dish.canteen, dish.address).filter(String::isNotBlank).distinct().joinToString(" · ")
                if (location.isNotEmpty()) Text(location, style = MaterialTheme.typography.bodyMedium, color = iris.body)
            }
            if (tags.isNotEmpty()) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach {
                        Text(it, Modifier.background(iris.irisTint, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                            color = iris.ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (onLocate != null || onSpinAgain != null) item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onLocate != null) LiquidButton(
                        text = "3D 地图定位", onClick = onLocate,
                        modifier = Modifier.weight(1f), primary = false, leadingIcon = Icons.Outlined.LocationOn,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                    if (onSpinAgain != null) LiquidButton(
                        text = "再转一次", onClick = onSpinAgain, modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Outlined.Refresh, contentPadding = PaddingValues(horizontal = 8.dp),
                    )
                }
            }
            if (dish.note.isNotBlank()) item { Text(dish.note) }
            if (dish.menu.isNotEmpty()) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dish.menu.forEach {
                        Text(it, Modifier.background(iris.irisTint, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                            color = iris.ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (dish.contributor.isNotBlank()) item { Text("${dish.avatar} ${dish.contributor} 推荐", color = iris.grey) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidButton(
                        text = if (onDelete == null) "屏蔽这道美食" else "屏蔽此私藏",
                        onClick = onBlock, primary = false, modifier = Modifier.weight(1f),
                    )
                    if (onDelete != null) LiquidButton(
                        text = "删除私藏", onClick = onDelete, primary = false,
                        accentColor = iris.hueRose, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FoodPhoto(source: String, description: String, modifier: Modifier, fit: Boolean = false) {
    val iris = IrisKeepsake.palette
    var bitmap by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(source) { mutableStateOf(true) }
    LaunchedEffect(source) {
        bitmap = loadFoodPhoto(source)?.asImageBitmap()
        loading = false
    }
    Box(modifier.background(if (fit) Color.Black else iris.chip), contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> Image(image, description, Modifier.fillMaxSize(), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
            loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else -> Icon(Icons.Outlined.ImageNotSupported, "图片暂不可用", tint = if (fit) Color.White else iris.grey)
        }
    }
}

@Composable
private fun FoodLightbox(photos: List<String>, start: Int, onClose: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(start) }
    var zoom by rememberSaveable(index) { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(
            LocalIrisPalette provides DarkIrisPalette,
            LocalIsDarkTheme provides true,
            LocalLiquidBackdrop provides null,
        ) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1} / ${photos.size}", color = Color.White, modifier = Modifier.padding(start = 12.dp))
                LiquidCircleButton(onClick = onClose, contentDescription = "关闭大图") {
                    Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(20.dp), tint = Color.White)
                }
            }
            Box(Modifier.weight(1f).clip(CouiShape(12.dp)).clickable { zoom = !zoom }, contentAlignment = Alignment.Center) {
                FoodPhoto(photos[index], "美食照片 ${index + 1}", Modifier.fillMaxSize().graphicsLayer {
                    scaleX = if (zoom) 1.65f else 1f
                    scaleY = scaleX
                }, fit = true)
            }
            if (photos.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                LiquidButton(text = "上一张", enabled = index > 0, onClick = { index-- }, primary = false)
                LiquidButton(text = "下一张", enabled = index < photos.lastIndex, onClick = { index++ }, primary = false)
            }
        }
        }
    }
}

