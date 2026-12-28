package cn.edu.haust.campusassistant.feature.map

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidExpandableSearchBar
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalLiquidBackdrop
import cn.edu.haust.campusassistant.core.designsystem.rememberOpticalBackdrop
import cn.edu.haust.scraper.campusmap.CampusBuildingPoi
import cn.edu.haust.scraper.campusmap.CampusMapCatalog
import cn.edu.haust.scraper.campusmap.MapCampusId
import com.kyant.backdrop.backdrops.layerBackdrop
import java.io.ByteArrayInputStream
import org.json.JSONArray
import org.json.JSONObject

private const val MAP_WEB_HOST = "kxm-map.local"
private const val MAP_WEB_ENTRY_URL = "https://$MAP_WEB_HOST/index.html"
private const val MAP_WEB_ASSET_ROOT = "map-web"

internal enum class MapCameraMode(val label: String, val tilt: Double, val bearing: Double) {
    TILT_25D("2.5D", 28.0, 0.0),
    TILT_3D("3D", 56.0, -14.0),
    FLAT_2D("2D", 0.0, 0.0),
}

private fun viewModeFromTilt(tilt: Double): String = when {
    tilt >= 45.0 -> "3d"
    tilt >= 15.0 -> "2.5d"
    else -> "2d"
}

private fun campusIdToJs(campusId: MapCampusId): String = when (campusId) {
    MapCampusId.KAIYUAN -> "kaiyuan"
    MapCampusId.XIYUAN -> "xiyuan"
}

private fun buildMapBridgeStateJson(
    campusId: MapCampusId,
    viewTilt: Double,
    dark: Boolean,
    focusPoi: CampusBuildingPoi?,
    focusCoord: Pair<Double, Double>?,
    focusCoordSeq: Int,
    resetSeq: Int,
): String {
    return JSONObject().apply {
        put("campusId", campusIdToJs(campusId))
        put("viewMode", viewModeFromTilt(viewTilt))
        put("dark", dark)
        put("focusPoiId", focusPoi?.id ?: JSONObject.NULL)
        if (focusPoi != null) {
            put(
                "focusPoi",
                JSONObject().apply {
                    put("id", focusPoi.id)
                    put("name", focusPoi.name)
                    put("category", focusPoi.category)
                    put("height", focusPoi.height)
                    put("lng", focusPoi.lng)
                    put("lat", focusPoi.lat)
                    put("desc", focusPoi.desc)
                    put("badge", focusPoi.badge)
                },
            )
        } else {
            put("focusPoi", JSONObject.NULL)
        }
        if (focusCoord != null) {
            // Kotlin focusCoord is (lat, lng); MapLibre expects [lng, lat]
            put("focusCoord", JSONArray().put(focusCoord.second).put(focusCoord.first))
        } else {
            put("focusCoord", JSONObject.NULL)
        }
        put("focusCoordSeq", focusCoordSeq)
        put("resetSeq", resetSeq)
        put("bottomPaddingPx", if (focusPoi != null) 220 else 120)
    }.toString()
}

private fun mimeTypeAndEncodingForPath(relPath: String): Pair<String, String?> {
    val ext = relPath.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "html", "htm" -> "text/html" to "utf-8"
        "js", "mjs" -> "application/javascript" to "utf-8"
        "css" -> "text/css" to "utf-8"
        "json" -> "application/json" to "utf-8"
        "glb" -> "model/gltf-binary" to null
        "png" -> "image/png" to null
        "svg" -> "image/svg+xml" to "utf-8"
        "wasm" -> "application/wasm" to null
        else -> "application/octet-stream" to null
    }
}

private fun offlineErrorResponse(statusCode: Int, reason: String): WebResourceResponse =
    WebResourceResponse(
        "text/plain",
        "utf-8",
        statusCode,
        reason,
        mapOf("Access-Control-Allow-Origin" to "*"),
        ByteArrayInputStream(ByteArray(0)),
    )

private class OfflineMapAssetWebViewClient(
    private val appContext: Context,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val uri = request?.url ?: return true
        return !(uri.scheme == "https" && uri.host == MAP_WEB_HOST)
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse {
        val uri = request?.url ?: return offlineErrorResponse(403, "Offline Blocked")
        if (uri.scheme != "https" || uri.host != MAP_WEB_HOST) {
            return offlineErrorResponse(403, "Offline Blocked")
        }
        val relPath = (uri.path ?: "/").trimStart('/').ifEmpty { "index.html" }
        if (relPath.contains("..")) {
            return offlineErrorResponse(403, "Invalid Path")
        }
        return runCatching {
            val stream = appContext.assets.open("$MAP_WEB_ASSET_ROOT/$relPath")
            val (mimeType, encoding) = mimeTypeAndEncodingForPath(relPath)
            WebResourceResponse(
                mimeType,
                encoding,
                200,
                "OK",
                mapOf(
                    "Access-Control-Allow-Origin" to "*",
                    "Cache-Control" to "public, max-age=31536000, immutable",
                ),
                stream,
            )
        }.getOrElse {
            offlineErrorResponse(404, "Not Found")
        }
    }
}

private class AndroidMapJsBridge(
    private val mainHandler: Handler,
    private val onReadyCallback: () -> Unit,
    private val onSelectPoiJson: (String) -> Unit,
    private val onTapEmptyCallback: () -> Unit,
) {
    @JavascriptInterface
    fun onReady() {
        mainHandler.post { onReadyCallback() }
    }

    @JavascriptInterface
    fun onSelectPoi(jsonString: String) {
        mainHandler.post { onSelectPoiJson(jsonString) }
    }

    @JavascriptInterface
    fun onTapEmpty() {
        mainHandler.post { onTapEmptyCallback() }
    }
}

/**
 * 1:1 Offline v0.4.3 3D Campus Map powered by KaiyuanMap.tsx + MapLibre GL JS + Three.js PBR GLB models
 * (Kaiyuan V12 & Xiyuan), hosted inside a hardware-accelerated offline WebView while all outer
 * floating pills, search bar, POI dock, bottom Liquid Glass Dock, and Home Drawer remain 100% native Compose.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Campus3DMapView(
    repository: CampusMapRepository,
    campusId: MapCampusId,
    viewTilt: Double = 28.0,
    viewBearing: Double = 0.0,
    resetSeq: Int = 0,
    focusPoi: CampusBuildingPoi? = null,
    focusCoord: Pair<Double, Double>? = null,
    focusCoordSeq: Int = 0,
    paused: Boolean = false,
    modifier: Modifier = Modifier,
    onLoaded: (LoadedCampusGeoData) -> Unit = {},
    onSelectPoi: (CampusBuildingPoi) -> Unit = {},
    onTapEmpty: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = LocalIsDarkTheme.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var loaded by remember { mutableStateOf<LoadedCampusGeoData?>(null) }
    var webReady by remember { mutableStateOf(false) }

    val latestLoaded by rememberUpdatedState(loaded)
    val latestCampusId by rememberUpdatedState(campusId)
    val latestOnSelectPoi by rememberUpdatedState(onSelectPoi)
    val latestOnTapEmpty by rememberUpdatedState(onTapEmpty)
    val latestPaused by rememberUpdatedState(paused)

    LaunchedEffect(campusId) {
        val data = repository.loadCampus(campusId)
        loaded = data
        onLoaded(data)
    }

    val bridgeStateJson = remember(campusId, viewTilt, viewBearing, isDark, focusPoi, focusCoord, focusCoordSeq, resetSeq) {
        buildMapBridgeStateJson(
            campusId = campusId,
            viewTilt = viewTilt,
            dark = isDark,
            focusPoi = focusPoi,
            focusCoord = focusCoord,
            focusCoordSeq = focusCoordSeq,
            resetSeq = resetSeq,
        )
    }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            setBackgroundColor(if (isDark) AndroidColor.parseColor("#101B2C") else AndroidColor.parseColor("#EDF2F7"))
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
            }
            webChromeClient = WebChromeClient()
            webViewClient = OfflineMapAssetWebViewClient(context.applicationContext)
            addJavascriptInterface(
                AndroidMapJsBridge(
                    mainHandler = mainHandler,
                    onReadyCallback = { webReady = true },
                    onSelectPoiJson = { raw ->
                        runCatching {
                            val obj = JSONObject(raw)
                            val id = obj.optString("id", "")
                            val name = obj.optString("name", "")
                            val matched = latestLoaded?.pois?.firstOrNull {
                                (id.isNotEmpty() && it.id == id) || (name.isNotEmpty() && it.name == name)
                            }
                            val poi = matched ?: CampusBuildingPoi(
                                id = id.ifEmpty { "poi-${name.hashCode()}" },
                                name = name,
                                category = obj.optString("category", "other"),
                                height = obj.optDouble("height", 14.0),
                                lng = obj.optDouble("lng", 112.4152),
                                lat = obj.optDouble("lat", 34.6032),
                                campusId = latestCampusId,
                                desc = obj.optString("desc", ""),
                                badge = obj.optString("badge", ""),
                            )
                            latestOnSelectPoi(poi)
                        }
                    },
                    onTapEmptyCallback = { latestOnTapEmpty() },
                ),
                "AndroidMapBridge",
            )
            loadUrl(MAP_WEB_ENTRY_URL)
        }
    }

    LaunchedEffect(webReady, bridgeStateJson) {
        if (!webReady) return@LaunchedEffect
        val quoted = JSONObject.quote(bridgeStateJson)
        webView.evaluateJavascript("window.__kxmMap && window.__kxmMap.updateState($quoted);", null)
    }

    LaunchedEffect(paused, webView) {
        if (paused) {
            webView.onPause()
        } else {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (!latestPaused) {
                        webView.onResume()
                        webView.resumeTimers()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView.removeJavascriptInterface("AndroidMapBridge")
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }

    Box(modifier) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
        )
        if (!webReady) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = IrisKeepsake.palette.iris,
            )
        }
    }
}

@Composable
fun CampusMapScreen(
    repository: CampusMapRepository,
    initialCampusHint: String? = null,
    initialBuildingHint: String? = null,
    onBack: () -> Unit,
    onOpenClassroomsForBuilding: (campus: String, building: String) -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val mapBackdrop = rememberOpticalBackdrop()
    val ambientBackdrop = LocalLiquidBackdrop.current
    var campusId by rememberSaveable(initialCampusHint) {
        mutableStateOf(
            if (initialCampusHint?.contains("西苑") == true) MapCampusId.XIYUAN else MapCampusId.KAIYUAN,
        )
    }
    var loaded by remember { mutableStateOf<LoadedCampusGeoData?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedPoi by remember { mutableStateOf<CampusBuildingPoi?>(null) }
    var cameraMode by rememberSaveable { mutableStateOf(MapCameraMode.TILT_25D) }
    var resetSequence by remember { mutableIntStateOf(0) }
    var initialBuildingPending by remember(initialBuildingHint) { mutableStateOf(!initialBuildingHint.isNullOrBlank()) }

    val searchMatches = remember(loaded, searchQuery, campusId) {
        val pois = loaded?.pois.orEmpty()
        val q = searchQuery.trim()
        pois.filter { it.campusId == campusId && (it.name.contains(q, ignoreCase = true) || it.desc.contains(q, ignoreCase = true)) }
            .take(15)
    }

    Box(Modifier.fillMaxSize()) {
        Campus3DMapView(
            repository = repository,
            campusId = campusId,
            viewTilt = cameraMode.tilt,
            viewBearing = cameraMode.bearing,
            resetSeq = resetSequence,
            focusPoi = selectedPoi,
            modifier = Modifier.fillMaxSize(),
            onLoaded = { data ->
                loaded = data
                if (initialBuildingPending && !initialBuildingHint.isNullOrBlank()) {
                    initialBuildingPending = false
                    selectedPoi = CampusMapCatalog.matchBuilding(initialBuildingHint, data.pois)
                }
            },
            onSelectPoi = { selectedPoi = it },
            onTapEmpty = { selectedPoi = null },
        )

        CompositionLocalProvider(LocalLiquidBackdrop provides null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidCircleButton(onClick = onBack, contentDescription = "返回") {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.align(Alignment.Center).size(19.dp),
                        )
                    }
                    Text(
                        "3D 校园地图",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = IrisKeepsake.palette.ink,
                    )
                    Spacer(Modifier.weight(1f))
                    MapCampusId.entries.forEach { item ->
                        LiquidChip(
                            text = item.shortLabel,
                            selected = campusId == item,
                            onClick = {
                                if (campusId != item) {
                                    selectedPoi = null
                                    campusId = item
                                }
                            },
                        )
                    }
                }

                LiquidExpandableSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "搜索教学楼、图书馆、食堂、浴池…",
                    modifier = Modifier.fillMaxWidth(),
                )

                if (searchMatches.isNotEmpty() && searchQuery.isNotBlank()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(searchMatches, key = { it.id }) { poi ->
                            LiquidChip(
                                text = poi.name,
                                selected = selectedPoi?.id == poi.id,
                                onClick = { selectedPoi = poi },
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LiquidCircleButton(onClick = {
                    val modes = MapCameraMode.entries
                    cameraMode = modes[(cameraMode.ordinal + 1) % modes.size]
                }, size = 42.dp, contentDescription = "当前 ${cameraMode.label}，切换地图视角") {
                    Text(cameraMode.label, Modifier.align(Alignment.Center), style = MaterialTheme.typography.labelMedium)
                }
                LiquidCircleButton(onClick = {
                    selectedPoi = null
                    resetSequence++
                }, size = 42.dp, contentDescription = "回到校区中心") {
                    Icon(Icons.Outlined.MyLocation, null, Modifier.align(Alignment.Center).size(19.dp), tint = iris.ink)
                }
            }

            selectedPoi?.let { poi ->
                IrisCard(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(14.dp)
                        .fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(poi.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${poi.campusId.shortLabel}校区 · ${CampusMapCatalog.categoryLabels[poi.category] ?: "校园设施"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IrisKeepsake.palette.grey,
                                )
                            }
                            LiquidCircleButton(onClick = { selectedPoi = null }, contentDescription = "关闭") {
                                Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                            }
                        }
                        if (poi.desc.isNotBlank()) {
                            Text(poi.desc, style = MaterialTheme.typography.bodySmall, color = IrisKeepsake.palette.grey)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (poi.category in setOf("teaching", "lab", "library")) {
                                LiquidButton(
                                    text = "查本楼空教室",
                                    onClick = { onOpenClassroomsForBuilding("${poi.campusId.shortLabel}校区", poi.name) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                )
                            }
                            LiquidButton(
                                text = "高德步行",
                                onClick = { openWalkingNavigation(context, poi, preferBaidu = false) },
                                modifier = Modifier.weight(1f),
                                primary = false,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            )
                            LiquidButton(
                                text = "百度",
                                onClick = { openWalkingNavigation(context, poi, preferBaidu = true) },
                                primary = false,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

fun openWalkingNavigation(context: Context, poi: CampusBuildingPoi, preferBaidu: Boolean) {
    val encodedName = Uri.encode(poi.name)
    val uriString = if (preferBaidu) {
        "baidumap://map/direction?destination=name:$encodedName|latlng:${poi.lat},${poi.lng}&mode=walking&coord_type=wgs84&src=cn.edu.haust.campusassistant"
    } else {
        "amapuri://route/plan/?dlat=${poi.lat}&dlon=${poi.lng}&dname=$encodedName&dev=1&t=2"
    }
    val fallbackWeb = "https://uri.amap.com/navigation?to=${poi.lng},${poi.lat},$encodedName&mode=walk&coordinate=wgs84"
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackWeb)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { runCatching { context.startActivity(fallback) } }
}
