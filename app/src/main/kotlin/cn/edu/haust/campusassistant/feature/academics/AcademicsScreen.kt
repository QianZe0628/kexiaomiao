package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisEmptyState
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.IrisLoadingState
import cn.edu.haust.campusassistant.core.designsystem.IrisPanelTransition
import cn.edu.haust.campusassistant.core.designsystem.IrisRetryCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.campusassistant.core.designsystem.irisPress
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.main.DataStatus
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.model.DataTrustLevel
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AcademicsScreen(
    data: CampusSnapshot,
    now: Long,
    busy: Boolean,
    showExams: Boolean,
    selectExams: (Boolean) -> Unit,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenElectives: (() -> Unit)? = null,
    onLocateRoom: ((String) -> Unit)? = null,
    navigation: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    var semester by rememberSaveable(data.username) { mutableStateOf<String?>(null) }
    var activeTab by rememberSaveable { mutableIntStateOf(if (showExams) 2 else 0) }
    var excludedKeys by remember(data.username) { mutableStateOf<Set<String>>(emptySet()) }
    var factorOverrides by remember(data.username) { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var dismissedExamKeys by remember(data.username) { mutableStateOf(ExamDismissStore.readKeys(context)) }
    var showDismissedExams by remember(data.username) { mutableStateOf(false) }
    val signedIn = data.username.isNotBlank()
    val focus = LocalFocusManager.current
    val pageData = if (signedIn) data else remember { CampusSnapshot() }
    LaunchedEffect(showExams) {
        if (showExams) activeTab = 2
        else if (activeTab == 2) activeTab = 0
    }
    val forecast = rememberForecastDraft(pageData)
    val allGrades = pageData.grades.items
    val electiveAudit = remember(allGrades, pageData.courses.items, pageData.account?.semesterName) {
        PublicElectiveCalculator.compute(
            grades = allGrades,
            enrolledCourses = pageData.courses.items,
            currentTerm = pageData.account?.semesterName.orEmpty(),
        )
    }
    val semesters = remember(allGrades) {
        allGrades.map(GradeItem::semester).distinct().sortedByDescending(PublicElectiveCalculator::normalizeTerm)
    }
    val selected = semester?.takeIf { it in semesters }
    val displayedGrades = remember(allGrades, selected) { allGrades.filter { selected == null || it.semester == selected } }
    val includedGrades = remember(displayedGrades, excludedKeys) {
        displayedGrades.filterNot { gradeTrialKey(it) in excludedKeys }
    }
    val groupedGrades = remember(displayedGrades, semesters) {
        val grouped = displayedGrades.groupBy(GradeItem::semester)
        semesters.mapNotNull { term -> grouped[term]?.let { term to it } }
    }
    val exams = remember(pageData.exams.items, activeTab == 2) {
        if (activeTab == 2) examOccurrences(pageData.exams.items) else emptyList()
    }
    val examMinute = if (activeTab == 2) now / 60_000L else 0L
    val board = remember(exams, dismissedExamKeys, examMinute, activeTab) {
        if (activeTab == 2) buildExamBoard(exams, dismissedExamKeys, examMinute * 60_000L)
        else ExamBoard(emptyList(), emptyList(), 0)
    }
    val activeData = if (activeTab == 2) pageData.exams else pageData.grades
    val iris = IrisKeepsake.palette
    val rows = if (activeTab == 1) forecast.rows else emptyList()
    val state = key(data.username, activeTab) { rememberLazyListState() }

    LiquidDetailScaffold(
        title = when (activeTab) {
            2 -> "考试安排"
            1 -> "期末推算"
            else -> "成绩与绩点"
        },
        onBack = onBack,
        actions = {
            LiquidMorphMenuButton(
                buttonSize = 42.dp,
                badgeDot = busy || excludedKeys.isNotEmpty() || factorOverrides.isNotEmpty(),
                items = buildList {
                    add(
                        LiquidMorphMenuItem(
                            label = if (data.username.isBlank()) "登录教务账号" else "刷新教务数据",
                            icon = Icons.Outlined.Refresh,
                            badge = if (busy) "同步中" else null,
                            enabled = !busy,
                            onClick = if (data.username.isBlank()) onLogin else onRefresh,
                        ),
                    )
                    if (onOpenElectives != null) {
                        add(
                            LiquidMorphMenuItem(
                                label = "选课中心",
                                icon = Icons.Outlined.Checklist,
                                onClick = onOpenElectives,
                            ),
                        )
                    }
                if (activeTab == 2 && board.dismissed.isNotEmpty()) {
                        add(
                            LiquidMorphMenuItem(
                                label = if (showDismissedExams) "收起已移除考试" else "查看已移除考试",
                                icon = Icons.Outlined.Visibility,
                            badge = "${board.dismissed.size}",
                                selected = showDismissedExams,
                                dividerBefore = true,
                                onClick = { showDismissedExams = !showDismissedExams },
                            ),
                        )
                    }
                if (activeTab == 0 && (excludedKeys.isNotEmpty() || factorOverrides.isNotEmpty() || selected != null)) {
                        add(
                            LiquidMorphMenuItem(
                                label = "重置筛选与试算",
                                icon = Icons.Outlined.RestartAlt,
                                dividerBefore = true,
                                onClick = {
                                    semester = null
                                    excludedKeys = emptySet()
                                    factorOverrides = emptyMap()
                                },
                            ),
                        )
                    }
                },
            )
        },
        headerExtra = {
            navigation?.invoke(this)
            LiquidSegmentedControl(
                items = listOf("成绩", "推算", "考试"),
                selectedIndex = activeTab,
                onSelect = {
                    if (activeTab != it) focus.clearFocus()
                    activeTab = it
                    selectExams(it == 2)
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        },
    ) { insets ->
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().imePadding().hapticOverscroll(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding, top = insets.calculateTopPadding() + 12.dp,
                end = IrisDimens.SidePadding, bottom = bottomPadding + 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                !signedIn && activeTab != 1 -> item(key = "login", contentType = "state") {
                    IrisRetryCard(
                        if (activeTab == 2) "登录后同步考试安排" else "登录后同步成绩",
                        onLogin, action = "登录教务", icon = Icons.Outlined.Checklist,
                        detail = if (activeTab == 2) "查看倒计时、座位号和考场位置。" else "也可以前往推算，手动添加课程。",
                    )
                }
                busy && !activeData.hasSnapshot -> item(key = "loading", contentType = "state") {
                    IrisLoadingState(if (activeTab == 2) "正在同步考试…" else "正在同步成绩…")
                }
                signedIn && activeData.trust != DataTrustLevel.TRUSTED_LIVE && activeData.trust != DataTrustLevel.TRUSTED_EMPTY ->
                    item(key = "status", contentType = "state") { DataStatus(activeData, true, busy, onLogin, onRefresh) }
            }
            if (activeTab == 2) {
                if (board.visible.isEmpty() && pageData.exams.hasSnapshot) {
                    item(key = "no-exams", contentType = "state") {
                        IrisEmptyState(when {
                            board.dismissed.isNotEmpty() -> "没有待考科目"
                            pageData.exams.trust == DataTrustLevel.TRUSTED_EMPTY -> "教务系统暂无考试安排"
                            else -> "缓存中无考试记录"
                        })
                    }
                }
                if (board.finishedCount > 1) {
                    item(key = "dismiss_all_finished", contentType = "exam-action") {
                        FlowRow(Modifier.fillMaxWidth().animateItem(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${board.finishedCount} 场考试已结束", Modifier.padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall, color = iris.grey)
                            LiquidChip("全部移除", false, {
                                dismissedExamKeys = ExamDismissStore.dismissAllFinished(context, exams, now)
                            })
                        }
                    }
                }
                items(board.visible, key = { it.rowKey }, contentType = { "exam" }) { row ->
                    ExamCardRow(
                        row = row, modifier = Modifier.animateItem(),
                        onDismiss = { dismissedExamKeys = ExamDismissStore.dismissOne(context, row.occurrence, now) },
                        onLocate = onLocateRoom?.takeIf { row.occurrence.exam.room.isNotBlank() }?.let { locate ->
                            { locate(row.occurrence.exam.room) }
                        },
                    )
                }
                if (board.dismissed.isNotEmpty()) {
                    item(key = "dismissed_exams_drawer", contentType = "exam-drawer") {
                        DismissedExamsCard(
                            board.dismissed, showDismissedExams, Modifier.animateItem(),
                            onToggle = { showDismissedExams = !showDismissedExams },
                            onRestore = { id -> dismissedExamKeys = ExamDismissStore.restoreOne(context, id) },
                            onRestoreAll = {
                                dismissedExamKeys = ExamDismissStore.restoreAll(context)
                                showDismissedExams = false
                            },
                        )
                    }
                }
            } else if (activeTab == 1) {
                item(key = "forecast", contentType = "forecast") {
                    ForecastSummary(allGrades, rows, forecast.draft.target, forecast::setTarget)
                }
                item(key = "add", contentType = "forecast-controls") {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("修改学分与预计分数", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = iris.grey)
                        LiquidButton("手动加课", forecast::addCourse, primary = false, leadingIcon = Icons.Rounded.Add)
                    }
                }
                if (rows.isEmpty()) {
                    item(key = "no-rows", contentType = "state") {
                        IrisEmptyState("暂无待推算课程", "同步本学期课表，或手动添加课程。")
                    }
                }
                items(rows, key = { it.id }, contentType = { "forecast-row" }) { row ->
                    Box(Modifier.animateItem()) { ForecastCourseCard(row, forecast::update, forecast::remove) }
                }
            } else {
                if (allGrades.isEmpty() && pageData.grades.hasSnapshot) {
                    item(key = "no-grades", contentType = "state") {
                        IrisEmptyState(if (pageData.grades.trust == DataTrustLevel.TRUSTED_EMPTY) "教务系统暂无成绩记录" else "缓存中无成绩记录")
                    }
                }
                if (allGrades.isNotEmpty()) {
                    item(key = "summary", contentType = "summary") {
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.weight(1f)) {
                                    SemesterSelector(semesters, selected) { semester = it }
                                }
                                if (excludedKeys.isNotEmpty() || factorOverrides.isNotEmpty()) {
                                    val counts = "排除 ${excludedKeys.size} 门，调整系数 ${factorOverrides.size} 门"
                                    LiquidChip(
                                        text = "重置试算",
                                        selected = false,
                                        onClick = {
                                            excludedKeys = emptySet()
                                            factorOverrides = emptyMap()
                                        },
                                        modifier = Modifier.padding(bottom = 10.dp).semantics { stateDescription = counts },
                                    )
                                }
                            }
                            GradeSummaryContent(includedGrades, factorOverrides, excludedKeys.size)
                        }
                    }
                    item(key = "public_elective_audit", contentType = "elective") {
                        PublicElectiveCard(audit = electiveAudit, onOpenElectives = onOpenElectives)
                    }
                }
                groupedGrades.forEach { (term, grades) ->
                    item(key = "term:$term", contentType = "term") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(term.ifBlank { "未标注学期" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = iris.ink)
                            Text("${grades.size} 门", style = MaterialTheme.typography.labelMedium, color = iris.grey)
                        }
                    }
                    itemsIndexed(grades, key = { index, g -> "grade:$term:${g.courseCode}:$index" },
                        contentType = { _, _ -> "grade" }) { _, grade ->
                        val key = remember(grade) { gradeTrialKey(grade) }
                        val excluded = key in excludedKeys
                        val activeFactor = factorOverrides[key] ?: courseFactor(grade.category)
                        val detail = remember(grade) {
                            listOfNotNull(
                                "${metric(grade.credits)} 学分",
                                gradePoint(grade)?.let { "绩点 ${metric(it)}" },
                                grade.category.takeIf(String::isNotBlank),
                                "重修".takeIf { grade.isRetake },
                            ).joinToString(" · ")
                        }
                        GradeTrialCard(
                            title = grade.courseName,
                            trailing = grade.scoreText.ifBlank { "未公布" },
                            detail = detail,
                            excluded = excluded,
                            factor = activeFactor,
                            onToggleExclude = {
                                excludedKeys = if (excluded) excludedKeys - key else excludedKeys + key
                            },
                            onToggleFactor = {
                                val next = if (activeFactor == 1.0) 1.2 else 1.0
                                val defaultFactor = courseFactor(grade.category)
                                factorOverrides = if (next == defaultFactor) factorOverrides - key else factorOverrides + (key to next)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SemesterSelector(semesters: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(bottom = 10.dp)) {
        LiquidButton(
            text = selected?.ifBlank { "学期未标注" } ?: "全部学期",
            onClick = { open = true }, primary = false, trailingIcon = Icons.Rounded.KeyboardArrowDown,
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            remember(semesters) { listOf<String?>(null) + semesters }.forEach { semester ->
                DropdownMenuItem(
                    text = { Text(semester?.ifBlank { "学期未标注" } ?: "全部学期") },
                    onClick = {
                        onSelect(semester)
                        open = false
                    },
                )
            }
        }
    }
}

private data class GradeSummary(
    val gpa: String,
    val credits: String,
    val average: String,
    val status: String,
)

private fun summarizeGrades(grades: List<GradeItem>, overrides: Map<String, Double>): GradeSummary {
    val totals = historicalGpa(grades, overrides)
    val scored = grades.filter { it.credits > 0 && it.credits.isFinite() && it.numericScore?.isFinite() == true }
    val weight = scored.sumOf(GradeItem::credits)
    val average = if (weight > 0) scored.sumOf { it.credits * checkNotNull(it.numericScore) } / weight else null
    val pending = grades.count { it.numericScore == null && it.gpa == null && it.scoreText.trim() in pendingScores }
    val passed = grades.count { it.passed && (it.numericScore != null || it.gpa != null || it.scoreText.trim() !in pendingScores) }
    val failed = (grades.size - passed - pending).coerceAtLeast(0)
    return GradeSummary(
        metric(totals.gpa), metric(grades.sumOf { if (it.credits.isFinite()) it.credits else 0.0 }), metric(average),
        "通过 $passed 门 · 未通过 $failed 门" + if (pending > 0) " · 待公布 $pending 门" else "",
    )
}

@Composable
internal fun GradeSummaryCard(grades: List<GradeItem>, factorOverrides: Map<String, Double> = emptyMap()) {
    GradeSummaryContent(grades, factorOverrides, 0)
}

@Composable
private fun GradeSummaryContent(grades: List<GradeItem>, factorOverrides: Map<String, Double>, excluded: Int) {
    val summary = remember(grades, factorOverrides) { summarizeGrades(grades, factorOverrides) }
    var explain by rememberSaveable { mutableStateOf(false) }
    IrisFocusWashCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("河科大 GPA", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Row(Modifier.irisPress({ explain = !explain }).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (explain) "收起" else "计算方法", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp).rotate(if (explain) 180f else 0f))
                }
            }
            Text(summary.gpa, style = MaterialTheme.typography.displayLarge, color = Color.White)
            Text(if (grades.isEmpty()) "没有计入试算的课程" else summary.status,
                style = MaterialTheme.typography.bodySmall, color = Color.White)
            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.3f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GradeMetric("总学分", summary.credits, Modifier.weight(1f))
                GradeMetric("加权均分", summary.average, Modifier.weight(1f))
            }
            IrisPanelTransition(explain) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (excluded > 0 || factorOverrides.isNotEmpty()) {
                        Text("试算调整  ·  排除 $excluded 门，修改系数 ${factorOverrides.size} 门",
                            style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                    Text(haustGpaFormula, style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun GradeMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GradeTrialCard(
    title: String,
    trailing: String,
    detail: String,
    excluded: Boolean,
    factor: Double,
    onToggleExclude: () -> Unit,
    onToggleFactor: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (excluded) iris.grey else iris.ink,
                )
                if (trailing.isNotBlank()) Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (excluded) iris.chip else iris.irisTint)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        trailing,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (excluded) iris.grey else iris.iris,
                    )
                }
            }
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidChip(
                    text = if (excluded) "已排除试算" else "计入 GPA",
                    selected = !excluded,
                    onClick = onToggleExclude,
                )
                LiquidChip(
                    text = if (factor == 1.0) "系数 ×1.0" else "系数 ×1.2",
                    selected = false,
                    onClick = onToggleFactor,
                )
            }
        }
    }
}

private val pendingScores = setOf("", "-", "--", "—", "暂无", "未公布", "未录入", "未录成绩", "待发布")
internal fun metric(value: Double?): String = value?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—"

private val examDate = Regex("""(\d{4})[-/.年]\s*(\d{1,2})[-/.月]\s*(\d{1,2})""")
private val examTime = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")

internal data class ExamOccurrence(
    val exam: ExamItem,
    val date: LocalDate?,
    val start: Long?,
    val end: Long?,
) {
    val dismissId: String by lazy(LazyThreadSafetyMode.PUBLICATION) { ExamDismissStore.dismissKey(exam) }
    val context: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(exam.dateText, exam.timeText, exam.room,
            exam.seatNumber.takeIf(String::isNotBlank)?.let { "座位 $it" }.orEmpty(),
        ).filter(String::isNotBlank).distinct().joinToString(" · ")
    }

    fun isUpcoming(now: Long): Boolean = date != null && !ExamDismissStore.isExamFinished(this, now)

    fun countdown(now: Long): String {
        if (date == null) return "时间待定"
        if (!isUpcoming(now)) return "已结束"
        val days = ChronoUnit.DAYS.between(campusDate(now), date)
        if (start == null) return if (days == 0L) "今天" else "$days 天后"
        val minutes = (start - now + 59_999) / 60_000
        return when {
            start <= now && end != null -> "考试进行中"
            start <= now -> "已开考，结束时间待定"
            minutes >= 1_440 && minutes / 60 % 24 == 0L -> "${minutes / 1_440} 天后"
            minutes >= 1_440 -> "${minutes / 1_440} 天 ${minutes / 60 % 24} 小时后"
            minutes >= 60 && minutes % 60 == 0L -> "${minutes / 60} 小时后"
            minutes >= 60 -> "${minutes / 60} 小时 ${minutes % 60} 分钟后"
            else -> "$minutes 分钟后"
        }
    }
}

internal fun examOccurrences(exams: List<ExamItem>): List<ExamOccurrence> =
    exams.map { exam ->
        val dateText = normalized(exam.dateText)
        val timeText = normalized(exam.timeText)
        val date = examDate.find(dateText)?.destructured?.let { (year, month, day) ->
            runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
        }
        val times = examTime.findAll(timeText.ifBlank { dateText }).map { match ->
            val (hour, minute) = match.destructured
            runCatching { LocalTime.of(hour.toInt(), minute.toInt()) }.getOrNull()?.let {
                date?.atTime(it)?.atZone(CampusZone)?.toInstant()?.toEpochMilli()
            }
        }.toList()
        val start = times.getOrNull(0)
        val end = times.getOrNull(1)?.takeIf { start != null && it > start }
        ExamOccurrence(exam, date, start, end)
    }.sortedWith(compareBy({ it.date ?: LocalDate.MAX }, { it.start ?: Long.MAX_VALUE }))

private fun normalized(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).trim()
private fun campusDate(now: Long) = Instant.ofEpochMilli(now).atZone(CampusZone).toLocalDate()
