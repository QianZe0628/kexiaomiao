package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidSwitch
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

private val electiveCategories = listOf("选修", "公选", "任选", "通识")
internal const val haustGpaFormula = "∑(学分 × 绩点 × 系数) ÷ ∑学分\n必修/限选 ×1.2，公选/选修 ×1.0"

internal fun courseFactor(category: String): Double = if ("限选" !in category && electiveCategories.any { it in category }) 1.0 else 1.2

internal fun factorLabel(factor: Double): String = if (factor == 1.0) "选修 ×1.0" else "必修/限选 ×1.2"

private fun scorePoint(score: Double): Double = if (score < 60.0) 0.0 else roundGpa((score.coerceAtMost(100.0) - 50.0) / 10.0)

internal fun gradePoint(grade: GradeItem): Double? =
    grade.gpa?.takeIf { it.isFinite() && it >= 0 } ?: grade.numericScore?.takeIf(Double::isFinite)?.let(::scorePoint)

private fun roundGpa(value: Double): Double = floor((value + 1e-9) * 100 + 0.5) / 100

internal data class GpaTotals(val credits: Double, val termPoints: Double, val rawPoints: Double) {
    val gpa: Double? get() = if (credits > 0) roundGpa(termPoints / credits) else null

    operator fun plus(other: GpaTotals) =
        GpaTotals(credits + other.credits, termPoints + other.termPoints, rawPoints + other.rawPoints)
}

internal fun gradeTrialKey(grade: GradeItem): String =
    "${grade.semester}|${grade.courseName}|${grade.credits}|${grade.scoreText}"

internal fun historicalGpa(
    grades: List<GradeItem>,
    factorOverrides: Map<String, Double> = emptyMap(),
): GpaTotals =
    grades.groupBy { termKey(it.semester) }.values.fold(GpaTotals(0.0, 0.0, 0.0)) { total, term ->
        var credits = 0.0
        var rawPoints = 0.0
        for (grade in term) {
            val point = gradePoint(grade) ?: continue
            if (!grade.credits.isFinite() || grade.credits <= 0) continue
            val factor = factorOverrides[gradeTrialKey(grade)] ?: courseFactor(grade.category)
            credits += grade.credits
            rawPoints += grade.credits * point * factor
        }
        total + termTotals(credits, rawPoints)
    }

private fun termTotals(credits: Double, rawPoints: Double): GpaTotals =
    GpaTotals(credits, if (credits > 0) roundGpa(rawPoints / credits) * credits else 0.0, rawPoints)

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

@Stable
internal class ForecastState(initial: ForecastDraft, private val save: (ForecastDraft) -> Unit) {
    var draft by mutableStateOf(initial)
        private set
    var autoCourses by mutableStateOf<List<ForecastCourse>>(emptyList())
    val rows by derivedStateOf {
        autoCourses.map { draft.edits[it.id] ?: it } + draft.edits.values.filter(ForecastCourse::manual)
    }

    fun setTarget(target: String) = updateDraft(draft.copy(target = decimalEntry(target, 3)))

    fun addCourse() = update(ForecastCourse("manual:${UUID.randomUUID()}", "新课程 ${rows.size + 1}", "3", manual = true))

    fun update(course: ForecastCourse) = updateDraft(draft.copy(edits = draft.edits + (course.id to course)))

    fun remove(course: ForecastCourse) = updateDraft(draft.copy(edits = draft.edits - course.id))

    private fun updateDraft(next: ForecastDraft) {
        if (draft == next) return
        draft = next
        save(next)
    }
}

@Composable
internal fun rememberForecastDraft(data: CampusSnapshot): ForecastState {
    val context = LocalContext.current
    val storage = remember(context) { SchoolLocalStorage.from(context) }
    val owner = storage?.owner?.collectAsState()?.value?.takeIf { it.username == data.username }
    val term = termKey(data.account?.semesterName.orEmpty())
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
        val gradedNames = graded.filter { termKey(it.semester) == term }
            .map { cleanCourseName(it.courseName) }.toSet()
        val categories = data.grades.items.filter { it.category.isNotBlank() }
            .associate { cleanCourseName(it.courseName) to it.category }
        data.courses.items.groupBy { cleanCourseName(it.name) }.mapNotNull { (name, slots) ->
            if (name.isBlank() || name in gradedNames) return@mapNotNull null
            val credits = slots.firstNotNullOfOrNull { it.credits?.takeIf { value -> value.isFinite() && value > 0 } }
            ForecastCourse("course:$name", name, credits?.toString()?.removeSuffix(".0") ?: "2", factor = courseFactor(categories[name].orEmpty()))
        }
    }
    // The list is derived from the current account snapshot. Saved edits apply only to rows still in the term.
    return remember(forecast, auto) { forecast.apply { autoCourses = auto } }
}

internal data class GpaForecast(
    val term: GpaTotals,
    val cumulative: GpaTotals,
    val weightedCredits: Double,
    val forecastCredits: Double,
    val maximum: Double?,
    val base: GpaTotals,
) {
    fun requiredPoint(target: Double): Double? {
        if (target <= 0 || target > 6 || !target.isFinite() || weightedCredits <= 0) return null
        return (target * (base.credits + forecastCredits) - base.termPoints) / weightedCredits
    }
}

internal fun estimateGpa(base: GpaTotals, rows: List<ForecastCourse>): GpaForecast {
    val active = rows.filter { it.enabled && it.credits > 0 }
    val scored = active.filter { it.score != null }
    val term = termTotals(scored.sumOf(ForecastCourse::credits), scored.sumOf(ForecastCourse::points))
    val credits = active.sumOf(ForecastCourse::credits)
    val weighted = active.sumOf { it.credits * it.factor }
    return GpaForecast(term, base + term, weighted, credits, (base + termTotals(credits, weighted * 5)).gpa, base)
}

private val suggestedScores = listOf("60", "75", "85", "90", "95")

@Composable
internal fun ForecastSummary(grades: List<GradeItem>, rows: List<ForecastCourse>, target: String, onTarget: (String) -> Unit) {
    val base = remember(grades) { historicalGpa(grades) }
    val projection = remember(base, rows) { estimateGpa(base, rows) }
    val delta = base.gpa?.let { historic -> projection.cumulative.gpa?.minus(historic) }
    val targetGpa = target.toDoubleOrNull()?.takeIf { it > 0 && it <= 6 }
    val required = targetGpa?.let(projection::requiredPoint)
    val maxGpa = projection.maximum
    val focus = LocalFocusManager.current
    val iris = IrisKeepsake.palette
    var showSolution by rememberSaveable { mutableStateOf(false) }
    val solve = {
        focus.clearFocus()
        showSolution = required != null
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IrisFocusWashCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("预计累计 GPA", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(metric(projection.cumulative.gpa), style = MaterialTheme.typography.displayMedium, color = Color.White)
                if (base.gpa != null) {
                    Text(
                        "当前 ${metric(base.gpa)} · 变化 ${delta?.let { String.format(Locale.ROOT, "%+.2f", it) } ?: "—"}",
                        color = Color.White, style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text("未计入历史成绩", style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
                HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.3f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GradeMetric("本学期 GPA", metric(projection.term.gpa), Modifier.weight(1f))
                    GradeMetric("推算学分", metric(projection.term.credits), Modifier.weight(1f))
                }
                Text("总学分绩点 ${metric(projection.cumulative.rawPoints)}", color = Color.White,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        IrisCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("目标累计 GPA 反推", style = MaterialTheme.typography.titleMedium, color = iris.ink)
                OutlinedTextField(
                    target, { showSolution = false; onTarget(it) }, Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    shape = CouiShape(14.dp, 2.5f),
                    label = { Text("目标 GPA") }, singleLine = true,
                    isError = target.isNotEmpty() && targetGpa == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { solve() }),
                )
                LiquidButton(
                    text = "反推所需分数", onClick = solve,
                    modifier = Modifier.fillMaxWidth(), enabled = required != null,
                )
                val result = when {
                    target.isNotEmpty() && targetGpa == null -> "目标 GPA 需大于 0 且不超过 6.00。"
                    projection.weightedCredits <= 0 -> "先添加课程，并填写大于 0 的学分。"
                    targetGpa == null || required == null || !showSolution -> "按已选课程的学分和系数，计算期末所需加权均分。"
                    maxGpa != null && targetGpa > maxGpa -> "所选课程全部满分，累计 GPA 最高为 ${metric(maxGpa)}。"
                    required <= 0 -> "所选课程全部及格即可维持目标 GPA。"
                    else -> {
                        val score = String.format(Locale.ROOT, "%.1f", (required * 10 + 50).coerceIn(60.0, 100.0))
                        "建议加权均分达到 $score 分，平均单科绩点 ${metric(required.coerceAtMost(5.0))}。"
                    }
                }
                Text(
                    result,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = if (showSolution && required != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
                    color = if (showSolution && required != null) iris.iris else iris.body,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ForecastCourseCard(row: ForecastCourse, onChange: (ForecastCourse) -> Unit, onRemove: (ForecastCourse) -> Unit) {
    val focus = LocalFocusManager.current
    IrisCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.name.ifBlank { "新课程" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                LiquidSwitch(row.enabled, { onChange(row.copy(enabled = it)) },
                    Modifier.semantics { contentDescription = "计入试算 ${row.name}" })
            }
            LiquidChip(
                text = factorLabel(row.factor), selected = row.factor == 1.2,
                onClick = { onChange(row.copy(factor = if (row.factor == 1.2) 1.0 else 1.2)) },
            )
            if (row.manual) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        row.name, { onChange(row.copy(name = it)) }, Modifier.weight(1f),
                        label = { Text("课程名称") }, singleLine = true,
                    )
                    LiquidButton("移除", { onRemove(row) }, Modifier.padding(start = 8.dp), primary = false)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    row.creditText, { onChange(row.copy(creditText = decimalEntry(it, 2, 20))) }, Modifier.weight(1f),
                    label = { Text("学分") }, singleLine = true, enabled = row.enabled,
                    shape = CouiShape(14.dp, 2.5f),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    row.scoreText, { onChange(row.copy(scoreText = decimalEntry(it, 3, 100))) }, Modifier.weight(1f),
                    label = { Text("预计分") }, singleLine = true, enabled = row.enabled,
                    shape = CouiShape(14.dp, 2.5f),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
            }
            if (row.enabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestedScores.forEach { score ->
                        LiquidChip(
                            text = score, selected = row.scoreText == score,
                            onClick = { onChange(row.copy(scoreText = score)) },
                        )
                    }
                }
            }
            val score = row.score
            Text(
                when {
                    !row.enabled -> "已排除"
                    row.credits <= 0.0 -> "请填写大于 0 的学分"
                    score == null -> "待填写预计分数"
                    else -> "绩点 " + metric(scorePoint(score)) + " · 学分绩点 " + metric(row.points)
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = IrisKeepsake.palette.grey,
            )
        }
    }
}

internal fun decimalEntry(text: String, wholeDigits: Int, max: Int? = null): String {
    val clean = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(',', '.').filter { it in '0'..'9' || it == '.' }
    if (clean.isEmpty()) return ""
    val raw = clean.substringBefore('.').trimStart('0').ifEmpty { "0" }
    if (max != null && raw.length > wholeDigits) return max.toString()
    val whole = raw.take(wholeDigits)
    val result = if ('.' in clean) "$whole.${clean.substringAfter('.').filterNot { it == '.' }.take(2)}" else whole
    return if (max != null && (result.toDoubleOrNull() ?: 0.0) > max) max.toString() else result
}
