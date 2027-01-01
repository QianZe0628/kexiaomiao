package cn.edu.haust.campusassistant.feature.electives

import cn.edu.haust.campusassistant.feature.assistant.KxmCatFeedbackBus
import cn.edu.haust.campusassistant.feature.assistant.KxmCatFeedbackEvent
import cn.edu.haust.campusassistant.feature.assistant.KxmCatReaction

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import cn.edu.haust.campusassistant.core.designsystem.MiuixNavSpecs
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.academics.BucketProgressStatus
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveAuditResult
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveBucketId
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCard
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCardMode
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveEngine
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveSource
import cn.edu.haust.campusassistant.feature.academics.RoundElectedCourseRef
import com.itos.coui.shape.CouiShape
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// 严格仅保存在内存；禁止写入 SharedPreferences / DataStore / Room / 文件
enum class CourseSelectionTab(val label: String) {
    PUBLIC("公选课"),
    MAJOR("专业课"),
    TIMETABLE("选课课表"),
    ENROLLED("已选"),
}

data class ElectiveBannerUi(
    val isError: Boolean,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

private val SORT_LABELS = mapOf(
    ElectiveSortMode.ONLINE_FIRST to "线上优先 · 按类分组",
    ElectiveSortMode.CREDIT_DESC to "按类 · 学分从高到低",
    ElectiveSortMode.NEED_FIRST to "缺口类别优先",
    ElectiveSortMode.REMAIN_DESC to "剩余名额最多",
    ElectiveSortMode.NO_CONFLICT to "无冲突优先",
)

private val JUNK_PROFILE_NAME = Regex("""^(?:进入选课|选课限制|>{2,}|\s)+$""")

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

private fun cleanProfileLabel(raw: String): String {
    val trimmed = raw.trim().replace(Regex(""">+$"""), "").trim()
    return if (trimmed.isEmpty() || JUNK_PROFILE_NAME.matches(raw.trim())) "" else trimmed
}

private val TERM_PREFIX_REGEX = Regex("""^\s*20\d{2}\s*[-–/]\s*20\d{2}\s*(?:学年)?\s*第?\s*[12一二]\s*学期?\s*""")

private fun shortProfileLabel(name: String): String {
    val cleaned = cleanProfileLabel(name)
    return cleaned.replace(TERM_PREFIX_REGEX, "").trim().ifBlank { cleaned }
}

private fun displayProfileLabels(profiles: List<ElectiveProfile>): List<Pair<ElectiveProfile, String>> {
    val counts = mutableMapOf<String, Int>()
    for (prof in profiles) {
        val key = prof.name.trim()
        counts[key] = (counts[key] ?: 0) + 1
    }
    val seen = mutableMapOf<String, Int>()
    return profiles.map { prof ->
        val raw = prof.name.trim().ifBlank { "选课轮次" }
        val total = counts[raw] ?: 1
        val idx = (seen[raw] ?: 0) + 1
        seen[raw] = idx
        prof to if (total > 1) "$raw ($idx)" else raw
    }
}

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

@Composable
fun CourseSelectionScreen(
    data: CampusSnapshot,
    bottomPadding: Dp,
    initialBucket: PublicElectiveBucketId? = null,
    authSessionVersion: Int = 0,
    onLogin: () -> Unit,
    onOpenEvaluation: (() -> Unit)? = null,
    onRefreshGrades: (() -> Unit)? = null,
    onRefreshCourses: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberNativeHaptics()
    val scope = rememberCoroutineScope()
    val signedIn = data.username.isNotBlank()
    val roundElected by ElectiveSessionStore.roundElectedCourses.collectAsStateWithLifecycle()

    var loadingProfiles by remember { mutableStateOf(false) }
    var profilesJob by remember { mutableStateOf<Job?>(null) }
    var profilesSeq by remember { mutableIntStateOf(0) }
    var profiles by remember { mutableStateOf<List<ElectiveProfile>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var profilesStatus by remember { mutableStateOf("idle") }

    var activeProfile by remember { mutableStateOf<ElectiveProfile?>(null) }
    var loadingCourses by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var loadSeq by remember { mutableIntStateOf(0) }
    var courses by remember { mutableStateOf<List<ElectiveCourse>>(emptyList()) }
    var otherElectedCourses by remember { mutableStateOf<List<ElectiveCourse>>(emptyList()) }
    var hisCourseStates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var courseSubstitutions by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var checkTimeConflict by remember { mutableStateOf<Boolean?>(null) }
    var noRetake by remember { mutableStateOf(false) }
    var manualMajorFilter by remember { mutableStateOf("") }
    var batchProgress by remember { mutableStateOf<String?>(null) }
    var pendingBatchTargets by remember { mutableStateOf<List<Pair<RetakeCoursePlan, RetakeCandidate>>?>(null) }
    var termCreditLimit by remember { mutableStateOf<Double?>(null) }
    var termCreditsElected by remember { mutableStateOf<Double?>(null) }
    var baselineElectedCredits by remember { mutableDoubleStateOf(0.0) }
    var courseNote by remember { mutableStateOf<String?>(null) }
    var coursesStatus by remember { mutableStateOf("idle") }
    var banner by remember { mutableStateOf<ElectiveBannerUi?>(null) }

    var activeTab by remember { mutableStateOf(CourseSelectionTab.PUBLIC) }
    var selectedBucket by remember(initialBucket) { mutableStateOf(initialBucket) }
    var onlyMissing by remember { mutableStateOf(false) }
    var onlyOnline by remember { mutableStateOf(false) }
    var hideConflicts by remember { mutableStateOf(false) }
    var onlyAvailable by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(ElectiveSortMode.ONLINE_FIRST) }
    var query by remember { mutableStateOf("") }

    var operatingId by remember { mutableStateOf<String?>(null) }
    var pendingDialog by remember { mutableStateOf<PendingElectiveDialog?>(null) }
    var officialWebUrl by remember { mutableStateOf<String?>(null) }

    val timetableTerm = remember(data.account?.semesterName, data.courses.items, data.grades.items, data.courses.fetchedAt) {
        PublicElectiveEngine.inferTimetableTerm(
            explicitTerm = data.account?.semesterName.orEmpty(),
            courses = data.courses.items,
            grades = data.grades.items,
            fetchedAtEpochMs = data.courses.fetchedAt,
        )
    }
    val activeRoundTerm = remember(activeProfile, timetableTerm) {
        PublicElectiveEngine.normalizeTerm(
            activeProfile?.term?.ifBlank { activeProfile?.name.orEmpty() }
                ?: activeProfile?.name.orEmpty(),
        ).ifBlank { timetableTerm }
    }

    fun syncSessionStore(profile: ElectiveProfile, list: List<ElectiveCourse>, others: List<ElectiveCourse>) {
        val term = profile.term.ifBlank { timetableTerm }
        val electedRefs = (list.filter { it.elected || it.preElected } + others)
            .distinctBy { it.lessonId }
            .map { it.toRoundRef(profile.id, term) }
        ElectiveSessionStore.replaceRound(profile.id, electedRefs)
    }

    fun applyCourseResponse(
        profile: ElectiveProfile,
        res: ElectiveDataResponse,
        onRetry: (() -> Unit)? = null,
    ) {
        coursesStatus = res.status
        courseNote = res.message.takeIf(String::isNotBlank)
        if (res.ok) {
            courses = res.courses
            otherElectedCourses = res.otherElectedCourses
            hisCourseStates = res.hisCourseStates
            courseSubstitutions = res.courseSubstitutions
            checkTimeConflict = res.checkTimeConflict
            noRetake = res.noRetake
            termCreditLimit = res.termCreditLimit
            termCreditsElected = res.termCreditsElected
            baselineElectedCredits = res.courses.filter { it.elected || it.preElected }.sumOf { it.credits }
            if (profilesStatus == "auth_required") profilesStatus = "ok"
            syncSessionStore(profile, res.courses, res.otherElectedCourses)
            if (res.message.isNotBlank()) {
                banner = ElectiveBannerUi(
                    isError = false,
                    text = res.message,
                    actionLabel = "打开官方原页",
                    onAction = { officialWebUrl = profile.enterUrl },
                )
            }
        } else if (res.authRequired) {
            profilesStatus = "auth_required"
        } else if (res.status != "eval_required" && res.status != "not_open") {
            banner = ElectiveBannerUi(
                isError = true,
                text = res.message.ifBlank { "加载该轮次课程失败，请稍后重试" },
                actionLabel = if (onRetry != null) "重试" else null,
                onAction = onRetry,
            )
        }
    }

    fun loadProfileCourses(profile: ElectiveProfile, force: Boolean = false, reuseCatalog: Boolean = false) {
        val switchingProfile = activeProfile?.id != profile.id
        val seq = ++loadSeq
        loadJob?.cancel()
        activeProfile = profile
        if (!reuseCatalog) {
            loadingCourses = true
            courseNote = null
            banner = null
            if (switchingProfile) {
                courses = emptyList()
                otherElectedCourses = emptyList()
                hisCourseStates = emptyMap()
                courseSubstitutions = emptyMap()
                checkTimeConflict = null
                noRetake = false
                coursesStatus = "loading"
            } else if (coursesStatus == "auth_required") {
                coursesStatus = "loading"
            }
        }
        loadJob = scope.launch {
            try {
                val res = try {
                    EamsElectivesClient.fetchProfileCourses(profile.id, force = force, reuseCatalog = reuseCatalog)
                } catch (ce: CancellationException) {
                    if (!coroutineContext.isActive || seq != loadSeq) throw ce
                    EamsElectivesClient.fetchProfileCourses(profile.id, force = true, reuseCatalog = false)
                }
                if (seq == loadSeq && activeProfile?.id == profile.id) {
                    applyCourseResponse(profile, res, onRetry = { loadProfileCourses(profile, force = true) })
                }
            } catch (ce: CancellationException) {
                if (coroutineContext.isActive && seq == loadSeq && activeProfile?.id == profile.id) {
                    coursesStatus = "error"
                    banner = ElectiveBannerUi(
                        isError = true,
                        text = "教务会话已刷新，本轮课程加载中断，请点击重试",
                        actionLabel = "重试",
                        onAction = { loadProfileCourses(profile, force = true) },
                    )
                } else {
                    throw ce
                }
            } finally {
                if (seq == loadSeq && !reuseCatalog) {
                    loadingCourses = false
                }
            }
        }
    }

    fun loadProfiles(force: Boolean = false) {
        if (!signedIn) return
        val seq = ++profilesSeq
        profilesJob?.cancel()
        loadingProfiles = true
        statusMessage = null
        profilesStatus = "loading"
        if (coursesStatus == "auth_required") coursesStatus = "idle"
        banner = null
        profilesJob = scope.launch {
            try {
                val res = try {
                    EamsElectivesClient.fetchProfiles(force = force)
                } catch (ce: CancellationException) {
                    if (!coroutineContext.isActive || seq != profilesSeq) throw ce
                    EamsElectivesClient.fetchProfiles(force = true)
                }
                if (seq != profilesSeq) return@launch
                profiles = res.profiles
                profilesStatus = res.status
                statusMessage = res.message.takeIf(String::isNotBlank)
                if (res.ok && res.profiles.isNotEmpty()) {
                    val keep = activeProfile?.let { cur -> res.profiles.firstOrNull { it.id == cur.id } }
                    val target = keep
                        ?: res.profiles.firstOrNull { it.open && Regex("公选|通识").containsMatchIn(it.name) }
                        ?: res.profiles.firstOrNull { it.open }
                        ?: res.profiles.first()
                    loadProfileCourses(target, force = force)
                }
            } catch (ce: CancellationException) {
                if (coroutineContext.isActive && seq == profilesSeq) {
                    profilesStatus = "error"
                    statusMessage = "教务会话已刷新，请点击右上角刷新重试"
                } else {
                    throw ce
                }
            } finally {
                if (seq == profilesSeq) loadingProfiles = false
            }
        }
    }

    LaunchedEffect(data.username) {
        profilesJob?.cancel()
        profilesSeq++
        loadingProfiles = false
        profilesStatus = "idle"
        loadJob?.cancel()
        loadSeq++
        loadingCourses = false
        coursesStatus = "idle"
        activeProfile = null
        courses = emptyList()
        otherElectedCourses = emptyList()
        hisCourseStates = emptyMap()
        courseSubstitutions = emptyMap()
        checkTimeConflict = null
        noRetake = false
        manualMajorFilter = ""
        batchProgress = null
        pendingBatchTargets = null
        profiles = emptyList()
        termCreditLimit = null
        termCreditsElected = null
        baselineElectedCredits = 0.0
        banner = null
        if (signedIn) loadProfiles(force = false)
    }

    var handledAuthVersion by remember { mutableIntStateOf(authSessionVersion) }
    LaunchedEffect(authSessionVersion) {
        if (authSessionVersion != handledAuthVersion) {
            handledAuthVersion = authSessionVersion
            if (signedIn) {
                loadJob?.cancel()
                loadSeq++
                loadingCourses = false
                coursesStatus = "idle"
                banner = null
                loadProfiles(force = true)
            }
        }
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

    val retakePlan = remember(
        annotated,
        data.grades.items,
        data.courses.items,
        otherElectedCourses,
        hisCourseStates,
        courseSubstitutions,
        activeRoundTerm,
        timetableTerm,
        checkTimeConflict,
        activeProfile?.notice,
        noRetake,
        manualMajorFilter,
    ) {
        ElectivesEngine.buildRetakePlan(
            annotatedCourses = annotated,
            grades = data.grades.items,
            timetableCourses = data.courses.items,
            otherElectedCourses = otherElectedCourses,
            hisCourseStates = hisCourseStates,
            courseSubstitutions = courseSubstitutions,
            targetTerm = activeRoundTerm,
            timetableTerm = timetableTerm,
            checkTimeConflict = checkTimeConflict,
            profileNotice = activeProfile?.notice.orEmpty(),
            noRetake = noRetake,
            manualMajorFilter = manualMajorFilter,
        )
    }
    val suggestedRetakeProfile = remember(profiles, activeProfile?.id) {
        ElectivesEngine.findPreferredRetakeProfile(profiles, activeProfile?.id)
    }

    val currentRoundCredits = remember(annotated) {
        annotated.filter { it.isSelected }.sumOf { it.course.credits }
    }
    val liveTermCredits = remember(termCreditsElected, currentRoundCredits, baselineElectedCredits, annotated, otherElectedCourses) {
        termCreditsElected?.let { base -> (base + (currentRoundCredits - baselineElectedCredits)).coerceAtLeast(0.0) }
            ?: (annotated.filter { it.isSelected }.map { it.course } + otherElectedCourses)
                .distinctBy { it.lessonId }
                .sumOf { it.credits }
    }

    fun executeOperate(item: AnnotatedElectiveCourse, elect: Boolean) {
        val prof = activeProfile ?: return
        if (operatingId != null) return
        val lessonId = item.course.lessonId
        operatingId = lessonId
        banner = null
        scope.launch {
            try {
                val res = EamsElectivesClient.operateCourse(prof.id, lessonId, elect)
                operatingId = null
                if (res.ok) {
                    haptics.perform(if (elect) HapticKind.CONFIRM else HapticKind.HEAVY)
                    KxmCatFeedbackBus.emit(KxmCatFeedbackEvent("elective_ok:$lessonId:${System.currentTimeMillis()}", KxmCatReaction.SUCCESS_NOD))
                    Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                    courses = courses.map {
                        if (it.lessonId == lessonId) {
                            it.copy(elected = elect, preElected = if (elect) it.preElected else false)
                        } else it
                    }
                    syncSessionStore(prof, courses, otherElectedCourses)
                    onRefreshCourses?.invoke()
                    val refreshed = EamsElectivesClient.fetchProfileCourses(prof.id, force = true, reuseCatalog = true)
                    if (activeProfile?.id == prof.id && refreshed.ok) {
                        applyCourseResponse(prof, refreshed)
                    }
                } else if (res.captchaRequired) {
                    haptics.perform(HapticKind.REJECT)
                    pendingDialog = PendingElectiveDialog.Captcha(res.message, EamsElectivesClient.activePortalUrl(prof.enterUrl))
                } else if (res.authRequired) {
                    haptics.perform(HapticKind.REJECT)
                    profilesStatus = "auth_required"
                    banner = ElectiveBannerUi(
                        isError = true,
                        text = res.message.ifBlank { "教务登录已过期，请重新登录" },
                        actionLabel = "重新登录",
                        onAction = onLogin,
                    )
                } else if (res.status == "eval_required") {
                    coursesStatus = "eval_required"
                    banner = ElectiveBannerUi(
                        isError = false,
                        text = res.message.ifBlank { "请先完成本学期终结性评教" },
                        actionLabel = if (onOpenEvaluation != null) "去完成评教" else "打开官方原页",
                        onAction = { onOpenEvaluation?.invoke() ?: run { officialWebUrl = EamsElectivesClient.activePortalUrl(prof.enterUrl) } },
                    )
                } else if (res.status == "error") {
                    // 结果不明确：自动重拉实时已选状态核对是否实际成功
                    val check = EamsElectivesClient.fetchProfileCourses(prof.id, force = true, reuseCatalog = true)
                    if (activeProfile?.id == prof.id && check.ok) {
                        applyCourseResponse(prof, check)
                    }
                    banner = ElectiveBannerUi(
                        isError = false,
                        text = res.message.ifBlank { "未能确认操作结果，已自动刷新已选课程，请核对后再决定是否重试。" },
                        actionLabel = "打开官方原页",
                        onAction = { officialWebUrl = EamsElectivesClient.activePortalUrl(prof.enterUrl) },
                    )
                } else {
                    haptics.perform(HapticKind.REJECT)
                    banner = ElectiveBannerUi(
                        isError = true,
                        text = res.message.ifBlank { "教务拒绝了本次操作" },
                        actionLabel = "刷新已选课程",
                        onAction = { loadProfileCourses(prof, force = true, reuseCatalog = true) },
                    )
                }
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                banner = ElectiveBannerUi(
                    isError = false,
                    text = "教务会话正在刷新，请先刷新已选课程确认结果",
                    actionLabel = "刷新",
                    onAction = { loadProfileCourses(prof, force = true, reuseCatalog = true) },
                )
            } finally {
                if (operatingId == lessonId) operatingId = null
            }
        }
    }

    fun executeBatchRetake(targets: List<Pair<RetakeCoursePlan, RetakeCandidate>>) {
        val prof = activeProfile ?: return
        if (operatingId != null || batchProgress != null || targets.isEmpty()) return
        banner = null
        scope.launch {
            var successCount = 0
            val failures = mutableListOf<String>()
            var abortedByGate = false
            try {
                for ((idx, pair) in targets.withIndex()) {
                    val (plan, candidate) = pair
                    val lessonId = candidate.annotated.course.lessonId
                    operatingId = lessonId
                    batchProgress = "正在提交 (${idx + 1}/${targets.size})：${plan.courseName}…"
                    val res = EamsElectivesClient.operateCourse(prof.id, lessonId, true)
                    when {
                        res.ok -> {
                            successCount++
                            courses = courses.map {
                                if (it.lessonId == lessonId) it.copy(elected = true) else it
                            }
                            syncSessionStore(prof, courses, otherElectedCourses)
                        }
                        res.authRequired -> {
                            abortedByGate = true
                            profilesStatus = "auth_required"
                            banner = ElectiveBannerUi(
                                isError = true,
                                text = res.message.ifBlank { "教务登录已过期，请重新登录" },
                                actionLabel = "重新登录",
                                onAction = onLogin,
                            )
                            break
                        }
                        res.captchaRequired -> {
                            abortedByGate = true
                            pendingDialog = PendingElectiveDialog.Captcha(res.message, prof.enterUrl)
                            break
                        }
                        res.status == "eval_required" -> {
                            abortedByGate = true
                            coursesStatus = "eval_required"
                            banner = ElectiveBannerUi(
                                isError = false,
                                text = res.message.ifBlank { "请先完成本学期终结性评教" },
                                actionLabel = if (onOpenEvaluation != null) "去完成评教" else "打开官方原页",
                                onAction = { onOpenEvaluation?.invoke() ?: run { officialWebUrl = prof.enterUrl } },
                            )
                            break
                        }
                        res.status == "rate_limited" -> {
                            failures += "${plan.courseName}：${res.message.ifBlank { "操作过于频繁" }.take(28)}"
                            break
                        }
                        else -> {
                            failures += "${plan.courseName}：${res.message.ifBlank { "教务拒绝" }.take(28)}"
                        }
                    }
                }
            } finally {
                operatingId = null
                batchProgress = null
            }
            if (!abortedByGate) {
                if (successCount > 0) onRefreshCourses?.invoke()
                val refreshed = EamsElectivesClient.fetchProfileCourses(prof.id, force = true, reuseCatalog = true)
                if (activeProfile?.id == prof.id && refreshed.ok) {
                    applyCourseResponse(prof, refreshed)
                }
                val summary = buildString {
                    append("批量重修完成：成功 $successCount 门")
                    if (failures.isNotEmpty()) {
                        append("，未成功 ${failures.size} 门（")
                        append(failures.take(3).joinToString("；"))
                        if (failures.size > 3) append("…")
                        append("）")
                    }
                }
                haptics.perform(if (failures.isEmpty() && successCount > 0) HapticKind.CONFIRM else HapticKind.REJECT)
                banner = ElectiveBannerUi(
                    isError = failures.isNotEmpty() && successCount == 0,
                    text = summary,
                    actionLabel = if (failures.isNotEmpty()) "刷新已选课程" else null,
                    onAction = if (failures.isNotEmpty()) ({ loadProfileCourses(prof, force = true, reuseCatalog = true) }) else null,
                )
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
            item.isFull ->
                pendingDialog = PendingElectiveDialog.Full(item)
            item.hasConflict ->
                pendingDialog = PendingElectiveDialog.Conflict(item)
            item.duplicateKind == ElectiveDuplicateKind.ALREADY_PASSED ->
                pendingDialog = PendingElectiveDialog.Duplicate(item)
            item.course.isPublicElective && item.bucketStatus != null && item.bucketStatus != BucketProgressStatus.MISSING ->
                pendingDialog = PendingElectiveDialog.BucketDone(item)
            else -> executeOperate(item, elect = true)
        }
    }

    val isEvalRequired = profilesStatus == "eval_required" || coursesStatus == "eval_required"
    val isAuthRequired = !signedIn || profilesStatus == "auth_required" || coursesStatus == "auth_required"
    val isConnectionError = !isAuthRequired && !isEvalRequired && (
        profilesStatus == "error" ||
            (activeProfile != null && coursesStatus == "error" && courses.isEmpty())
    )
    val isNotOpen = !isConnectionError && (
        profilesStatus == "not_open" ||
            coursesStatus == "not_open" ||
            (activeProfile != null && !activeProfile!!.open && courses.isEmpty())
    )

    CourseSelectionContent(
        profiles = profiles,
        activeProfile = activeProfile,
        annotated = annotated,
        otherElectedCourses = otherElectedCourses,
        liveAudit = liveAudit,
        termCreditLimit = termCreditLimit,
        liveTermCredits = liveTermCredits,
        activeRoundTerm = activeRoundTerm,
        loading = loadingProfiles || loadingCourses,
        loadingCourses = loadingCourses,
        operatingId = operatingId,
        statusMessage = courseNote ?: statusMessage,
        banner = banner,
        isAuthRequired = isAuthRequired,
        signedIn = signedIn,
        isEvalRequired = isEvalRequired,
        isConnectionError = isConnectionError,
        isNoProfiles = activeProfile == null && !loadingProfiles,
        isNotOpen = isNotOpen,
        activeTab = activeTab,
        onTabChange = { activeTab = it },
        retakePlan = retakePlan,
        suggestedRetakeProfile = suggestedRetakeProfile,
        manualMajorFilter = manualMajorFilter,
        onManualMajorFilterChange = { manualMajorFilter = it },
        batchProgress = batchProgress,
        onBatchRetakeClick = { targets -> pendingBatchTargets = targets },
        selectedBucket = selectedBucket,
        onSelectBucket = { selectedBucket = it },
        onlyMissing = onlyMissing,
        onToggleMissing = { onlyMissing = !onlyMissing },
        onlyOnline = onlyOnline,
        onToggleOnline = { onlyOnline = !onlyOnline },
        hideConflicts = hideConflicts,
        onToggleHideConflicts = { hideConflicts = !hideConflicts },
        onlyAvailable = onlyAvailable,
        onToggleAvailable = { onlyAvailable = !onlyAvailable },
        sortMode = sortMode,
        onSortModeChange = { sortMode = it },
        query = query,
        onQueryChange = { query = it },
        bottomPadding = bottomPadding,
        onSelectProfile = { prof ->
            if (activeProfile?.id != prof.id || (!loadingCourses && coursesStatus != "ok")) {
                loadProfileCourses(prof, force = activeProfile?.id == prof.id)
            }
        },
        onRefresh = {
            val cur = activeProfile
            if (cur != null && !isAuthRequired) loadProfileCourses(cur, force = true)
            else loadProfiles(force = true)
        },
        onOpenPortal = {
            officialWebUrl = EamsElectivesClient.activePortalUrl(activeProfile?.enterUrl ?: EamsElectivesClient.PORTAL_URL)
        },
        onLogin = onLogin,
        onOpenEvaluation = onOpenEvaluation,
        onRefreshGrades = onRefreshGrades,
        onCourseAction = ::handleCourseAction,
        onViewOnlineCandidates = {
            activeTab = CourseSelectionTab.PUBLIC
            onlyOnline = true
        },
        onBack = onBack,
    )

    pendingDialog?.let { dlg ->
        val iris = IrisKeepsake.palette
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
                            if (checkTimeConflict == true) {
                                Text(
                                    "提示：当前轮次已开启时间冲突检查（一/二轮通常会被教务拦截；冲突重修课一般需等到第三轮/重修轮次选报）。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iris.hueRose,
                                )
                            }
                        }
                    },
                    dismissButton = { LiquidButton("取消", { pendingDialog = null }, primary = false, height = 38.dp) },
                    confirmButton = {
                        LiquidButton("仍要提交教务", { pendingDialog = null; executeOperate(dlg.item, true) }, height = 38.dp)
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
                        LiquidButton("确认仍要选", { pendingDialog = null; executeOperate(dlg.item, true) }, height = 38.dp)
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
                        LiquidButton("确认仍要选", { pendingDialog = null; executeOperate(dlg.item, true) }, height = 38.dp)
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
                        LiquidButton("仍要提交教务", { pendingDialog = null; executeOperate(dlg.item, true) }, height = 38.dp)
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
                        LiquidButton("确认退选", { pendingDialog = null; executeOperate(dlg.item, false) }, accentColor = iris.hueRose, height = 38.dp)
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

    pendingBatchTargets?.let { targets ->
        val iris = IrisKeepsake.palette
        val conflictCount = targets.count { it.second.annotated.hasConflict }
        AlertDialog(
            onDismissRequest = { pendingBatchTargets = null },
            containerColor = iris.card,
            title = { Text("确认一键顺序选入重修班", fontWeight = FontWeight.Bold, color = iris.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        "将依次向教务提交以下 ${targets.size} 门挂科课程的推荐教学班（每次请求自动间隔 1.2s）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.body,
                    )
                    targets.forEach { (plan, cand) ->
                        val c = cand.annotated.course
                        val audience = buildAudienceSummary(c)
                        val seat = seatShortLabel(c)
                        val tag = buildList {
                            if (cand.isPreferredMajor) add("本专业推荐")
                            if (cand.annotated.hasConflict) add("有冲突") else add("无冲突")
                            add(seat)
                        }.joinToString(" · ")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(iris.chip)
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                "${plan.courseName}（${c.no.ifBlank { c.code }}）",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                            Text(
                                listOf(c.teachers.ifBlank { "教师待定" }, audience).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.slate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(tag, style = MaterialTheme.typography.labelSmall, color = if (cand.annotated.hasConflict) iris.hueRose else iris.iris)
                        }
                    }
                    if (checkTimeConflict == true && conflictCount > 0) {
                        Text(
                            "注意：当前轮次开启严格时间冲突检查，其中 $conflictCount 门存在冲突，第一/二轮通常会被教务拦截，建议在第三轮/重修轮次提交。",
                            style = MaterialTheme.typography.labelSmall,
                            color = iris.hueRose,
                        )
                    }
                }
            },
            dismissButton = { LiquidButton("取消", { pendingBatchTargets = null }, primary = false, height = 38.dp) },
            confirmButton = {
                LiquidButton(
                    text = if (checkTimeConflict == true && conflictCount > 0) "仍要顺序尝试" else "确认顺序提交",
                    onClick = {
                        val list = targets
                        pendingBatchTargets = null
                        executeBatchRetake(list)
                    },
                    height = 38.dp,
                )
            },
        )
    }

    officialWebUrl?.let { url ->
        ElectiveOfficialWebDialog(
            url = url,
            onDismiss = {
                officialWebUrl = null
                runCatching { CookieManager.getInstance().flush() }
                if (signedIn) {
                    val cur = activeProfile
                    if (cur != null && profilesStatus == "ok") {
                        loadProfileCourses(cur, force = true)
                    } else {
                        loadProfiles(force = true)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseSelectionContent(
    profiles: List<ElectiveProfile>,
    activeProfile: ElectiveProfile?,
    annotated: List<AnnotatedElectiveCourse>,
    otherElectedCourses: List<ElectiveCourse>,
    liveAudit: PublicElectiveAuditResult,
    termCreditLimit: Double?,
    liveTermCredits: Double,
    activeRoundTerm: String,
    loading: Boolean = false,
    loadingCourses: Boolean = false,
    operatingId: String? = null,
    statusMessage: String? = null,
    banner: ElectiveBannerUi? = null,
    isAuthRequired: Boolean = false,
    signedIn: Boolean = true,
    isEvalRequired: Boolean = false,
    isConnectionError: Boolean = false,
    isNoProfiles: Boolean = false,
    isNotOpen: Boolean = false,
    activeTab: CourseSelectionTab = CourseSelectionTab.PUBLIC,
    onTabChange: (CourseSelectionTab) -> Unit = {},
    retakePlan: RetakePlanSummary? = null,
    suggestedRetakeProfile: ElectiveProfile? = null,
    manualMajorFilter: String = "",
    onManualMajorFilterChange: (String) -> Unit = {},
    batchProgress: String? = null,
    onBatchRetakeClick: (List<Pair<RetakeCoursePlan, RetakeCandidate>>) -> Unit = {},
    selectedBucket: PublicElectiveBucketId? = null,
    onSelectBucket: (PublicElectiveBucketId?) -> Unit = {},
    onlyMissing: Boolean = false,
    onToggleMissing: () -> Unit = {},
    onlyOnline: Boolean = false,
    onToggleOnline: () -> Unit = {},
    hideConflicts: Boolean = false,
    onToggleHideConflicts: () -> Unit = {},
    onlyAvailable: Boolean = false,
    onToggleAvailable: () -> Unit = {},
    sortMode: ElectiveSortMode = ElectiveSortMode.ONLINE_FIRST,
    onSortModeChange: (ElectiveSortMode) -> Unit = {},
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    bottomPadding: Dp = 24.dp,
    onSelectProfile: (ElectiveProfile) -> Unit = {},
    onRefresh: () -> Unit = {},
    onOpenPortal: () -> Unit = {},
    onLogin: () -> Unit = {},
    onOpenEvaluation: (() -> Unit)? = null,
    onRefreshGrades: (() -> Unit)? = null,
    onCourseAction: (AnnotatedElectiveCourse) -> Unit = {},
    onViewOnlineCandidates: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val iris = IrisKeepsake.palette
    val haptics = rememberNativeHaptics()
    val dark = LocalIsDarkTheme.current
    val okGreen = if (dark) Color(0xFF4ADE80) else Color(0xFF188C54)
    val warnInk = if (dark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val errInk = if (dark) Color(0xFFFB7185) else Color(0xFFC2354A)

    var sortMenuOpen by remember { mutableStateOf(false) }
    var collapsedGroups by remember { mutableStateOf<Set<String>>(emptySet()) }
    var flatLimit by remember(activeProfile?.id, activeTab, selectedBucket, query, sortMode, onlyMissing, onlyOnline, hideConflicts, onlyAvailable) {
        mutableIntStateOf(60)
    }

    val labeledProfiles = remember(profiles) { displayProfileLabels(profiles) }
    val cleanSub = cleanProfileLabel(activeProfile?.name.orEmpty()).ifBlank {
        activeRoundTerm.ifBlank { "直连教务 · 仅内存计算" }
    }

    val totalEnrolledCount = remember(annotated, otherElectedCourses) {
        annotated.count { it.isSelected } + otherElectedCourses.size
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
    val shouldGroupPublic = activeTab == CourseSelectionTab.PUBLIC &&
        selectedBucket == null &&
        sortMode != ElectiveSortMode.REMAIN_DESC &&
        sortMode != ElectiveSortMode.NO_CONFLICT
    val publicGroups = remember(filteredCourses, shouldGroupPublic) {
        if (shouldGroupPublic) ElectivesEngine.groupPublicElectiveCourses(filteredCourses)
        else emptyList()
    }
    val pendingRetakeIds = remember(retakePlan) {
        retakePlan?.items
            ?.filter { it.status == RetakeStatus.PENDING }
            ?.flatMap { p -> p.candidates.map { it.annotated.course.lessonId } }
            ?.toSet()
            .orEmpty()
    }

    val timetableGridUi = remember(activeTab, annotated, otherElectedCourses, liveTermCredits, termCreditLimit) {
        if (activeTab != CourseSelectionTab.TIMETABLE) {
            ElectiveTimetableGridUi(
                units = emptyList(),
                cells = emptyMap(),
                termCredits = liveTermCredits,
                termCreditLimit = termCreditLimit,
            )
        } else {
            val raw = ElectivesEngine.buildElectiveTimetableGrid(annotated, otherElectedCourses)
            val otherIds = otherElectedCourses.map { it.lessonId }.toSet()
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
                            a.course.toTimetableCourseUi(
                                hasConflict = a.hasConflict,
                                fillsMissingBucket = a.fillsMissingBucket,
                                seatText = seatShortLabel(a.course),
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
    }

    val isUnavailable = isAuthRequired || isEvalRequired || isConnectionError || isNoProfiles || (isNotOpen && !loadingCourses)

    LiquidDetailScaffold(
        title = "选课中心",
        subtitle = cleanSub,
        onBack = onBack,
        modifier = Modifier.background(iris.ground),
        actions = {
            Surface(
                shape = CircleShape,
                color = iris.card,
                border = BorderStroke(0.75.dp, iris.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onOpenPortal() },
            ) {
                Text(
                    text = "官方原页",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = iris.iris,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            LiquidCircleButton(
                onClick = onRefresh,
                size = 38.dp,
                contentDescription = "刷新选课",
            ) {
                Icon(Icons.Outlined.Refresh, null, Modifier.align(Alignment.Center).size(18.dp), tint = iris.ink)
            }
        },
    ) { insets ->
        val density = LocalDensity.current
        var prevTabOrdinal by remember { mutableIntStateOf(activeTab.ordinal) }
        val tabSlideX = remember { Animatable(0f) }
        LaunchedEffect(activeTab) {
            val prev = prevTabOrdinal
            val next = activeTab.ordinal
            if (next != prev) {
                val shiftPx = with(density) { (if (next > prev) 44.dp else (-44).dp).toPx() }
                prevTabOrdinal = next
                tabSlideX.snapTo(shiftPx)
                tabSlideX.animateTo(0f, MiuixNavSpecs.tabSlideSpring)
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .imeNestedScroll()
                .graphicsLayer { translationX = tabSlideX.value },
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 8.dp,
                end = IrisDimens.SidePadding,
                bottom = bottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "cs_privacy") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Shield, null, tint = okGreen, modifier = Modifier.size(14.dp))
                    Text(
                        text = "直连教务 · 仅内存计算 · 零信息存储",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = iris.slate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val termLabel = activeProfile?.term?.ifBlank { activeRoundTerm }.orEmpty().ifBlank { activeRoundTerm }
                    if (termLabel.isNotBlank()) {
                        Text(
                            text = termLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = iris.grey,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (loading) {
                item(key = "cs_loading_bar") {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = iris.iris,
                        trackColor = iris.chip,
                    )
                }
            }

            banner?.let { b ->
                item(key = "cs_banner") {
                    val accent = if (b.isError) errInk else warnInk
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = 0.13f),
                        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = b.text,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = accent,
                                modifier = Modifier.weight(1f),
                            )
                            if (b.actionLabel != null && b.onAction != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = iris.iris,
                                    modifier = Modifier.clip(CircleShape).clickable { b.onAction.invoke() },
                                ) {
                                    Text(
                                        text = b.actionLabel,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (labeledProfiles.size > 1) {
                item(key = "cs_rounds") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        labeledProfiles.forEach { (prof, label) ->
                            val selected = activeProfile?.id == prof.id
                            Surface(
                                shape = CircleShape,
                                color = if (selected) iris.irisTint else iris.card,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) iris.iris.copy(alpha = 0.48f) else iris.hairline,
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.perform(HapticKind.CLICK)
                                        onSelectProfile(prof)
                                    },
                            ) {
                                Text(
                                    text = label,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) iris.iris else iris.body,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (isUnavailable) {
                item(key = "cs_audit_expanded") {
                    PublicElectiveCard(
                        audit = liveAudit,
                        mode = PublicElectiveCardMode.EXPANDED,
                        onOpenElectivesForBucket = { bucket ->
                            onSelectBucket(bucket)
                            onTabChange(CourseSelectionTab.PUBLIC)
                        },
                        onSyncGrades = onRefreshGrades,
                    )
                }

                when {
                    isAuthRequired -> item(key = "cs_auth") {
                        ElectiveStateCard(
                            title = if (!signedIn) "请先登录教务系统" else "教务登录已过期",
                            subtitle = "选课中心直接复用本机教务登录态访问河科大教务系统，所有选课数据仅在内存计算。",
                            primaryLabel = "前往登录教务",
                            onPrimary = onLogin,
                            secondaryLabel = "打开官方原页",
                            onSecondary = onOpenPortal,
                        )
                    }
                    isEvalRequired -> item(key = "cs_eval_required") {
                        ElectiveStateCard(
                            title = "请先完成本学期评教",
                            subtitle = statusMessage ?: "教务系统要求先完成终结性评教后方可进入选课。",
                            primaryLabel = if (onOpenEvaluation != null) "前往终结性评教" else "重新检查",
                            onPrimary = { onOpenEvaluation?.invoke() ?: onRefresh() },
                            secondaryLabel = "打开官方原页",
                            onSecondary = onOpenPortal,
                        )
                    }
                    isConnectionError -> item(key = "cs_conn_error") {
                        ElectiveStateCard(
                            title = "暂时无法连接教务系统",
                            subtitle = statusMessage ?: "未能连接到河科大教务系统，已支持校内直连与 WebVPN 自动切换，请检查网络或重新验证教务会话后重试。",
                            primaryLabel = "重试连接",
                            onPrimary = onRefresh,
                            secondaryLabel = "打开官方原页",
                            onSecondary = onOpenPortal,
                            tertiaryLabel = "重新验证教务登录",
                            onTertiary = onLogin,
                        )
                    }
                    else -> item(key = "cs_not_open") {
                        ElectiveStateCard(
                            title = "当前不在教务选课开放时间",
                            subtitle = statusMessage ?: "暂未读取到开放的选课轮次，可重新检查或打开官方原页核对。",
                            primaryLabel = "重新检查",
                            onPrimary = onRefresh,
                            secondaryLabel = "打开官方原页",
                            onSecondary = onOpenPortal,
                        )
                    }
                }
            } else {
                // 4-tab bar BEFORE interactive PublicElectiveCard (1:1 with original)
                item(key = "cs_tabs") {
                    val publicLabel = if (liveAudit.remainingTotal > 1e-6) {
                        "公选·缺${fmtElectiveCredit(liveAudit.remainingTotal)}"
                    } else {
                        "公选课"
                    }
                    val pendingRetakeCount = retakePlan?.pendingCount ?: 0
                    val majorLabel = if (pendingRetakeCount > 0) {
                        "专业·重$pendingRetakeCount"
                    } else {
                        CourseSelectionTab.MAJOR.label
                    }
                    val labels = listOf(
                        publicLabel,
                        majorLabel,
                        CourseSelectionTab.TIMETABLE.label,
                        "已选 ($totalEnrolledCount)",
                    )
                    LiquidSegmentedControl(
                        items = labels,
                        selectedIndex = activeTab.ordinal,
                        onSelect = { onTabChange(CourseSelectionTab.entries[it]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // PublicElectiveCard(INTERACTIVE) ONLY inside PUBLIC tab
                if (activeTab == CourseSelectionTab.PUBLIC) {
                    item(key = "cs_audit_interactive") {
                        PublicElectiveCard(
                            audit = liveAudit,
                            mode = PublicElectiveCardMode.INTERACTIVE,
                            activeBucket = selectedBucket,
                            onSelectBucket = onSelectBucket,
                            onSyncGrades = onRefreshGrades,
                        )
                    }
                }

                // RetakeQuickCard ONLY inside MAJOR tab when there are failed non-public courses
                if (activeTab == CourseSelectionTab.MAJOR && retakePlan != null && retakePlan.items.isNotEmpty()) {
                    item(key = "cs_retake_card") {
                        RetakeQuickCard(
                            plan = retakePlan,
                            activeProfileName = activeProfile?.name.orEmpty(),
                            loadingCourses = loadingCourses,
                            suggestedProfile = suggestedRetakeProfile,
                            manualMajorFilter = manualMajorFilter,
                            onManualMajorFilterChange = onManualMajorFilterChange,
                            operatingId = operatingId,
                            batchProgress = batchProgress,
                            onSelectProfile = onSelectProfile,
                            onCourseAction = onCourseAction,
                            onBatchRetakeClick = onBatchRetakeClick,
                        )
                    }
                }

                if (activeTab == CourseSelectionTab.TIMETABLE) {
                    item(key = "cs_timetable") {
                        ElectiveTimetableSection(
                            grid = timetableGridUi,
                            operatingLessonId = operatingId,
                            onElectCourse = { ttCourse ->
                                annotated.firstOrNull { it.course.lessonId == ttCourse.lessonId }
                                    ?.let(onCourseAction)
                            },
                            onDropCourse = { ttCourse ->
                                annotated.firstOrNull { it.course.lessonId == ttCourse.lessonId }
                                    ?.let(onCourseAction)
                            },
                            onViewOnlineCandidates = onViewOnlineCandidates,
                        )
                    }
                } else {
                    item(key = "cs_toolbar") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = iris.card,
                                    border = BorderStroke(1.dp, iris.iris.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { sortMenuOpen = !sortMenuOpen },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Outlined.Tune, null, tint = iris.iris, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = "排序：${SORT_LABELS[sortMode] ?: "线上优先 · 按类分组"}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = iris.iris,
                                        )
                                    }
                                }
                                Text(
                                    text = "共 ${filteredCourses.size} 门",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = iris.grey,
                                )
                            }
                            if (sortMenuOpen) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = iris.card,
                                    border = BorderStroke(0.75.dp, iris.hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    FlowRow(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ElectiveSortMode.entries.forEach { mode ->
                                            LiquidChip(
                                                text = SORT_LABELS[mode] ?: mode.name,
                                                selected = sortMode == mode,
                                                onClick = {
                                                    onSortModeChange(mode)
                                                    sortMenuOpen = false
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (activeTab == CourseSelectionTab.PUBLIC) {
                                    ElectiveFilterPill("只看缺口", onlyMissing, onToggleMissing)
                                }
                                ElectiveFilterPill("仅线上", onlyOnline, onToggleOnline)
                                ElectiveFilterPill("隐藏冲突", hideConflicts, onToggleHideConflicts)
                                ElectiveFilterPill("有余量", onlyAvailable, onToggleAvailable)
                            }
                            // Unified Winter search box
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = iris.card,
                                border = BorderStroke(0.75.dp, iris.hairline),
                                modifier = Modifier.fillMaxWidth().height(42.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.Search, null, tint = iris.grey, modifier = Modifier.size(16.dp))
                                    BasicTextField(
                                        value = query,
                                        onValueChange = onQueryChange,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(color = iris.ink, fontSize = 13.5.sp),
                                        cursorBrush = SolidColor(iris.iris),
                                        modifier = Modifier.weight(1f),
                                        decorationBox = { inner ->
                                            Box {
                                                if (query.isEmpty()) {
                                                    Text(
                                                        if (activeTab == CourseSelectionTab.MAJOR) {
                                                            "搜索课程名、教师、专业、行政班或代码…"
                                                        } else {
                                                            "搜索课程名、教师、类别或代码…"
                                                        },
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                                        color = iris.grey,
                                                    )
                                                }
                                                inner()
                                            }
                                        },
                                    )
                                    if (query.isNotEmpty()) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "清空",
                                            tint = iris.grey,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .clickable { onQueryChange("") }
                                                .padding(3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (publicGroups.isNotEmpty()) {
                        publicGroups.forEach { group ->
                            val gKey = group.bucket?.name ?: "other"
                            val collapsed = gKey in collapsedGroups
                            val bucketTitle = group.bucket?.label ?: "其他公选课"
                            val progress = liveAudit.buckets.firstOrNull { it.id == group.bucket }
                            val onlineCount = group.courses.count { it.course.isOnline }
                            item(key = "grp_$gKey") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = iris.card,
                                    border = BorderStroke(0.75.dp, iris.hairline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            collapsedGroups = if (collapsed) collapsedGroups - gKey else collapsedGroups + gKey
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = bucketTitle,
                                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = iris.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            progress?.let { p ->
                                                val (clsColor, text) = when {
                                                    p.status == BucketProgressStatus.DONE -> okGreen to "已修满"
                                                    p.status == BucketProgressStatus.IN_PROGRESS -> warnInk to "在修可齐"
                                                    p.earnedCredits > 0 || p.inProgressCredits > 0 -> warnInk to "差${fmtElectiveCredit(p.remainingCredits)}分"
                                                    else -> errInk to "缺${fmtElectiveCredit(p.remainingCredits)}分"
                                                }
                                                ElectiveBadge(text, clsColor)
                                            }
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "${group.courses.size} 门" + if (onlineCount > 0) " · $onlineCount 线上" else "",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontFeatureSettings = "tnum"),
                                                color = iris.slate,
                                            )
                                            Text(
                                                text = if (collapsed) "展开" else "收起",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = iris.iris,
                                            )
                                        }
                                    }
                                }
                            }
                            if (!collapsed) {
                                items(group.courses.take(flatLimit), key = { "pub_${it.course.lessonId}" }) { item ->
                                    Box(
                                        Modifier.animateItem(
                                            fadeInSpec = tween(260),
                                            placementSpec = MiuixNavSpecs.listPlacementSpring,
                                            fadeOutSpec = tween(220),
                                        ),
                                    ) {
                                        AnnotatedCourseCard(
                                            item = item,
                                            busy = operatingId == item.course.lessonId,
                                            anyBusy = operatingId != null,
                                            onAction = { onCourseAction(item) },
                                        )
                                    }
                                }
                            }
                        }
                    } else if (filteredCourses.isEmpty() && !(activeTab == CourseSelectionTab.ENROLLED && otherElectedCourses.isNotEmpty())) {
                        item(key = "cs_empty") {
                            IrisCard(Modifier.fillMaxWidth()) {
                                Text(
                                    text = when {
                                        loadingCourses -> "正在加载当前轮次课程列表…"
                                        activeTab == CourseSelectionTab.ENROLLED -> "本轮暂未选入课程，切换到「公选课」或「专业课」即可浏览。"
                                        else -> "没有符合当前筛选条件的课程，可尝试取消筛选或更换关键词。"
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
                            Box(
                                Modifier.animateItem(
                                    fadeInSpec = tween(260),
                                    placementSpec = MiuixNavSpecs.listPlacementSpring,
                                    fadeOutSpec = tween(220),
                                ),
                            ) {
                                AnnotatedCourseCard(
                                    item = item,
                                    busy = operatingId == item.course.lessonId,
                                    anyBusy = operatingId != null,
                                    isPendingRetake = item.course.lessonId in pendingRetakeIds,
                                    onAction = { onCourseAction(item) },
                                )
                            }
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
                            Box(
                                Modifier.animateItem(
                                    fadeInSpec = tween(260),
                                    placementSpec = MiuixNavSpecs.listPlacementSpring,
                                    fadeOutSpec = tween(220),
                                ),
                            ) {
                                OtherRoundCourseCard(course)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ElectiveFilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = CircleShape,
        color = if (selected) iris.irisTint else iris.chip,
        border = if (selected) BorderStroke(1.dp, iris.iris.copy(alpha = 0.4f)) else null,
        modifier = Modifier.height(28.dp).clip(CircleShape).clickable(onClick = onClick),
    ) {
        Box(Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = if (selected) iris.iris else iris.slate,
                maxLines = 1,
            )
        }
    }
}

private fun seatShortLabel(course: ElectiveCourse): String = when {
    course.stdCount != null && course.limitCount != null && course.stdCount > course.limitCount ->
        "已报 ${course.stdCount}/${course.limitCount}"
    course.stdCount != null && course.limitCount != null && course.limitCount > 0 && course.stdCount >= course.limitCount ->
        "已满 ${course.stdCount}/${course.limitCount}"
    course.stdCount != null && course.limitCount != null && course.limitCount > 0 ->
        "余 ${course.limitCount - course.stdCount}（${course.stdCount}/${course.limitCount}）"
    course.limitCount != null -> "上限 ${course.limitCount}"
    else -> "余量未知"
}

private fun buildAudienceSummary(course: ElectiveCourse): String {
    val parts = mutableListOf<String>()
    if (course.limitMajors.isNotBlank()) parts += course.limitMajors.replace(",", " / ")
    if (course.limitAdminclasses.isNotBlank()) parts += course.limitAdminclasses.replace(",", "、")
    if (course.limitGrade.isNotBlank()) parts += "${course.limitGrade.replace(",", "/")}级"
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetakeQuickCard(
    plan: RetakePlanSummary,
    activeProfileName: String,
    loadingCourses: Boolean,
    suggestedProfile: ElectiveProfile?,
    manualMajorFilter: String,
    onManualMajorFilterChange: (String) -> Unit,
    operatingId: String?,
    batchProgress: String?,
    onSelectProfile: (ElectiveProfile) -> Unit,
    onCourseAction: (AnnotatedElectiveCourse) -> Unit,
    onBatchRetakeClick: (List<Pair<RetakeCoursePlan, RetakeCandidate>>) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val isDark = LocalIsDarkTheme.current
    val okGreen = if (isDark) Color(0xFF4ADE80) else Color(0xFF188C54)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB46308)
    val conflictColor = if (isDark) Color(0xFFFB923C) else Color(0xFFB84C14)
    val errColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)

    var expanded by remember { mutableStateOf(true) }
    var editingMajor by remember { mutableStateOf(false) }
    var expandedMoreIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val missingInRoundCount = plan.items.count { it.status == RetakeStatus.PENDING && it.candidates.isEmpty() }
    val hasRecommendedConflict = plan.items.any {
        it.status == RetakeStatus.PENDING && it.recommended?.annotated?.hasConflict == true
    }
    val batchTargets = plan.batchTargets
    val anyBusy = operatingId != null || batchProgress != null

    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    ElectiveBadge("重修", errColor)
                    Text(
                        text = "挂科重修快捷区",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val summaryText = if (plan.pendingCount > 0) "待重修 ${plan.pendingCount} 门" else "本轮已选齐 ✓"
                    ElectiveBadge(summaryText, if (plan.pendingCount > 0) errColor else okGreen)
                    Text(
                        text = if (expanded) "收起" else "展开",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = iris.iris,
                    )
                }
            }

            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val majorText = if (plan.activeMajorFilter.isNotBlank()) {
                        "本专业：${plan.activeMajorFilter}"
                    } else {
                        "未自动识别专业 · 点此设置"
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (plan.activeMajorFilter.isNotBlank()) iris.irisTint else iris.chip,
                        border = BorderStroke(
                            0.8.dp,
                            if (plan.activeMajorFilter.isNotBlank()) iris.iris.copy(alpha = 0.42f) else iris.hairline,
                        ),
                        modifier = Modifier.clip(CircleShape).clickable { editingMajor = !editingMajor },
                    ) {
                        Text(
                            text = majorText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = if (plan.activeMajorFilter.isNotBlank()) iris.iris else iris.slate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (manualMajorFilter.isNotBlank()) {
                        Text(
                            text = "恢复自动",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = iris.slate,
                            modifier = Modifier.clickable {
                                onManualMajorFilterChange("")
                                editingMajor = false
                            },
                        )
                    }
                }

                if (editingMajor) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = iris.chip,
                        modifier = Modifier.fillMaxWidth().height(36.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BasicTextField(
                                value = manualMajorFilter,
                                onValueChange = onManualMajorFilterChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = iris.ink, fontSize = 12.5.sp),
                                cursorBrush = SolidColor(iris.iris),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    Box {
                                        if (manualMajorFilter.isEmpty()) {
                                            Text(
                                                "输入专业或行政班关键词（仅内存生效）",
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                                color = iris.grey,
                                            )
                                        }
                                        inner()
                                    }
                                },
                            )
                            if (manualMajorFilter.isNotEmpty()) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "清空专业筛选",
                                    tint = iris.grey,
                                    modifier = Modifier.size(15.dp).clickable { onManualMajorFilterChange("") },
                                )
                            }
                            Text(
                                text = "完成",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = iris.iris,
                                modifier = Modifier.clickable { editingMajor = false },
                            )
                        }
                    }
                }

                if (loadingCourses) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = iris.irisTint,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "正在加载「${shortProfileLabel(activeProfileName).ifBlank { "当前轮次" }}」课程列表，请稍候…",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = iris.iris,
                        )
                    }
                } else if (missingInRoundCount > 0 && suggestedProfile != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = iris.irisTint,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "有 $missingInRoundCount 门挂科课不在当前轮次中",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                color = iris.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = CircleShape,
                                color = iris.iris,
                                modifier = Modifier.clip(CircleShape).clickable { onSelectProfile(suggestedProfile) },
                            ) {
                                Text(
                                    text = "切到「${shortProfileLabel(suggestedProfile.name).take(10)}」",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if ((plan.strictConflictCheck && hasRecommendedConflict) || plan.noRetakeRound) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = conflictColor.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = buildString {
                                if (plan.noRetakeRound) append("当前轮次教务标记为暂不支持重修。")
                                if (plan.strictConflictCheck && hasRecommendedConflict) {
                                    if (isNotEmpty()) append(" ")
                                    append("当前轮次开启冲突检查（一/二轮通常会被教务拦截，建议在第三轮/重修轮次选报；仍可点选尝试）。")
                                }
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                            color = conflictColor,
                        )
                    }
                }

                plan.items.forEach { item ->
                    val showMore = item.key in expandedMoreIds
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = iris.chip.copy(alpha = if (isDark) 0.65f else 0.7f),
                        border = BorderStroke(0.6.dp, iris.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${item.courseName}  ${fmtElectiveCredit(item.credits)}学分",
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    Text(
                                        text = listOf(
                                            "挂科 ${item.failedScoreText}",
                                            item.failedSemester,
                                            item.courseCode.takeIf(String::isNotBlank)?.let { "代码 $it" },
                                        ).filterNotNull().filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = iris.slate,
                                    )
                                }
                                val (pillText, pillColor) = when (item.status) {
                                    RetakeStatus.ELECTED_THIS_ROUND -> "已选重修" to okGreen
                                    RetakeStatus.IN_PROGRESS -> "已在修" to warnColor
                                    RetakeStatus.PENDING -> when {
                                        loadingCourses -> "加载中" to iris.iris
                                        item.candidates.isEmpty() -> "未开课" to iris.slate
                                        else -> "待选" to errColor
                                    }
                                }
                                ElectiveBadge(
                                    pillText,
                                    pillColor,
                                    neutral = !loadingCourses && item.status == RetakeStatus.PENDING && item.candidates.isEmpty(),
                                )
                            }

                            when (item.status) {
                                RetakeStatus.ELECTED_THIS_ROUND -> {
                                    val electedCand = item.recommended
                                    if (electedCand != null) {
                                        RetakeCandidateRow(
                                            candidate = electedCand,
                                            isTopRecommended = false,
                                            busy = operatingId == electedCand.annotated.course.lessonId,
                                            anyBusy = anyBusy,
                                            onAction = { onCourseAction(electedCand.annotated) },
                                        )
                                    } else {
                                        Text(
                                            text = "已在其他轮次选入重修",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = okGreen,
                                        )
                                    }
                                }
                                RetakeStatus.IN_PROGRESS -> {
                                    Text(
                                        text = "教务/课表显示本门课程正在修读中",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = warnColor,
                                    )
                                }
                                RetakeStatus.PENDING -> {
                                    val top = item.recommended
                                    if (top == null) {
                                        Text(
                                            text = if (loadingCourses) {
                                                "正在加载本轮课程列表，稍后自动匹配教学班…"
                                            } else {
                                                "本轮未开设该课程（可切换全校课表/重修轮次查看）"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = if (loadingCourses) iris.iris else iris.grey,
                                        )
                                    } else {
                                        RetakeCandidateRow(
                                            candidate = top,
                                            isTopRecommended = true,
                                            busy = operatingId == top.annotated.course.lessonId,
                                            anyBusy = anyBusy,
                                            onAction = { onCourseAction(top.annotated) },
                                        )
                                        val others = item.candidates.drop(1)
                                        if (others.isNotEmpty()) {
                                            val conflictFreeCount = others.count { !it.annotated.hasConflict }
                                            Text(
                                                text = if (showMore) {
                                                    "收起其他教学班"
                                                } else {
                                                    "查看其他 ${others.size} 个同代码教学班" +
                                                        if (conflictFreeCount > 0) "（含 $conflictFreeCount 个无冲突）" else ""
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                fontWeight = FontWeight.SemiBold,
                                                color = iris.iris,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .clickable {
                                                        expandedMoreIds = if (showMore) expandedMoreIds - item.key else expandedMoreIds + item.key
                                                    },
                                            )
                                            if (showMore) {
                                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    others.forEach { cand ->
                                                        RetakeCandidateRow(
                                                            candidate = cand,
                                                            isTopRecommended = false,
                                                            busy = operatingId == cand.annotated.course.lessonId,
                                                            anyBusy = anyBusy,
                                                            onAction = { onCourseAction(cand.annotated) },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (batchProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                            color = iris.iris,
                            trackColor = iris.chip,
                        )
                        Text(
                            text = batchProgress,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = iris.iris,
                        )
                    }
                } else if (batchTargets.isNotEmpty()) {
                    val hasBatchConflict = plan.strictConflictCheck && batchTargets.any { it.second.annotated.hasConflict }
                    val btnText = if (hasBatchConflict) {
                        "尝试一键顺序选入（${batchTargets.size} 门 · 含冲突）"
                    } else {
                        "一键顺序选入全部推荐重修班（${batchTargets.size} 门）"
                    }
                    LiquidButton(
                        text = btnText,
                        onClick = { if (!anyBusy) onBatchRetakeClick(batchTargets) },
                        primary = true,
                        height = 38.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetakeCandidateRow(
    candidate: RetakeCandidate,
    isTopRecommended: Boolean,
    busy: Boolean,
    anyBusy: Boolean,
    onAction: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val isDark = LocalIsDarkTheme.current
    val okGreen = if (isDark) Color(0xFF4ADE80) else Color(0xFF188C54)
    val conflictColor = if (isDark) Color(0xFFFB923C) else Color(0xFFB84C14)
    val errColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val a = candidate.annotated
    val c = a.course
    val isWarn = !a.isSelected && (a.isFull || a.hasConflict)
    val actionLabel = when {
        busy -> "处理中…"
        a.isSelected -> "退选"
        a.isFull || a.hasConflict -> "仍要选"
        else -> "选课"
    }
    val actionBg = when {
        a.isSelected -> errColor.copy(alpha = 0.14f)
        isWarn -> conflictColor.copy(alpha = 0.15f)
        else -> iris.iris
    }
    val actionFg = when {
        a.isSelected -> errColor
        isWarn -> conflictColor
        else -> Color.White
    }
    val audience = buildAudienceSummary(c)

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = iris.card,
        border = BorderStroke(
            width = if (isTopRecommended && candidate.isPreferredMajor) 1.dp else 0.6.dp,
            color = if (isTopRecommended && candidate.isPreferredMajor) iris.iris.copy(alpha = 0.45f) else iris.hairline,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isTopRecommended && candidate.isPreferredMajor) {
                        ElectiveBadge("本专业推荐", iris.iris)
                    } else if (candidate.isPreferredMajor) {
                        ElectiveBadge("本专业班", iris.iris)
                    }
                    if (candidate.matchKind == RetakeMatchKind.NAME_FALLBACK) {
                        ElectiveBadge("同名不同代码", conflictColor)
                    }
                    if (!a.isSelected) {
                        if (a.hasConflict) ElectiveBadge("时间冲突", conflictColor)
                        else ElectiveBadge("无冲突", okGreen)
                    }
                }
                Text(
                    text = listOf(c.teachers.ifBlank { "教师待定" }, c.no.takeIf(String::isNotBlank)?.let { "课号 $it" }, seatShortLabel(c))
                        .filterNotNull().filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                    color = iris.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (audience.isNotBlank()) {
                    Text(
                        text = audience,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = iris.slate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (c.scheduleText.isNotBlank()) {
                    Text(
                        text = c.scheduleText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = iris.grey,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = actionBg,
                border = if (isWarn) BorderStroke(0.8.dp, conflictColor.copy(alpha = 0.30f)) else null,
                modifier = Modifier
                    .height(29.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !anyBusy) { onAction() },
            ) {
                Box(Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = actionFg,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnnotatedCourseCard(
    item: AnnotatedElectiveCourse,
    busy: Boolean,
    anyBusy: Boolean,
    isPendingRetake: Boolean = false,
    onAction: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val isDark = LocalIsDarkTheme.current
    val onlineColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF0F67B8)
    val doneColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15804B)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB46308)
    val conflictColor = if (isDark) Color(0xFFFB923C) else Color(0xFFB84C14)
    val errColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val c = item.course
    val std = c.stdCount
    val limit = c.limitCount
    val isOverSubscribed = std != null && limit != null && limit > 0 && std > limit
    val seatCopy = when {
        std != null && limit != null && limit > 0 && std > limit -> "已报 $std/$limit（超额 ${std - limit}）"
        std != null && limit != null && limit > 0 && std >= limit -> "已满 $std/$limit"
        std != null && limit != null && limit > 0 -> "余 ${limit - std}（$std/$limit）"
        limit != null -> "上限 $limit"
        else -> "余量未知 · 以教务实时页面为准"
    }
    val hasSeatBar = std != null && limit != null && limit > 0
    val seatRatio = if (hasSeatBar) (std!!.toFloat() / limit!!.toFloat()).coerceIn(0f, 1f) else 0f
    val seatFillColor = when {
        hasSeatBar && std!! >= limit!! -> errColor
        hasSeatBar && (limit!! - std!!) <= 5 -> warnColor
        else -> iris.iris
    }

    val isWarnAction = !item.isSelected && (isOverSubscribed || item.isFull || item.hasConflict)
    val actionLabel = when {
        busy -> "处理中…"
        item.isSelected -> "退选"
        isOverSubscribed -> "仍可报"
        item.isFull || item.hasConflict -> "仍要选"
        else -> "选课"
    }
    val actionBg = when {
        item.isSelected -> errColor.copy(alpha = 0.14f)
        isWarnAction -> conflictColor.copy(alpha = 0.15f)
        else -> iris.iris
    }
    val actionFg = when {
        item.isSelected -> errColor
        isWarnAction -> conflictColor
        else -> Color.White
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CouiShape(18.dp, 2.5f),
        color = if (item.isSelected) iris.iris.copy(alpha = if (isDark) 0.12f else 0.045f).compositeOver(iris.card) else iris.card,
        border = BorderStroke(
            width = if (item.isSelected) 1.dp else 0.75.dp,
            color = if (item.isSelected) iris.iris.copy(alpha = 0.48f) else iris.hairline,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = iris.ink)) {
                                append(c.name)
                            }
                            withStyle(SpanStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = iris.slate)) {
                                append("  ${fmtElectiveCredit(c.credits)}学分")
                            }
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (c.isOnline) {
                            ElectiveBadge(c.onlineLabel.ifBlank { "线上课程" }, onlineColor)
                        } else {
                            ElectiveBadge("线下授课", iris.slate, neutral = true)
                        }
                        if (c.isPublicElective && item.bucketProgress != null) {
                            val label = item.bucketProgress.shortLabel
                            val (tagText, tagColor) = when {
                                item.bucketStatus == BucketProgressStatus.DONE -> "$label · 已修满" to doneColor
                                item.bucketStatus == BucketProgressStatus.IN_PROGRESS -> "$label · 在修可齐" to warnColor
                                item.bucketProgress.earnedCredits > 0 || item.bucketProgress.inProgressCredits > 0 ->
                                    "$label · 差${fmtElectiveCredit(item.bucketProgress.remainingCredits)}分" to warnColor
                                else -> "$label · 缺${fmtElectiveCredit(item.bucketProgress.remainingCredits)}分" to errColor
                            }
                            ElectiveBadge(tagText, tagColor)
                        } else if (c.category.isNotBlank()) {
                            ElectiveBadge(c.category, iris.slate, neutral = true)
                        }
                        if (isPendingRetake && !item.isSelected) {
                            ElectiveBadge("待重修", errColor)
                        }
                        if (item.duplicateKind == ElectiveDuplicateKind.ALREADY_PASSED) {
                            ElectiveBadge("已修过", iris.iris)
                        } else if (item.duplicateKind == ElectiveDuplicateKind.CURRENTLY_ENROLLED && !item.isSelected) {
                            ElectiveBadge("已在课表", iris.iris)
                        }
                        if (item.hasConflict && !item.isSelected) {
                            ElectiveBadge("时间冲突", conflictColor)
                        }
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = actionBg,
                    border = if (isWarnAction) BorderStroke(0.8.dp, conflictColor.copy(alpha = 0.30f)) else null,
                    modifier = Modifier
                        .height(31.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !anyBusy) { onAction() },
                ) {
                    Box(Modifier.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                            fontWeight = FontWeight.Bold,
                            color = actionFg,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val meta = listOf(c.teachers.ifBlank { "教师待定" }, c.campus, c.no.takeIf(String::isNotBlank)?.let { "课号 $it" })
                    .filterNotNull()
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp), color = iris.slate)
                if (c.scheduleText.isNotBlank()) {
                    Text(c.scheduleText, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp), color = iris.slate)
                }
                if (!c.isPublicElective) {
                    val audience = buildAudienceSummary(c)
                    if (audience.isNotBlank()) {
                        Text(
                            text = "面向：$audience",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = iris.iris,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (c.remark.isNotBlank()) {
                    Text(c.remark, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp), color = iris.grey)
                }
            }

            if (item.hasConflict && !item.isSelected) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = conflictColor.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "冲突提醒：${item.conflicts.joinToString("；") { it.summary }}（仍可提交由教务裁定）",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                        color = conflictColor,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasSeatBar) {
                        Box(
                            modifier = Modifier
                                .widthIn(min = 64.dp, max = 110.dp)
                                .weight(0.55f, fill = false)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(iris.chip),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(seatRatio.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(seatFillColor),
                            )
                        }
                    }
                    Text(
                        text = seatCopy,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = iris.slate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.isSelected) {
                    Text(
                        text = if (c.preElected) "预选在本轮" else "已在本轮选入",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = iris.iris,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OtherRoundCourseCard(course: ElectiveCourse) {
    val iris = IrisKeepsake.palette
    val isDark = LocalIsDarkTheme.current
    val okColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(16.dp, 2.5f)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(course.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), fontWeight = FontWeight.Bold, color = iris.ink, modifier = Modifier.weight(1f))
                Text("${fmtElectiveCredit(course.credits)}学分", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = iris.iris)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ElectiveBadge(if (course.preElected) "预选课程" else "已选课程", if (course.preElected) warnColor else okColor)
                ElectiveBadge("其他轮次", iris.slate, neutral = true)
                if (course.category.isNotBlank()) ElectiveBadge(course.category, iris.slate, neutral = true)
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
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null,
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
            if (tertiaryLabel != null && onTertiary != null) {
                Text(
                    text = tertiaryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = iris.iris,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onTertiary)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ElectiveBadge(text: String, tint: Color, neutral: Boolean = false) {
    val iris = IrisKeepsake.palette
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (neutral) iris.chip else tint.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = FontWeight.Bold,
            color = if (neutral) iris.slate else tint,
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
                            settings.userAgentString = SchoolHttpClient.USER_AGENT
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
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            runCatching { webViewRef?.stopLoading(); webViewRef?.destroy() }
        }
    }
}
