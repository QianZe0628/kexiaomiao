package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.schedule.SchoolLocalStorage
import cn.edu.haust.campusassistant.feature.schedule.cleanCourseName
import cn.edu.haust.scraper.eams.GradeItem
import com.itos.coui.shape.CouiShape
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import kotlin.math.floor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val haustGpaFormula = "∑(学分 × 绩点 × 系数) ÷ ∑学分\n必修 ×1.2，选修/公选/限选 ×1.0"

internal fun courseFactor(category: String): Double = GradesSummaryCalculator.getCourseWeightFactor(category)

internal fun factorLabel(factor: Double): String = if (factor == 1.0) "选修 ×1.0" else "必修 ×1.2"

private fun scorePoint(score: Double): Double = GradesSummaryCalculator.gradeScoreToGpa5(score)

internal fun gradePoint(grade: GradeItem): Double? =
    grade.gpa?.takeIf { it.isFinite() && it >= 0 } ?: grade.numericScore?.takeIf(Double::isFinite)?.let(::scorePoint)

private fun roundGpa(value: Double): Double = floor((value + 1e-9) * 100 + 0.5) / 100

private fun fmtForecastCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)

internal fun gradeTrialKey(grade: GradeItem): String =
    "${grade.semester}|${grade.courseCode}|${grade.courseName}|${grade.credits}|${grade.scoreText}"

internal data class GpaTotals(val credits: Double, val termPoints: Double, val rawPoints: Double) {
    val gpa: Double? get() = if (credits > 0) roundGpa(termPoints / credits) else null
}

internal fun historicalGpa(
    grades: List<GradeItem>,
    factorOverrides: Map<String, Double> = emptyMap(),
): GpaTotals {
    val summary = GradesSummaryCalculator.summarizeGrades(
        records = grades,
        factorOverrides = factorOverrides,
        idOf = { g, _ -> gradeTrialKey(g) },
    )
    return GpaTotals(
        credits = summary.totalCredits,
        termPoints = summary.termSummaries.sumOf { it.haustGpa * it.totalCredits },
        rawPoints = summary.totalCreditPoints,
    )
}

private fun termKey(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFKC)
    .filterNot(Char::isWhitespace)
    .replace('—', '-').replace('–', '-')
    .replace("第一学期", "1学期").replace("第二学期", "2学期")
    .replace("第1学期", "1学期").replace("第2学期", "2学期")
    .replace("一学期", "1学期").replace("二学期", "2学期")

@Serializable
internal data class ForecastCourse(
    val id: String,
    val name: String,
    val creditText: String,
    val scoreText: String = "85",
    val factor: Double = 1.2,
    val enabled: Boolean = true,
    val manual: Boolean = false,
) {
    val credits: Double get() = creditText.toDoubleOrNull()?.takeIf(Double::isFinite)?.coerceIn(0.0, 20.0) ?: 0.0
    val score: Double? get() = scoreText.toDoubleOrNull()?.takeIf(Double::isFinite)?.coerceIn(0.0, 100.0)
    val points: Double get() = credits * (score?.let(::scorePoint) ?: 0.0) * factor
}

@Serializable
internal data class ForecastDraft(val target: String = "3.50", val edits: Map<String, ForecastCourse> = emptyMap())

internal class ForecastState(initial: ForecastDraft, private val save: (ForecastDraft) -> Unit) {
    var draft by mutableStateOf(initial)
        private set
    var autoCourses by mutableStateOf<List<ForecastCourse>>(emptyList())
    val rows: List<ForecastCourse>
        get() = autoCourses.map { draft.edits[it.id] ?: it } + draft.edits.values.filter(ForecastCourse::manual)

    fun setTarget(target: String) = updateDraft(draft.copy(target = decimalEntry(target, 1)))

    fun addCourse() = update(ForecastCourse("manual:${UUID.randomUUID()}", "新课程 ${rows.size + 1}", "3", manual = true))

    fun update(course: ForecastCourse) = updateDraft(draft.copy(edits = draft.edits + (course.id to course)))

    fun remove(course: ForecastCourse) = updateDraft(draft.copy(edits = draft.edits - course.id))

    private fun updateDraft(next: ForecastDraft) {
        draft = next
        save(next)
    }
}

@Composable
internal fun rememberForecastDraft(data: CampusSnapshot): ForecastState {
    val context = LocalContext.current
    val storage = remember(context) { SchoolLocalStorage.from(context) }
    val owner = storage?.owner?.collectAsState()?.value?.takeIf { it.username == data.username }
    val term = remember(data.account?.semesterName, data.courses.items, data.grades.items, data.courses.fetchedAt) {
        PublicElectiveEngine.inferTimetableTerm(
            explicitTerm = data.account?.semesterName.orEmpty(),
            courses = data.courses.items,
            grades = data.grades.items,
            fetchedAtEpochMs = data.courses.fetchedAt,
        )
    }
    val draftKey = "grade_forecast_v1:${term.ifEmpty { data.account?.semesterId.orEmpty() }}"
    val forecast = remember(data.username, owner, draftKey) {
        val saved = storage?.read(owner, draftKey)?.let { raw ->
            runCatching { Json.decodeFromString<ForecastDraft>(raw) }.getOrNull()
        }
        ForecastState(saved ?: ForecastDraft()) { draft ->
            storage?.write(owner, draftKey, Json.encodeToString(draft))
        }
    }
    val auto = remember(data.courses.items, data.grades.items, term) {
        val graded = data.grades.items.filter { gradePoint(it) != null }
        val gradedNames = graded.filter {
            term.isNotEmpty() && PublicElectiveEngine.normalizeTerm(it.semester) == term
        }.map { cleanCourseName(it.courseName) }.toSet()
        val categories = data.grades.items.filter { it.category.isNotBlank() }
            .associate { cleanCourseName(it.courseName) to it.category }
        data.courses.items.filterNot { it.isExperiment }.groupBy { cleanCourseName(it.name) }.mapNotNull { (name, slots) ->
            if (name.isBlank() || name in gradedNames) return@mapNotNull null
            val credits = slots.firstNotNullOfOrNull { it.credits?.takeIf { value -> value.isFinite() && value > 0 } }
            val cat = slots.firstNotNullOfOrNull { it.category.takeIf(String::isNotBlank) } ?: categories[name].orEmpty()
            ForecastCourse(
                id = "course:$name",
                name = name,
                creditText = credits?.toString()?.removeSuffix(".0") ?: "2",
                factor = courseFactor(cat),
            )
        }
    }
    return remember(forecast, auto) { forecast.apply { autoCourses = auto } }
}

@Composable
internal fun ForecastSummary(
    grades: List<GradeItem>,
    rows: List<ForecastCourse>,
    target: String,
    onTarget: (String) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val errColor = if (LocalIsDarkTheme.current) Color(0xFFFB7185) else Color(0xFFDC2626)

    val projected = remember(rows) {
        rows.mapNotNull { row ->
            val sc = row.score ?: return@mapNotNull null
            ProjectedGrade(row.id, row.name, row.credits, sc, row.factor, row.enabled)
        }
    }
    val termForecast = remember(projected) {
        GradesSummaryCalculator.summarizeGrades(emptyList(), projectedCourses = projected)
    }
    val baseAll = remember(grades) {
        GradesSummaryCalculator.summarizeGrades(grades)
    }
    val combined = remember(grades, projected) {
        GradesSummaryCalculator.summarizeGrades(grades, projectedCourses = projected)
    }
    val gpaDelta = if (baseAll.totalCredits > 0) roundGpa(combined.haustGpa - baseAll.haustGpa) else 0.0

    val targetGpa = target.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 && it <= 6.0 }
    val active = remember(rows) { rows.filter { it.enabled && it.credits > 0.0 } }
    val termCredits = active.sumOf { it.credits }
    val weightedFactor = active.sumOf { it.credits * it.factor }
    val neededAvgGp = if (targetGpa != null && termCredits > 0.0 && weightedFactor > 0.0) {
        val basePoints = baseAll.termSummaries.sumOf { it.haustGpa * it.totalCredits }
        (targetGpa * (baseAll.totalCredits + termCredits) - basePoints) / weightedFactor
    } else null
    val maxReachable = remember(grades, active) {
        val perfect = active.map { ProjectedGrade(it.id, it.name, it.credits, 100.0, it.factor, true) }
        GradesSummaryCalculator.summarizeGrades(grades, projectedCourses = perfect).haustGpa
    }

    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        // Gradient Hero Card (1:1 with orig_grades_forecast_dark.png)
        IrisFocusWashCard(
            modifier = Modifier.fillMaxWidth(),
            shape = CouiShape(22.dp, 2.5f),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "本学期预计 GPA",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.88f),
                        )
                        Text(
                            text = String.format(Locale.ROOT, "%.2f", termForecast.haustGpa),
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = 34.sp,
                                lineHeight = 38.sp,
                                letterSpacing = (-1).sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "预计累计 GPA",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Text(
                            text = String.format(Locale.ROOT, "%.2f", combined.haustGpa),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 22.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        if (baseAll.totalCredits > 0) {
                            Text(
                                text = if (gpaDelta >= 0) "较当前 +${String.format(Locale.ROOT, "%.2f", gpaDelta)}"
                                else "较当前 ${String.format(Locale.ROOT, "%.2f", gpaDelta)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ForecastKpiBox(
                        label = "总学分绩点",
                        value = String.format(Locale.ROOT, "%.2f", termForecast.totalCreditPoints),
                        modifier = Modifier.weight(1f),
                    )
                    ForecastKpiBox(
                        label = "推算学分",
                        value = fmtForecastCredit(termForecast.totalCredits),
                        modifier = Modifier.weight(1f),
                    )
                    ForecastKpiBox(
                        label = "加权均分",
                        value = String.format(Locale.ROOT, "%.1f", termForecast.weightedScore),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Live-updating Target GPA reverse calculator card (no extra button!)
        IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "目标总 GPA 反推",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "目标 GPA",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                            color = iris.slate,
                        )
                        Surface(
                            modifier = Modifier.width(76.dp).height(54.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = iris.ground,
                            border = BorderStroke(
                                width = 0.8.dp,
                                color = if (target.toDoubleOrNull() != null && targetGpa == null) errColor else iris.hairline,
                            ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                BasicTextField(
                                    value = target,
                                    onValueChange = onTarget,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 13.sp,
                                        color = iris.ink,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    cursorBrush = SolidColor(iris.iris),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                                    modifier = Modifier.fillMaxSize().semantics { contentDescription = "输入目标 GPA" }.padding(horizontal = 6.dp),
                                    decorationBox = { inner ->
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() }
                                    },
                                )
                            }
                        }
                    }
                }

                when {
                    target.toDoubleOrNull() != null && targetGpa == null -> {
                        Text(
                            text = "请输入大于 0 且不超过 6.00 的目标 GPA。",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                            color = errColor,
                        )
                    }
                    neededAvgGp != null && targetGpa != null && neededAvgGp <= 0.0 -> {
                        Text(
                            text = "当前已达成目标 GPA ${String.format(Locale.ROOT, "%.2f", targetGpa)}，本学期保持全部及格即可稳住。",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                            color = iris.body,
                        )
                    }
                    neededAvgGp != null && targetGpa != null && neededAvgGp <= 5.0 -> {
                        val neededScore = (neededAvgGp * 10.0 + 50.0).coerceIn(60.0, 100.0)
                        Text(
                            text = buildAnnotatedString {
                                append("要将累计河科大 GPA 拉到 ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = iris.ink)) {
                                    append(String.format(Locale.ROOT, "%.2f", targetGpa))
                                }
                                append("，本学期所选课程平均需达到 ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = iris.iris)) {
                                    append("${String.format(Locale.ROOT, "%.1f", neededScore)} 分")
                                }
                                append("（平均单科绩点 ${String.format(Locale.ROOT, "%.2f", neededAvgGp)}）。")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = iris.body,
                        )
                    }
                    neededAvgGp != null && targetGpa != null -> {
                        Text(
                            text = buildAnnotatedString {
                                append("本学期就算全部满分（5.0 绩点），最高可推算至 ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    append(String.format(Locale.ROOT, "%.2f", maxReachable))
                                }
                                append("，需结合后续学期逐步提升。")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = errColor,
                        )
                    }
                    else -> {
                        Text(
                            text = "勾选下方本学期课程并输入目标 GPA，即可反推期末所需平均分。",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                            color = iris.grey,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastKpiBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.15f))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ForecastCourseCard(
    row: ForecastCourse,
    onChange: (ForecastCourse) -> Unit,
    onRemove: (ForecastCourse) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val forecastHaptics = rememberNativeHaptics()
    val gp = row.score?.let(::scorePoint) ?: 0.0
    val cp = row.points
    val isReq = row.factor == 1.2

    IrisCard(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (row.enabled) 1f else 0.45f),
        shape = CouiShape(16.dp, 2.5f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Row 1: Checkbox + inline editable name + factor toggle chip + optional delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Checkbox(
                    checked = row.enabled,
                    onCheckedChange = {
                        forecastHaptics.perform(HapticKind.TICK)
                        onChange(row.copy(enabled = it))
                    },
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "计入试算 ${row.name}" },
                )
                BasicTextField(
                    value = row.name,
                    onValueChange = { onChange(row.copy(name = it)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    ),
                    cursorBrush = SolidColor(iris.iris),
                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                )
                Surface(
                    shape = CircleShape,
                    color = if (isReq) iris.irisTint else iris.chip,
                    border = BorderStroke(0.75.dp, if (isReq) iris.iris.copy(alpha = 0.35f) else iris.hairline),
                    modifier = Modifier
                        .height(24.dp)
                        .clip(CircleShape)
                        .clickable {
                            forecastHaptics.perform(HapticKind.CLICK)
                            onChange(row.copy(factor = if (isReq) 1.0 else 1.2))
                        },
                ) {
                    Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = factorLabel(row.factor),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = if (isReq) iris.iris else iris.slate,
                        )
                    }
                }
                if (row.manual) {
                    IconButton(
                        onClick = {
                            forecastHaptics.perform(HapticKind.HEAVY)
                            onRemove(row)
                        },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "移除课程 ${row.name}",
                            tint = iris.grey,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Row 2: compact inline 学分 + 预计分 + right-aligned 绩点 · 学分绩点
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("学分", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = iris.slate)
                    CompactNumInput(
                        label = "${row.name}学分",
                        value = row.creditText,
                        onValueChange = { onChange(row.copy(creditText = decimalEntry(it, 2, 20))) },
                        placeholder = "0",
                        widthDp = 54,
                        enabled = row.enabled,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("预计分", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = iris.slate)
                    CompactNumInput(
                        label = "${row.name}预计分",
                        value = row.scoreText,
                        onValueChange = { onChange(row.copy(scoreText = decimalEntry(it, 3, 100))) },
                        placeholder = "85",
                        widthDp = 58,
                        enabled = row.enabled,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = buildAnnotatedString {
                        append("绩点 ${String.format(Locale.ROOT, "%.2f", gp)} · 学分绩点 ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = iris.ink)) {
                            append(String.format(Locale.ROOT, "%.2f", cp))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = iris.grey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactNumInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    widthDp: Int,
    enabled: Boolean,
) {
    val iris = IrisKeepsake.palette
    Surface(
        modifier = Modifier.width(widthDp.dp).height(30.dp),
        shape = RoundedCornerShape(8.dp),
        color = iris.ground,
        border = BorderStroke(0.75.dp, iris.hairline),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                    fontFeatureSettings = "tnum",
                ),
                cursorBrush = SolidColor(iris.iris),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                color = iris.grey,
                            )
                        }
                        inner()
                    }
                },
            )
        }
    }
}

internal fun decimalEntry(text: String, wholeDigits: Int, max: Int? = null): String {
    val clean = Normalizer.normalize(text, Normalizer.Form.NFKC).filter { it in '0'..'9' || it == '.' }
    if (clean.isEmpty()) return ""
    val rawWhole = clean.substringBefore('.')
    val whole = rawWhole.trimStart('0').take(wholeDigits).ifEmpty { if (rawWhole.isEmpty()) "" else "0" }
    val result = if ('.' in clean) "$whole.${clean.substringAfter('.').filterNot { it == '.' }.take(2)}" else whole
    return if (max != null && (result.toDoubleOrNull() ?: 0.0) > max) max.toString() else result
}
