package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableIntStateOf
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidMorphMenuItem
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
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
    var showDismissedExams by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showExams) {
        if (showExams) activeTab = 2
        else if (activeTab == 2) activeTab = 0
    }
    val forecast = rememberForecastDraft(data)
    val allGrades = data.grades.items
    val electiveAudit = remember(allGrades, data.courses.items, data.account?.semesterName) {
        PublicElectiveCalculator.compute(
            grades = allGrades,
            enrolledCourses = data.courses.items,
            currentTerm = data.account?.semesterName.orEmpty(),
        )
    }
    val semesters = remember(allGrades) { allGrades.map(GradeItem::semester).distinct().sortedDescending() }
    val selected = semester?.takeIf { it in semesters }
    val displayedGrades = remember(allGrades, selected) { allGrades.filter { selected == null || it.semester == selected } }
    val includedGrades = remember(displayedGrades, excludedKeys) {
        displayedGrades.filterNot { gradeTrialKey(it) in excludedKeys }
    }
    val exams = remember(data.exams.items) { examOccurrences(data.exams.items) }
    val visibleExams = remember(exams, dismissedExamKeys, now) {
        exams.filterNot { ExamDismissStore.isExamFinished(it, now) && ExamDismissStore.dismissKey(it.exam) in dismissedExamKeys }
    }
    val finishedVisibleExams = remember(visibleExams, now) {
        visibleExams.filter { ExamDismissStore.isExamFinished(it, now) }
    }
    val dismissedFinishedExams = remember(exams, dismissedExamKeys, now) {
        exams.filter { ExamDismissStore.isExamFinished(it, now) && ExamDismissStore.dismissKey(it.exam) in dismissedExamKeys }
    }
    val activeData = if (activeTab == 2) data.exams else data.grades

    LiquidDetailScaffold(
        title = "成绩考表",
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
                    if (activeTab == 2 && dismissedFinishedExams.isNotEmpty()) {
                        add(
                            LiquidMorphMenuItem(
                                label = if (showDismissedExams) "收起已移除考试" else "查看已移除考试",
                                icon = Icons.Outlined.Visibility,
                                badge = "${dismissedFinishedExams.size}",
                                selected = showDismissedExams,
                                dividerBefore = true,
                                onClick = { showDismissedExams = !showDismissedExams },
                            ),
                        )
                    }
                    if (excludedKeys.isNotEmpty() || factorOverrides.isNotEmpty() || selected != null) {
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
                items = listOf("成绩与绩点", "期末推算", "考试安排"),
                selectedIndex = activeTab,
                onSelect = {
                    activeTab = it
                    selectExams(it == 2)
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().hapticOverscroll(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding, top = insets.calculateTopPadding() + 12.dp,
                end = IrisDimens.SidePadding, bottom = bottomPadding + 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DataStatus(activeData, data.username.isNotBlank(), busy, onLogin, onRefresh) }
            if (activeTab == 2) {
                if (finishedVisibleExams.isNotEmpty()) {
                    item(key = "dismiss_all_finished") {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "有 ${finishedVisibleExams.size} 场考试已结束",
                                style = MaterialTheme.typography.bodySmall,
                                color = IrisKeepsake.palette.grey,
                            )
                            LiquidChip(
                                text = "一键移除已考完",
                                selected = false,
                                onClick = {
                                    dismissedExamKeys = ExamDismissStore.dismissAllFinished(context, exams, now)
                                },
                            )
                        }
                    }
                }
                if (visibleExams.isEmpty() && data.exams.hasSnapshot) item {
                    Text(
                        if (dismissedFinishedExams.isNotEmpty()) "未考考试已清空，下方可恢复已移除考试"
                        else if (data.exams.trust == DataTrustLevel.TRUSTED_EMPTY) "教务系统暂无考试安排"
                        else "缓存中无考试记录",
                    )
                }
                items(visibleExams, key = { "ex:${ExamDismissStore.dismissKey(it.exam)}:${it.exam.id}" }) { occurrence ->
                    val finished = ExamDismissStore.isExamFinished(occurrence, now)
                    ExamCardRow(
                        occurrence = occurrence,
                        countdown = occurrence.countdown(now),
                        canDismiss = finished,
                        onDismiss = {
                            dismissedExamKeys = ExamDismissStore.dismissOne(context, occurrence, now)
                        },
                        onLocate = onLocateRoom?.takeIf { occurrence.exam.room.isNotBlank() }?.let { locate ->
                            { locate(occurrence.exam.room) }
                        },
                    )
                }
                if (dismissedFinishedExams.isNotEmpty()) {
                    item(key = "dismissed_exams_drawer") {
                        IrisCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "已移除的已考完考试（${dismissedFinishedExams.size}）",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IrisKeepsake.palette.ink,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LiquidChip(
                                            text = if (showDismissedExams) "收起" else "展开",
                                            selected = false,
                                            onClick = { showDismissedExams = !showDismissedExams },
                                        )
                                        LiquidChip(
                                            text = "全部恢复",
                                            selected = false,
                                            onClick = {
                                                dismissedExamKeys = ExamDismissStore.restoreAll(context)
                                                showDismissedExams = false
                                            },
                                        )
                                    }
                                }
                                if (showDismissedExams) {
                                    dismissedFinishedExams.forEach { occ ->
                                        val key = ExamDismissStore.dismissKey(occ.exam)
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(occ.exam.courseName, style = MaterialTheme.typography.bodyMedium, color = IrisKeepsake.palette.grey)
                                                Text(occ.context, style = MaterialTheme.typography.labelSmall, color = IrisKeepsake.palette.grey)
                                            }
                                            LiquidChip(
                                                text = "恢复",
                                                selected = false,
                                                onClick = { dismissedExamKeys = ExamDismissStore.restoreOne(context, key) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (activeTab == 1) {
                val rows = forecast.rows
                item { ForecastSummary(allGrades, rows, forecast.draft.target, forecast::setTarget) }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("勾选课程，修改学分与预计分数", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        LiquidButton("＋ 手动加课", forecast::addCourse, primary = false)
                    }
                }
                if (rows.isEmpty()) {
                    item { AcademicCard("暂无待推算课程", "", "同步本学期课表，或手动添加课程。") }
                }
                items(rows, key = { it.id }) { row ->
                    ForecastCourseCard(row, forecast::update, forecast::remove)
                }
            } else {
                if (allGrades.isEmpty() && data.grades.hasSnapshot) item {
                    Text(if (data.grades.trust == DataTrustLevel.TRUSTED_EMPTY) "教务系统暂无成绩记录" else "缓存中无成绩记录")
                }
                if (allGrades.isNotEmpty()) {
                    item(key = "public_elective_audit") {
                        PublicElectiveCard(audit = electiveAudit, onOpenElectives = onOpenElectives)
                    }
                    item {
                        SemesterSelector(semesters, selected) { semester = it }
                        GradeSummaryCard(includedGrades, factorOverrides)
                    if (excludedKeys.isNotEmpty() || factorOverrides.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "试算调整：已排除 ${excludedKeys.size} 门 · 手动改系数 ${factorOverrides.size} 门",
                                style = MaterialTheme.typography.labelSmall,
                                color = IrisKeepsake.palette.iris,
                                modifier = Modifier.weight(1f),
                            )
                            LiquidChip(
                                text = "重置试算",
                                selected = false,
                                onClick = {
                                    excludedKeys = emptySet()
                                    factorOverrides = emptyMap()
                                },
                            )
                        }
                    }
                }
                }
                items(displayedGrades) { grade ->
                    val key = gradeTrialKey(grade)
                    val excluded = key in excludedKeys
                    val activeFactor = factorOverrides[key] ?: courseFactor(grade.category)
                    val attributes = listOfNotNull(
                        grade.semester.takeIf(String::isNotBlank),
                        "${metric(grade.credits)} 学分",
                        gradePoint(grade)?.let { "绩点 ${metric(it)}" },
                        factorLabel(activeFactor),
                        grade.category.takeIf(String::isNotBlank),
                        "重修".takeIf { grade.isRetake },
                    )
                    GradeTrialCard(
                        title = grade.courseName,
                        trailing = grade.scoreText.ifBlank { "未公布" },
                        detail = attributes.joinToString(" · "),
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

@Composable
internal fun SemesterSelector(semesters: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(bottom = 12.dp)) {
        LiquidButton(
            text = selected?.ifBlank { "学期未标注" } ?: "全部学期",
            onClick = { open = true }, primary = false, trailingIcon = Icons.Rounded.KeyboardArrowDown,
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            (listOf<String?>(null) + semesters).forEach { semester ->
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

@Composable
internal fun GradeSummaryCard(grades: List<GradeItem>, factorOverrides: Map<String, Double> = emptyMap()) {
    val gpa = historicalGpa(grades, factorOverrides)
    val scored = grades.filter { it.credits > 0 && it.numericScore != null }
    val scoreCredits = scored.sumOf(GradeItem::credits)
    val average = scored.sumOf { it.credits * checkNotNull(it.numericScore) }
        .takeIf { scoreCredits > 0 }?.div(scoreCredits)
    val failed = grades.count { !it.passed }
    val passed = grades.count { it.passed && (it.numericScore != null || it.gpa != null || it.scoreText !in pendingScores) }
    IrisFocusWashCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GradeMetric("总学分", metric(grades.sumOf(GradeItem::credits)), Modifier.weight(1f))
                GradeMetric("河科大 GPA", metric(gpa.gpa), Modifier.weight(1f))
                GradeMetric("加权均分", metric(average), Modifier.weight(1f))
            }
            Text(
                haustGpaFormula,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.88f),
            )
            Text(
                text = "通过 $passed 门 · 未通过 $failed 门",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.88f),
            )
        }
    }
}

@Composable
internal fun GradeMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.80f))
    }
}

@Composable
private fun ExamCardRow(
    occurrence: ExamOccurrence,
    countdown: String,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    onLocate: (() -> Unit)? = null,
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
                    occurrence.exam.courseName,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (canDismiss) iris.grey else iris.ink,
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (canDismiss) iris.chip else iris.irisTint)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        countdown,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = if (canDismiss) iris.grey else iris.iris,
                    )
                }
            }
            if (occurrence.context.isNotBlank()) {
                Text(occurrence.context, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            }
            if (occurrence.exam.status.isNotBlank() || canDismiss || onLocate != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(occurrence.exam.status, style = MaterialTheme.typography.labelSmall, color = iris.grey)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onLocate != null) {
                            LiquidChip(
                                text = "定位考场",
                                selected = false,
                                leadingIcon = Icons.Outlined.LocationOn,
                                onClick = onLocate,
                            )
                        }
                        if (canDismiss) {
                            LiquidChip(text = "移除已考完", selected = false, onClick = onDismiss)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AcademicCard(title: String, trailing: String, detail: String, status: String = "") {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = iris.ink)
                if (trailing.isNotBlank()) Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(iris.irisTint)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(trailing, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = iris.iris)
                }
            }
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.labelSmall, color = iris.grey)
        }
    }
}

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
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = if (excluded) iris.grey else iris.iris,
                    )
                }
            }
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
    val context: String get() = listOf(exam.dateText, exam.timeText, exam.room,
        exam.seatNumber.takeIf(String::isNotBlank)?.let { "座位 $it" }.orEmpty(),
    ).filter(String::isNotBlank).distinct().joinToString(" · ")

    fun isUpcoming(now: Long): Boolean = when {
        end != null -> now < end
        start != null -> now <= start
        date != null -> date >= campusDate(now)
        else -> false
    }

    fun countdown(now: Long): String {
        if (date == null) return "时间待定"
        if (!isUpcoming(now)) return "已过考试时间"
        val days = ChronoUnit.DAYS.between(campusDate(now), date)
        if (start == null) return if (days == 0L) "今天" else "$days 天后"
        val minutes = (start - now + 59_999) / 60_000
        return when {
            start <= now && end != null -> "考试进行中"
            minutes <= 0 -> "即将开始"
            minutes >= 1_440 -> "${minutes / 1_440} 天 ${minutes / 60 % 24} 小时后"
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
