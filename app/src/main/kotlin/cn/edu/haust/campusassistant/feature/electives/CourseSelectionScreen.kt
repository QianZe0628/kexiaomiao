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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.academics.BucketProgressStatus
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveBucketId
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCard
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCardMode
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveEngine
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveSource
import cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef
import com.itos.coui.shape.CouiShape
import java.util.Locale
import kotlinx.coroutines.launch

// 严格仅保存在内存；禁止写入 SharedPreferences / DataStore / Room / 文件
private enum class CourseSelectionTab(val label: String) {
    PUBLIC("公选课"),
    MAJOR("专业课"),
    TIMETABLE("选课课表"),
    ENROLLED("已选"),
}

private val SORT_LABELS = mapOf(
    ElectiveSortMode.ONLINE_FIRST to "线上优先",
    ElectiveSortMode.CREDIT_DESC to "学分高优先",
    ElectiveSortMode.NEED_FIRST to "缺口优先",
    ElectiveSortMode.REMAIN_DESC to "余量多优先",
    ElectiveSortMode.NO_CONFLICT to "无冲突优先",
)

private sealed interface PendingElectiveDialog {
    data class Conflict(val item: AnnotatedElectiveCourse) : PendingElectiveDialog
    data class Duplicate(val item: AnnotatedElectiveCourse) : PendingElectiveDialog
    data class BucketDone(val item: AnnotatedElectiveCourse) : PendingElectiveDialog
    data class Full(val item: AnnotatedElectiveCourse) : PendingElectiveDialog
    data class Drop(val item: AnnotatedElectiveCourse) : PendingElectiveDialog
    data class Captcha(val message: String, val portalUrl: String) : PendingElectiveDialog
}

private fun fmtElectiveCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)

private fun ElectiveCourse.toRoundRef(profileId: String, term: String): RoundElectedCourseRef =
    RoundElectedCourseRef(
        code = code,
        name = name,
        category = category,
        credits = credits,
        term = term,
        lessonId = lessonId,
        profileId = profileId,
        source = PublicElectiveSource.ELECTED,
    )

private fun ElectiveCourse.toTimetableCourseUi(
    hasConflict: Boolean = false,
    fillsMissingBucket: Boolean = false,
    seatText: String = "",
    fromOtherRound: Boolean = false,
): ElectiveTimetableCourseUi = ElectiveTimetableCourseUi(
    lessonId = lessonId,
    name = name,
    credits = credits,
    teachers = teachers,
    campus = campus,
    category = category,
    scheduleText = scheduleText,
    isOnline = isOnline,
    preElected = preElected,
    fromOtherRound = fromOtherRound,
    hasConflict = hasConflict,
    fillsMissingBucket = fillsMissingBucket,
    seatText = seatText,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseSelectionScreen(
    data: CampusSnapshot,
    bottomPadding: Dp,
    initialBucket: PublicElectiveBucketId? = null,
    onLogin: () -> Unit,
    onOpenEvaluation: (() -> Unit)? = null,
    onRefreshGrades: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val scope = rememberCoroutineScope()
    val signedIn = data.username.isNotBlank()
    val roundElected by ElectiveSessionStore.roundElectedCourses.collectAsStateWithLifecycle()

    var loadingProfiles by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<ElectiveProfile>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var profilesStatus by remember { mutableStateOf("idle") }

    var activeProfile by remember { mutableStateOf<ElectiveProfile?>(null) }
    var loadingCourses by remember { mutableStateOf(false) }
    var courses by remember { mutableStateOf<List<ElectiveCourse>>(emptyList()) }
    var otherElectedCourses by remember { mutableStateOf<List<ElectiveCourse>>(emptyList()) }
    var termCreditLimit by remember { mutableStateOf<Double?>(null) }
    var termCreditsElected by remember { mutableStateOf<Double?>(null) }
    var courseNote by remember { mutableStateOf<String?>(null) }
    var coursesStatus by remember { mutableStateOf("idle") }

    var activeTab by remember { mutableStateOf(CourseSelectionTab.PUBLIC) }
    var selectedBucket by remember(initialBucket) { mutableStateOf(initialBucket) }
    var onlyMissing by remember { mutableStateOf(false) }
    var onlyOnline by remember { mutableStateOf(false) }
    var hideConflicts by remember { mutableStateOf(false) }
    var onlyAvailable by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(ElectiveSortMode.ONLINE_FIRST) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var flatLimit by remember { mutableIntStateOf(60) }

    var operatingId by remember { mutableStateOf<String?>(null) }
    var pendingDialog by remember { mutableStateOf<PendingElectiveDialog?>(null) }
    var officialWebUrl by remember { mutableStateOf<String?>(null) }

    val timetableTerm = data.account?.semesterName.orEmpty()
    val activeRoundTerm = activeProfile?.term.orEmpty().ifBlank { timetableTerm }

    fun syncSessionStore(profile: ElectiveProfile, list: List<ElectiveCourse>, others: List<ElectiveCourse>) {
        val term = profile.term.ifBlank { timetableTerm }
        val electedRefs = (list.filter { it.elected || it.preElected } + others)
            .distinctBy { it.lessonId }
            .map { it.toRoundRef(profile.id, term) }
        ElectiveSessionStore.replaceRound(profile.id, electedRefs)
    }

    fun applyCourseResponse(profile: ElectiveProfile, res: ElectiveDataResponse) {
        coursesStatus = res.status
        courseNote = res.message.takeIf(String::isNotBlank)
        if (res.ok) {
            courses = res.courses
            otherElectedCourses = res.otherElectedCourses
            termCreditLimit = res.termCreditLimit
            termCreditsElected = res.termCreditsElected
            syncSessionStore(profile, res.courses, res.otherElectedCourses)
        } else if (res.authRequired) {
            profilesStatus = "auth_required"
        }
    }

    fun loadProfileCourses(profile: ElectiveProfile, force: Boolean = false, reuseCatalog: Boolean = false) {
        activeProfile = profile
        if (!reuseCatalog) {
            loadingCourses = true
            courseNote = null
        }
        scope.launch {
            val res = EamsElectivesClient.fetchProfileCourses(profile.id, force = force, reuseCatalog = reuseCatalog)
            applyCourseResponse(profile, res)
            if (!reuseCatalog) loadingCourses = false
            // 后台静默刷新实时余量
            if (!reuseCatalog && res.ok) {
                val refreshed = EamsElectivesClient.fetchProfileCourses(profile.id, force = true, reuseCatalog = true)
                if (activeProfile?.id == profile.id && refreshed.ok) {
                    applyCourseResponse(profile, refreshed)
                }
            }
        }
    }

    fun loadProfiles(force: Boolean = false) {
        if (!signedIn || loadingProfiles) return
        loadingProfiles = true
        statusMessage = null
        profilesStatus = "loading"
        scope.launch {
            val res = EamsElectivesClient.fetchProfiles(force = force)
            profiles = res.profiles
            profilesStatus = res.status
            statusMessage = res.message.takeIf(String::isNotBlank)
            loadingProfiles = false
            if (res.ok && res.profiles.isNotEmpty()) {
                val keep = activeProfile?.let { cur -> res.profiles.firstOrNull { it.id == cur.id } }
                val target = keep ?: res.profiles.firstOrNull { it.open } ?: res.profiles.first()
                loadProfileCourses(target, force = force)
            }
        }
    }

    LaunchedEffect(data.username) {
        activeProfile = null
        courses = emptyList()
        otherElectedCourses = emptyList()
        profiles = emptyList()
        termCreditLimit = null
        termCreditsElected = null
        if (signedIn) loadProfiles(force = false)
    }

    val liveAudit = remember(data.grades.items, data.courses.items, timetableTerm, roundElected) {
        PublicElectiveEngine.compute(
            grades = data.grades.items,
            enrolledCourses = data.courses.items,
            currentTerm = timetableTerm,
            roundElectedCourses = roundElected,
            hasGradeHistory = data.grades.items.isNotEmpty(),
        )
    }

    val annotated = remember(
        courses,
        liveAudit,
        data.grades.items,
        data.courses.items,
        activeRoundTerm,
        timetableTerm,
        otherElectedCourses,
    ) {
        ElectivesEngine.annotateElectiveCourses(
            courses = courses,
            audit = liveAudit,
            grades = data.grades.items,
            timetableCourses = data.courses.items,
            targetTerm = activeRoundTerm,
            timetableTerm = timetableTerm,
            otherElectedCourses = otherElectedCourses,
        )
    }

    val totalEnrolledCount = remember(annotated, otherElectedCourses) {
        annotated.count { it.isSelected } + otherElectedCourses.size
    }

    val liveTermCredits = remember(annotated, otherElectedCourses, termCreditsElected) {
        val currentSum = (annotated.filter { it.isSelected }.map { it.course } + otherElectedCourses)
            .distinctBy { it.lessonId }
            .sumOf { it.credits }
        termCreditsElected?.takeIf { it > currentSum } ?: currentSum
    }

    val filterState = remember(activeTab, selectedBucket, onlyMissing, onlyOnline, hideConflicts, onlyAvailable, query, sortMode) {
        ElectiveFilterState(
            tab = when (activeTab) {
                CourseSelectionTab.PUBLIC -> ElectiveTab.PUBLIC
                CourseSelectionTab.MAJOR -> ElectiveTab.MAJOR
                CourseSelectionTab.ENROLLED -> ElectiveTab.ENROLLED
                CourseSelectionTab.TIMETABLE -> ElectiveTab.PUBLIC
            },
            bucket = if (activeTab == CourseSelectionTab.PUBLIC) selectedBucket else null,
            onlyMissing = activeTab == CourseSelectionTab.PUBLIC && onlyMissing,
            onlyOnline = onlyOnline,
            hideConflicts = hideConflicts,
            onlyAvailable = onlyAvailable,
            query = query,
            sortMode = sortMode,
        )
    }

    val filteredCourses = remember(annotated, filterState) {
        ElectivesEngine.filterAndSortElectiveCourses(annotated, filterState)
    }

    val publicGroups = remember(filteredCourses, activeTab) {
        if (activeTab == CourseSelectionTab.PUBLIC) ElectivesEngine.groupPublicElectiveCourses(filteredCourses)
        else emptyList()
    }

    val timetableGridUi = remember(annotated, otherElectedCourses, liveTermCredits, termCreditLimit) {
        val raw = ElectivesEngine.buildElectiveTimetableGrid(annotated, otherElectedCourses)
        val otherIds = otherElectedCourses.map { it.lessonId }.toSet()
        val annotatedMap = annotated.associateBy { it.course.lessonId }
        val unitsUi = raw.units.map { u ->
            ElectiveTimetableUnitUi(
                unit = u.unit,
                label = u.label,
                isNoonBreak = u.unit == 13 || u.unit == 14,
            )
        }
        val cellsUi = raw.cells.mapValues { (_, block) ->
            when (block.kind) {
                ElectiveTimetableKind.EMPTY -> ElectiveTimetableCellUi.Empty
                ElectiveTimetableKind.SPANNED -> ElectiveTimetableCellUi.Spanned
                else -> ElectiveTimetableCellUi.Block(
                    weekday = block.weekday,
                    startUnit = block.startUnit,
                    endUnit = block.endUnit,
                    rowSpan = block.rowSpan,
                    scheduled = block.scheduled.map { c ->
                        c.toTimetableCourseUi(fromOtherRound = c.lessonId in otherIds)
                    },
                    candidates = block.candidates.map { a ->
                        val seat = seatLabel(a.course)
                        a.course.toTimetableCourseUi(
                            hasConflict = a.hasConflict,
                            fillsMissingBucket = a.fillsMissingBucket,
                            seatText = seat,
                        )
                    },
                )
            }
        }
        ElectiveTimetableGridUi(
            units = unitsUi,
            cells = cellsUi,
            unscheduledScheduled = raw.unscheduledScheduled.map { c ->
                c.toTimetableCourseUi(fromOtherRound = c.lessonId in otherIds)
            },
            unscheduledCandidateCount = raw.unscheduledCandidateCount,
            termCredits = liveTermCredits,
            termCreditLimit = termCreditLimit,
        )
    }

    fun executeOperate(item: AnnotatedElectiveCourse, elect: Boolean) {
        val prof = activeProfile ?: return
        if (operatingId != null) return
        val lessonId = item.course.lessonId
        operatingId = lessonId
        scope.launch {
            val res = EamsElectivesClient.operateCourse(prof.id, lessonId, elect)
            operatingId = null
            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
            if (res.ok) {
                courses = courses.map {
                    if (it.lessonId == lessonId) {
                        it.copy(elected = elect, preElected = if (elect) it.preElected else false)
                    } else it
                }
                syncSessionStore(prof, courses, otherElectedCourses)
                // 静默拉取最新余量与已选态
                val refreshed = EamsElectivesClient.fetchProfileCourses(prof.id, force = true, reuseCatalog = true)
                if (activeProfile?.id == prof.id && refreshed.ok) {
                    applyCourseResponse(prof, refreshed)
                }
            } else if (res.captchaRequired) {
                pendingDialog = PendingElectiveDialog.Captcha(res.message, prof.enterUrl)
            } else if (res.authRequired) {
                profilesStatus = "auth_required"
            }
        }
    }

    fun handleCourseAction(item: AnnotatedElectiveCourse) {
        if (operatingId != null) return
        if (item.isSelected) {
            pendingDialog = PendingElectiveDialog.Drop(item)
            return
        }
        when {
            item.duplicateKind == ElectiveDuplicateKind.ALREADY_PASSED ->
                pendingDialog = PendingElectiveDialog.Duplicate(item)
            item.hasConflict ->
                pendingDialog = PendingElectiveDialog.Conflict(item)
            item.course.isPublicElective && item.bucketStatus != null && item.bucketStatus != BucketProgressStatus.MISSING ->
                pendingDialog = PendingElectiveDialog.BucketDone(item)
            item.isFull ->
                pendingDialog = PendingElectiveDialog.Full(item)
            else -> executeOperate(item, elect = true)
        }
    }

    val isEvalRequired = profilesStatus == "eval_required" || coursesStatus == "eval_required"
    val isAuthRequired = !signedIn || profilesStatus == "auth_required" || coursesStatus == "auth_required"
    val isNotOpen = coursesStatus == "not_open" || (activeProfile != null && !activeProfile!!.open && courses.isEmpty())

    LiquidDetailScaffold(
        title = "选课中心",
        subtitle = activeProfile?.name?.take(16) ?: "直连教务 · 仅内存计算",
        onBack = onBack,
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
                    val cur = activeProfile
                    if (cur != null) loadProfileCourses(cur, force = true) else loadProfiles(force = true)
                },
                size = 36.dp,
                contentDescription = "刷新选课",
            ) {
                Icon(Icons.Outlined.Refresh, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
            }
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 8.dp,
                end = IrisDimens.SidePadding,
                bottom = bottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            item(key = "cs_privacy") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Shield, null, tint = iris.iris, modifier = Modifier.size(14.dp))
                    Text(
                        text = "直连教务 · 仅内存计算 · 零信息存储",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        color = iris.grey,
                        modifier = Modifier.weight(1f),
                    )
                    if (activeRoundTerm.isNotBlank()) {
                        Text(
                            text = activeRoundTerm,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = iris.grey,
                        )
                    }
                }
            }

            if (loadingProfiles || loadingCourses) {
                item(key = "cs_loading_bar") {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = iris.iris,
                        trackColor = iris.chip,
                    )
                }
            }

            if (profiles.size > 1) {
                item(key = "cs_rounds") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        profiles.forEach { prof ->
                            LiquidChip(
                                text = prof.name,
                                selected = activeProfile?.id == prof.id,
                                onClick = {
                                    if (activeProfile?.id != prof.id) {
                                        loadProfileCourses(prof, force = false)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item(key = "cs_audit_expanded") {
                PublicElectiveCard(
                    audit = liveAudit,
                    mode = if (activeTab == CourseSelectionTab.PUBLIC && !isEvalRequired && !isAuthRequired && courses.isNotEmpty()) {
                        PublicElectiveCardMode.INTERACTIVE
                    } else {
                        PublicElectiveCardMode.EXPANDED
                    },
                    activeBucket = selectedBucket,
                    onSelectBucket = { selectedBucket = it },
                    onOpenElectivesForBucket = { bucket ->
                        selectedBucket = bucket
                        activeTab = CourseSelectionTab.PUBLIC
                    },
                    onSyncGrades = onRefreshGrades,
                )
            }

            when {
                isAuthRequired -> {
                    item(key = "cs_auth") {
                        ElectiveStateCard(
                            title = if (!signedIn) "请先登录教务系统" else "教务登录已过期",
                            subtitle = "选课中心直接复用本机教务登录态访问河科大教务系统，所有选课数据仅在内存计算。",
                            primaryLabel = "前往登录教务",
                            onPrimary = onLogin,
                            secondaryLabel = "打开官方原页",
                            onSecondary = { officialWebUrl = EamsElectivesClient.PORTAL_URL },
                        )
                    }
                }

                isEvalRequired -> {
                    item(key = "cs_eval_required") {
                        ElectiveStateCard(
                            title = "请先完成本学期评教",
                            subtitle = courseNote ?: statusMessage ?: "教务系统要求先完成终结性评教后方可进入选课。",
                            primaryLabel = if (onOpenEvaluation != null) "前往终结性评教" else "重新检查",
                            onPrimary = { onOpenEvaluation?.invoke() ?: loadProfiles(force = true) },
                            secondaryLabel = "打开官方原页",
                            onSecondary = { officialWebUrl = activeProfile?.enterUrl ?: EamsElectivesClient.PORTAL_URL },
                        )
                    }
                }

                activeProfile == null && !loadingProfiles -> {
                    item(key = "cs_no_profiles") {
                        ElectiveStateCard(
                            title = "当前不在教务选课开放时间",
                            subtitle = statusMessage ?: "暂未读取到开放的选课轮次，可重新检查或打开官方原页核对。",
                            primaryLabel = "重新检查",
                            onPrimary = { loadProfiles(force = true) },
                            secondaryLabel = "打开官方原页",
                            onSecondary = { officialWebUrl = EamsElectivesClient.PORTAL_URL },
                        )
                    }
                }

                isNotOpen && !loadingCourses -> {
                    item(key = "cs_not_open") {
                        ElectiveStateCard(
                            title = "当前不在教务选课开放时间",
                            subtitle = courseNote ?: "当前轮次未开放或暂无可选课程，可切换上方轮次或前往官方原页核对。",
                            primaryLabel = "重新检查",
                            onPrimary = {
                                val cur = activeProfile
                                if (cur != null) loadProfileCourses(cur, force = true) else loadProfiles(force = true)
                            },
                            secondaryLabel = "打开官方原页",
                            onSecondary = { officialWebUrl = activeProfile?.enterUrl ?: EamsElectivesClient.PORTAL_URL },
                        )
                    }
                }

                else -> {
                    item(key = "cs_tabs") {
                        val labels = listOf(
                            CourseSelectionTab.PUBLIC.label,
                            CourseSelectionTab.MAJOR.label,
                            CourseSelectionTab.TIMETABLE.label,
                            "已选 ($totalEnrolledCount)",
                        )
                        LiquidSegmentedControl(
                            items = labels,
                            selectedIndex = activeTab.ordinal,
                            onSelect = { activeTab = CourseSelectionTab.entries[it] },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (activeTab == CourseSelectionTab.TIMETABLE) {
                        item(key = "cs_timetable") {
                            ElectiveTimetableSection(
                                grid = timetableGridUi,
                                operatingLessonId = operatingId,
                                onElectCourse = { ttCourse ->
                                    annotated.firstOrNull { it.course.lessonId == ttCourse.lessonId }
                                        ?.let(::handleCourseAction)
                                },
                                onDropCourse = { ttCourse ->
                                    annotated.firstOrNull { it.course.lessonId == ttCourse.lessonId }
                                        ?.let(::handleCourseAction)
                                },
                                onViewOnlineCandidates = {
                                    activeTab = CourseSelectionTab.PUBLIC
                                    onlyOnline = true
                                },
                            )
                        }
                    } else {
                        item(key = "cs_toolbar") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LiquidChip(
                                        text = "排序：${SORT_LABELS[sortMode] ?: "线上优先"}",
                                        selected = sortMenuOpen,
                                        leadingIcon = Icons.Outlined.Tune,
                                        onClick = { sortMenuOpen = !sortMenuOpen },
                                    )
                                    if (activeTab == CourseSelectionTab.PUBLIC) {
                                        LiquidChip(
                                            text = "只看缺口",
                                            selected = onlyMissing,
                                            onClick = { onlyMissing = !onlyMissing },
                                        )
                                    }
                                    LiquidChip(
                                        text = "仅线上",
                                        selected = onlyOnline,
                                        onClick = { onlyOnline = !onlyOnline },
                                    )
                                    LiquidChip(
                                        text = "隐藏冲突",
                                        selected = hideConflicts,
                                        onClick = { hideConflicts = !hideConflicts },
                                    )
                                    LiquidChip(
                                        text = "有余量",
                                        selected = onlyAvailable,
                                        onClick = { onlyAvailable = !onlyAvailable },
                                    )
                                }
                                if (sortMenuOpen) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ElectiveSortMode.entries.forEach { mode ->
                                            LiquidChip(
                                                text = SORT_LABELS[mode] ?: mode.name,
                                                selected = sortMode == mode,
                                                onClick = {
                                                    sortMode = mode
                                                    sortMenuOpen = false
                                                },
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    placeholder = { Text("搜索课程名、教师、类别或代码…") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, null, tint = iris.grey) },
                                    singleLine = true,
                                    shape = CouiShape(14.dp, 2.5f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = iris.card,
                                        unfocusedContainerColor = iris.card,
                                        focusedBorderColor = iris.iris,
                                        unfocusedBorderColor = iris.hairline,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        if (!courseNote.isNullOrBlank()) {
                            item(key = "cs_course_note") {
                                IrisCard(Modifier.fillMaxWidth()) {
                                    Text(courseNote!!, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = iris.body)
                                }
                            }
                        }

                        if (activeTab == CourseSelectionTab.PUBLIC && publicGroups.isNotEmpty()) {
                            publicGroups.forEach { group ->
                                val bucketTitle = group.bucket?.label ?: "其他公选课"
                                item(key = "grp_${group.bucket?.name ?: "other"}") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, start = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = bucketTitle,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = iris.ink,
                                        )
                                        Text(
                                            text = "${group.courses.size} 门",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = iris.grey,
                                        )
                                    }
                                }
                                items(group.courses.take(flatLimit), key = { "pub_${it.course.lessonId}" }) { item ->
                                    AnnotatedCourseCard(
                                        item = item,
                                        busy = operatingId == item.course.lessonId,
                                        anyBusy = operatingId != null,
                                        onAction = { handleCourseAction(item) },
                                    )
                                }
                            }
                        } else if (filteredCourses.isEmpty() && !(activeTab == CourseSelectionTab.ENROLLED && otherElectedCourses.isNotEmpty())) {
                            item(key = "cs_empty") {
                                IrisCard(Modifier.fillMaxWidth()) {
                                    Text(
                                        text = if (activeTab == CourseSelectionTab.ENROLLED) {
                                            "本轮暂未选入课程，切换到「公选课」或「专业课」即可浏览。"
                                        } else {
                                            "没有符合当前筛选条件的课程，可尝试取消筛选或更换关键词。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = iris.grey,
                                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        } else {
                            items(filteredCourses.take(flatLimit), key = { "c_${it.course.lessonId}" }) { item ->
                                AnnotatedCourseCard(
                                    item = item,
                                    busy = operatingId == item.course.lessonId,
                                    anyBusy = operatingId != null,
                                    onAction = { handleCourseAction(item) },
                                )
                            }
                            if (filteredCourses.size > flatLimit) {
                                item(key = "cs_more") {
                                    LiquidButton(
                                        text = "加载更多（已显示 $flatLimit / ${filteredCourses.size} 门）",
                                        onClick = { flatLimit += 60 },
                                        primary = false,
                                        height = 38.dp,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        if (activeTab == CourseSelectionTab.ENROLLED && otherElectedCourses.isNotEmpty()) {
                            item(key = "cs_other_head") {
                                Text(
                                    text = "其他轮次已选 / 预选（${otherElectedCourses.size} 门，可在「选课课表」查看占位）",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.slate,
                                    modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                                )
                            }
                            items(otherElectedCourses, key = { "other_${it.lessonId}" }) { course ->
                                OtherRoundCourseCard(course)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDialog?.let { dlg ->
        when (dlg) {
            is PendingElectiveDialog.Conflict -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("课程时间冲突提醒", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("《${dlg.item.course.name}》与以下课程存在排课时间重叠：", style = MaterialTheme.typography.bodySmall, color = iris.body)
                            dlg.item.conflicts.take(6).forEach { c ->
                                Text("• ${c.summary}", style = MaterialTheme.typography.labelSmall, color = iris.hueRose)
                            }
                            Text(
                                "科小喵不会禁止你提交；若教务允许间周/调课/线上灵活安排，仍可尝试提交，最终结果以教务系统返回为准。",
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                            )
                        }
                    },
                    dismissButton = {
                        LiquidButton("取消", { pendingDialog = null }, primary = false, height = 38.dp)
                    },
                    confirmButton = {
                        LiquidButton(
                            "仍要提交教务",
                            {
                                pendingDialog = null
                                executeOperate(dlg.item, elect = true)
                            },
                            height = 38.dp,
                        )
                    },
                )
            }
            is PendingElectiveDialog.Duplicate -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("已修过同门课程提醒", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = {
                        Text(
                            "系统检测到你的历年成绩中已通过《${dlg.item.course.name}》。重复修读可能不重复计入毕业学分，确认仍要提交吗？",
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                        )
                    },
                    dismissButton = { LiquidButton("取消", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton("确认仍要选", {
                            pendingDialog = null
                            executeOperate(dlg.item, elect = true)
                        }, height = 38.dp)
                    },
                )
            }
            is PendingElectiveDialog.BucketDone -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("该公选类别已满足要求", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = {
                        val label = dlg.item.bucketProgress?.label.orEmpty()
                        val missing = liveAudit.missingBuckets.joinToString("、") {
                            "${it.shortLabel}(差${fmtElectiveCredit(it.remainingCredits)}分)"
                        }
                        Text(
                            "你的「$label」学分已达标或在修/已选可凑齐。" +
                                if (missing.isNotEmpty()) "当前仍缺：$missing。" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                        )
                    },
                    dismissButton = { LiquidButton("取消", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton("确认仍要选", {
                            pendingDialog = null
                            executeOperate(dlg.item, elect = true)
                        }, height = 38.dp)
                    },
                )
            }
            is PendingElectiveDialog.Full -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("人数已达上限提醒", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = {
                        Text(
                            "《${dlg.item.course.name}》当前已选/已报 ${dlg.item.course.stdCount ?: "?"} / ${dlg.item.course.limitCount ?: "?"}。预选/抽签轮次超额仍可报名，最终是否成功以教务系统返回结果为准。",
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                        )
                    },
                    dismissButton = { LiquidButton("取消", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton("仍要提交教务", {
                            pendingDialog = null
                            executeOperate(dlg.item, elect = true)
                        }, height = 38.dp)
                    },
                )
            }
            is PendingElectiveDialog.Drop -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("确认退选课程", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = {
                        Text(
                            "确认向教务提交退选《${dlg.item.course.name}》吗？热门课程退选后名额可能立即被其他同学抢占。",
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.body,
                        )
                    },
                    dismissButton = { LiquidButton("再想想", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton(
                            "确认退选",
                            {
                                pendingDialog = null
                                executeOperate(dlg.item, elect = false)
                            },
                            accentColor = iris.hueRose,
                            height = 38.dp,
                        )
                    },
                )
            }
            is PendingElectiveDialog.Captcha -> {
                AlertDialog(
                    onDismissRequest = { pendingDialog = null },
                    containerColor = iris.card,
                    title = { Text("需要图形验证码", fontWeight = FontWeight.Bold, color = iris.ink) },
                    text = { Text(dlg.message, style = MaterialTheme.typography.bodySmall, color = iris.body) },
                    dismissButton = { LiquidButton("关闭", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton("打开官方选课页", {
                            val url = dlg.portalUrl
                            pendingDialog = null
                            officialWebUrl = url
                        }, height = 38.dp)
                    },
                )
            }
        }
    }

    officialWebUrl?.let { url ->
        ElectiveOfficialWebDialog(url = url, onDismiss = { officialWebUrl = null })
    }
}

private fun seatLabel(course: ElectiveCourse): String = when {
    course.stdCount != null && course.limitCount != null -> "${course.stdCount}/${course.limitCount}"
    course.limitCount != null -> "上限 ${course.limitCount}"
    else -> "余量未知"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnnotatedCourseCard(
    item: AnnotatedElectiveCourse,
    busy: Boolean,
    anyBusy: Boolean,
    onAction: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val onlineColor = if (isDark) Color(0xFF34D399) else Color(0xFF16A34A)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val errColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val c = item.course
    val seatsText = seatLabel(c)

    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(16.dp, 2.5f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = c.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = "${fmtElectiveCredit(c.credits)}学分",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = iris.iris,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (item.isSelected) {
                            ElectiveBadge(
                                text = if (c.preElected) "预选课程" else "已选课程",
                                tint = if (c.preElected) warnColor else onlineColor,
                            )
                        }
                        if (c.isOnline) {
                            ElectiveBadge(c.onlineLabel.ifBlank { "线上课程" }, onlineColor)
                        }
                        if (c.publicBucket != null) {
                            ElectiveBadge(
                                text = "${c.publicBucket.shortLabel}${if (item.fillsMissingBucket) " · 缺口" else ""}",
                                tint = if (item.fillsMissingBucket) iris.iris else iris.grey,
                            )
                        } else if (c.category.isNotBlank()) {
                            ElectiveBadge(c.category, iris.grey)
                        }
                        ElectiveBadge(seatsText, if (item.isFull) errColor else iris.hueBlue)
                        if (item.duplicateKind == ElectiveDuplicateKind.ALREADY_PASSED) {
                            ElectiveBadge("已修通过", warnColor)
                        }
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = when {
                        item.isSelected -> errColor.copy(alpha = 0.14f)
                        item.isFull -> iris.chip
                        else -> iris.iris
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !anyBusy) { onAction() },
                ) {
                    Text(
                        text = when {
                            busy -> "处理中…"
                            item.isSelected -> "退选"
                            item.isFull -> "已满"
                            else -> "选课"
                        },
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = when {
                            item.isSelected -> errColor
                            item.isFull -> iris.slate
                            else -> Color.White
                        },
                    )
                }
            }

            val meta = listOf(c.teachers.ifBlank { "教师待定" }, c.campus, c.no.takeIf(String::isNotBlank)?.let { "课号 $it" })
                .filterNotNull()
                .filter(String::isNotBlank)
                .joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp), color = iris.slate)
            if (c.scheduleText.isNotBlank()) {
                Text(c.scheduleText, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp), color = iris.grey)
            }
            if (item.hasConflict) {
                Text(
                    text = "⚠ 时间冲突：${item.conflicts.first().summary}" +
                        if (item.conflicts.size > 1) " 等 ${item.conflicts.size} 处" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = errColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OtherRoundCourseCard(course: ElectiveCourse) {
    val iris = IrisKeepsake.palette
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val okColor = if (isDark) Color(0xFF34D399) else Color(0xFF16A34A)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(16.dp, 2.5f)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(course.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
                Text("${fmtElectiveCredit(course.credits)}学分", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = iris.iris)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ElectiveBadge(if (course.preElected) "预选课程" else "已选课程", if (course.preElected) warnColor else okColor)
                ElectiveBadge("其他轮次", iris.grey)
                if (course.category.isNotBlank()) ElectiveBadge(course.category, iris.grey)
            }
            Text(
                listOf(course.teachers.ifBlank { "教师待定" }, course.campus, course.no.takeIf(String::isNotBlank)?.let { "课号 $it" })
                    .filterNotNull()
                    .filter(String::isNotBlank)
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = iris.slate,
            )
            if (course.scheduleText.isNotBlank()) {
                Text(course.scheduleText, style = MaterialTheme.typography.labelSmall, color = iris.grey)
            }
        }
    }
}

@Composable
private fun ElectiveStateCard(
    title: String,
    subtitle: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = iris.grey, textAlign = TextAlign.Center, lineHeight = 19.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (secondaryLabel != null && onSecondary != null) {
                    LiquidButton(secondaryLabel, onSecondary, primary = false, height = 40.dp, modifier = Modifier.weight(1f))
                }
                LiquidButton(primaryLabel, onPrimary, primary = true, height = 40.dp, modifier = Modifier.weight(1f))
            }
        }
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
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ElectiveOfficialWebDialog(
    url: String,
    title: String = "教务选课官方原页",
    onDismiss: () -> Unit,
) {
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
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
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
