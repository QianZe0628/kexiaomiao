package cn.edu.haust.campusassistant.feature.electives

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.academics.BucketProgressStatus
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCalculator
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCard
import com.itos.coui.shape.CouiShape
import kotlinx.coroutines.launch

private enum class ElectiveFilter(val label: String) {
    ALL("全部"),
    ONLINE("线上课"),
    MISSING_BUCKET("缺口公选"),
    AVAILABLE("有余量"),
    ELECTED("已选"),
}

@Composable
fun CourseSelectionScreen(
    data: CampusSnapshot,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val scope = rememberCoroutineScope()
    val signedIn = data.username.isNotBlank()

    var loadingProfiles by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<ElectiveProfile>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var authExpired by remember { mutableStateOf(false) }

    var activeProfile by remember { mutableStateOf<ElectiveProfile?>(null) }
    var loadingCourses by remember { mutableStateOf(false) }
    var courses by remember { mutableStateOf<List<ElectiveCourse>>(emptyList()) }
    var courseNote by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ElectiveFilter.ALL) }
    var busyLessonId by remember { mutableStateOf<String?>(null) }
    var confirmAction by remember { mutableStateOf<Pair<ElectiveCourse, Boolean>?>(null) }
    var officialWebUrl by remember { mutableStateOf<String?>(null) }

    val audit = remember(data.grades.items, data.courses.items, data.account?.semesterName) {
        PublicElectiveCalculator.compute(
            grades = data.grades.items,
            enrolledCourses = data.courses.items,
            currentTerm = data.account?.semesterName.orEmpty(),
        )
    }
    val missingBuckets = remember(audit) {
        audit.buckets.filter { it.status == BucketProgressStatus.MISSING }.map { it.bucket }.toSet()
    }

    fun loadProfiles() {
        if (!signedIn || loadingProfiles) return
        loadingProfiles = true
        statusMessage = null
        authExpired = false
        scope.launch {
            val res = EamsElectivesClient.fetchProfiles()
            profiles = res.profiles
            authExpired = res.authRequired
            statusMessage = res.message.takeIf { it.isNotBlank() }
            loadingProfiles = false
        }
    }

    fun openProfile(profile: ElectiveProfile) {
        activeProfile = profile
        loadingCourses = true
        courseNote = null
        courses = emptyList()
        scope.launch {
            val res = EamsElectivesClient.fetchProfileCourses(profile.id)
            courses = res.courses
            authExpired = res.authRequired
            courseNote = res.message.takeIf { it.isNotBlank() }
            loadingCourses = false
        }
    }

    LaunchedEffect(data.username) {
        activeProfile = null
        courses = emptyList()
        profiles = emptyList()
        if (signedIn) loadProfiles()
    }

    val filteredCourses = remember(courses, query, filter, missingBuckets) {
        val q = query.trim().lowercase()
        courses.filter { c ->
            val filterOk = when (filter) {
                ElectiveFilter.ALL -> true
                ElectiveFilter.ONLINE -> c.isOnline
                ElectiveFilter.MISSING_BUCKET -> c.publicBucket != null && c.publicBucket in missingBuckets
                ElectiveFilter.AVAILABLE -> c.limitCount == null || c.stdCount == null || c.stdCount < c.limitCount
                ElectiveFilter.ELECTED -> c.elected
            }
            if (!filterOk) return@filter false
            if (q.isEmpty()) true
            else c.name.lowercase().contains(q) || c.teachers.lowercase().contains(q) ||
                c.category.lowercase().contains(q) || c.code.lowercase().contains(q)
        }.sortedWith(
            compareByDescending<ElectiveCourse> { it.elected }
                .thenByDescending { it.isOnline }
                .thenByDescending { it.publicBucket != null && it.publicBucket in missingBuckets }
                .thenBy { it.name },
        )
    }

    LiquidDetailScaffold(
        title = activeProfile?.name?.take(14) ?: "教务选课中心",
        subtitle = "纯内存直连教务 · 零数据落盘",
        onBack = {
            if (activeProfile != null) {
                activeProfile = null
                courses = emptyList()
            } else {
                onBack()
            }
        },
        modifier = Modifier.background(iris.ground),
        actions = {
            LiquidButton(
                text = "官方原页",
                onClick = { officialWebUrl = activeProfile?.enterUrl ?: EamsElectivesClient.PORTAL_URL },
                primary = false,
                leadingIcon = Icons.Outlined.Language,
                height = 36.dp,
                contentPadding = PaddingValues(horizontal = 10.dp),
            )
            LiquidCircleButton(
                onClick = {
                    val current = activeProfile
                    if (current != null) openProfile(current) else loadProfiles()
                },
                size = 36.dp,
                contentDescription = "刷新选课数据",
            ) {
                Icon(Icons.Outlined.Refresh, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
            }
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 10.dp,
                end = IrisDimens.SidePadding,
                bottom = bottomPadding + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loadingProfiles || loadingCourses) {
                item(key = "loading") {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = iris.iris,
                        trackColor = iris.chip,
                    )
                }
            }

            item(key = "audit_card") {
                PublicElectiveCard(audit = audit)
            }

            if (!signedIn || authExpired) {
                item(key = "login_prompt") {
                    IrisCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("请先登录教务系统", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                            Text("选课中心直接复用本机教务登录态访问河科大教务系统，绝不经任何第三方服务器。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                            LiquidButton(text = "前往登录教务", onClick = onLogin, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            } else if (activeProfile == null) {
                if (!statusMessage.isNullOrBlank()) {
                    item(key = "status_msg") {
                        IrisCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(statusMessage!!, style = MaterialTheme.typography.bodyMedium, color = iris.body)
                                Text("非开放窗口期或教务结构变更时，可随时点右上角「官方原页」进入学校选课页面。", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                            }
                        }
                    }
                }
                items(profiles, key = { it.id }) { profile ->
                    IrisCard(Modifier.fillMaxWidth(), onClick = { openProfile(profile) }) {
                        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (profile.open) iris.hueTeal.copy(alpha = 0.14f) else iris.chip)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = if (profile.open) "开放中" else "暂未开放",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (profile.open) iris.hueTeal else iris.grey,
                                    )
                                }
                            }
                            if (profile.timeRange.isNotBlank()) {
                                Text("选课时间：${profile.timeRange}", style = MaterialTheme.typography.bodySmall, color = iris.body)
                            }
                            if (profile.notice.isNotBlank()) {
                                Text(profile.notice, style = MaterialTheme.typography.labelSmall, color = iris.grey, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else {
                if (!courseNote.isNullOrBlank()) {
                    item(key = "course_note") {
                        IrisCard(Modifier.fillMaxWidth()) {
                            Text(courseNote!!, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = iris.body)
                        }
                    }
                }
                item(key = "search_filter") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("搜索课程名、教师、类别或代码…") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = iris.grey) },
                            singleLine = true,
                            shape = CircleShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = iris.card,
                                unfocusedContainerColor = iris.card,
                                focusedBorderColor = iris.iris,
                                unfocusedBorderColor = iris.hairline,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ElectiveFilter.entries.forEach { f ->
                                LiquidChip(text = f.label, selected = filter == f, onClick = { filter = f })
                            }
                        }
                    }
                }
                if (filteredCourses.isEmpty() && !loadingCourses) {
                    item(key = "empty_courses") {
                        IrisCard(Modifier.fillMaxWidth()) {
                            Text(
                                "当前筛选条件下暂无课程，可切换筛选或点击右上角「官方原页」查看。",
                                Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.grey,
                            )
                        }
                    }
                }
                items(filteredCourses, key = { it.lessonId }) { course ->
                    val conflict = remember(course, data.courses.items) {
                        HaustOnlineElectives.findConflict(course, data.courses.items)
                    }
                    val seatsText = when {
                        course.stdCount != null && course.limitCount != null -> "${course.stdCount} / ${course.limitCount}"
                        course.limitCount != null -> "上限 ${course.limitCount}"
                        else -> "余量待刷"
                    }
                    val isFull = course.stdCount != null && course.limitCount != null && course.stdCount >= course.limitCount
                    val isBusy = busyLessonId == course.lessonId
                    IrisCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(course.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
                                Text(
                                    "${course.credits} 学分",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.iris,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (course.isOnline) {
                                    ElectiveBadge(course.onlineLabel.ifBlank { "线上课程" }, iris.hueTeal)
                                }
                                if (course.publicBucket != null) {
                                    val needed = course.publicBucket in missingBuckets
                                    ElectiveBadge(
                                        "${course.publicBucket.shortLabel}${if (needed) " · 缺口" else ""}",
                                        if (needed) iris.iris else iris.grey,
                                    )
                                } else if (course.category.isNotBlank()) {
                                    ElectiveBadge(course.category, iris.grey)
                                }
                                ElectiveBadge(seatsText, if (isFull) iris.hueRose else iris.hueBlue)
                            }
                            val meta = listOf(course.teachers, course.campus, course.scheduleText)
                                .filter(String::isNotBlank).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, style = MaterialTheme.typography.bodySmall, color = iris.body)
                            }
                            if (conflict != null) {
                                Text("⚠ $conflict", style = MaterialTheme.typography.labelSmall, color = iris.hueRose)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                LiquidButton(
                                    text = when {
                                        isBusy -> "提交中…"
                                        course.elected -> "退课"
                                        isFull -> "已满（尝试选课）"
                                        else -> "选课"
                                    },
                                    enabled = busyLessonId == null,
                                    primary = !course.elected && !isFull,
                                    accentColor = if (course.elected) iris.hueRose else Color.Unspecified,
                                    height = 36.dp,
                                    onClick = { confirmAction = course to !course.elected },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    confirmAction?.let { (course, elect) ->
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text(if (elect) "确认选课" else "确认退课") },
            text = {
                Text(
                    "${if (elect) "向教务系统提交选课" else "从教务系统退选"}《${course.name}》（${course.teachers.ifBlank { "教师待定" }}，${course.credits} 学分）？",
                )
            },
            confirmButton = {
                LiquidButton(
                    text = if (elect) "确认选课" else "确认退课",
                    accentColor = if (elect) Color.Unspecified else iris.hueRose,
                    onClick = {
                        val prof = activeProfile ?: return@LiquidButton
                        confirmAction = null
                        busyLessonId = course.lessonId
                        scope.launch {
                            val res = EamsElectivesClient.operateCourse(prof.id, course.lessonId, elect)
                            busyLessonId = null
                            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            if (res.ok) {
                                courses = courses.map {
                                    if (it.lessonId == course.lessonId) it.copy(elected = elect) else it
                                }
                            } else if (res.captchaRequired) {
                                officialWebUrl = prof.enterUrl
                            }
                        }
                    },
                )
            },
            dismissButton = {
                LiquidButton(text = "取消", onClick = { confirmAction = null }, primary = false)
            },
        )
    }

    officialWebUrl?.let { url ->
        ElectiveOfficialWebDialog(url = url, onDismiss = { officialWebUrl = null })
    }
}

@Composable
private fun ElectiveBadge(text: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.13f),
        border = BorderStroke(0.6.dp, tint.copy(alpha = 0.25f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ElectiveOfficialWebDialog(url: String, onDismiss: () -> Unit) {
    val iris = IrisKeepsake.palette
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(15) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = iris.ground) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidCircleButton(
                        onClick = {
                            val wv = webViewRef
                            if (wv != null && wv.canGoBack()) wv.goBack() else onDismiss()
                        },
                        size = 38.dp,
                        contentDescription = "返回",
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                    }
                    Text("教务选课官方原页", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
                    LiquidCircleButton(onClick = onDismiss, size = 38.dp, contentDescription = "关闭") {
                        Icon(Icons.Outlined.Close, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.5.dp), color = iris.iris)
                }
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
                            }
                            loadUrl(url)
                            webViewRef = this
                        }
                    },
                )
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { webViewRef?.stopLoading(); webViewRef?.destroy() } }
    }
}
