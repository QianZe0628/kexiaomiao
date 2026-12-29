package cn.edu.haust.campusassistant.feature.evaluation

import cn.edu.haust.campusassistant.feature.electives.EamsElectivesClient
import java.text.Normalizer
import kotlin.math.floor
import kotlin.math.roundToInt

const val EVALUATION_LIST_URL = "${EamsElectivesClient.BASE}quality/stdFinishEvaluate.action"
const val EVALUATION_ANSWER_URL = "${EamsElectivesClient.BASE}quality/stdFinishEvaluate!answer.action"
const val EVALUATION_SAVE_URL = "${EamsElectivesClient.BASE}quality/stdFinishEvaluate!saveAnswer.action"

data class EvaluationRow(
    val index: Int, val courseNo: String, val courseName: String, val category: String, val teacherName: String,
    val scoreField: String, val contentField: String, val teacherId: String, val lessonId: String,
    val initialScore: String = "", val initialComment: String = "", val maxCommentLength: Int = 200,
)
data class EvaluationRules(
    val minScore: Double = 60.0, val maxScore: Double = 100.0, val minGap: Double = 0.2,
    val highThreshold: Double = 90.0, val maxHighRatio: Double = 0.4, val rawRuleText: String? = null,
    val inclusiveHighThreshold: Boolean = false,
)
enum class EvaluationStatus { OK, DONE, NOT_OPEN, AUTH_REQUIRED, RATE_LIMITED, REJECTED, UNSUPPORTED, ERROR }
data class EvaluationFormResult(
    val fetchedAt: String = java.time.Instant.now().toString(), val status: EvaluationStatus,
    val term: String? = null, val token: String = "", val actionPath: String = EVALUATION_SAVE_URL,
    val hiddenFields: Map<String, String> = emptyMap(), val rows: List<EvaluationRow> = emptyList(),
    val rules: EvaluationRules = EvaluationRules(), val portalUrl: String = EVALUATION_LIST_URL, val message: String = "",
) {
    override fun toString() = "EvaluationFormResult(status=$status, rowCount=${rows.size})"
}
data class EvaluationSubmitEntry(val scoreField: String, val contentField: String, val score: String, val comment: String = "")
data class EvaluationSubmitPayload(
    val token: String, val actionPath: String, val entries: List<EvaluationSubmitEntry>,
    val hiddenFields: Map<String, String> = emptyMap(), val rules: EvaluationRules = EvaluationRules(),
) {
    override fun toString() = "EvaluationSubmitPayload(entryCount=${entries.size})"
}
data class EvaluationSubmitResult(val ok: Boolean, val status: EvaluationStatus, val message: String, val portalUrl: String = EVALUATION_LIST_URL)
enum class EvaluationPreset { HIGH_GRADIENT, BALANCED_GRADIENT, GENTLE_GRADIENT }
data class EvaluationGapConflict(val aField: String, val bField: String, val aName: String, val bName: String, val diff: Double)
data class EvaluationValidation(
    val valid: Boolean, val filledCount: Int, val totalCount: Int, val missingFields: List<String>,
    val outOfRangeFields: List<String>, val tooLongCommentFields: List<String>, val gapConflictFields: Set<String>,
    val gapConflictPairs: List<EvaluationGapConflict>, val highCount: Int, val maxHighCount: Int,
    val highRatio: Double, val overHighQuota: Boolean, val issues: List<String>,
)

object EvaluationEngine {
    private val scoreRegex = Regex("""\d+(?:\.\d{1,2})?""")
    private fun scaled(value: Double) = (value * 100).roundToInt()
    private fun highScoreFloor(rules: EvaluationRules) = scaled(rules.highThreshold) + if (rules.inclusiveHighThreshold) 0 else 1
    fun parseScoreInput(raw: String): Double? = raw.trim().takeIf(scoreRegex::matches)?.toDoubleOrNull()?.takeIf(Double::isFinite)
    fun parseEvaluationRuleText(raw: String): EvaluationRules {
        val text = Normalizer.normalize(raw, Normalizer.Form.NFKC).replace(Regex("\\s+"), " ")
        val range = Regex("""打分区间\s*(\d+(?:\.\d+)?)\s*[-~—–至]\s*(\d+(?:\.\d+)?)""").find(text)
        val gap = Regex("""分差不能小于\s*(\d+(?:\.\d+)?)""").find(text)
        val ratio = Regex("""(?:(超过|高于)\s*)?(\d+(?:\.\d+)?)\s*分\s*(及?以上)?\s*人数占比上限\s*(\d+(?:\.\d+)?)\s*%""").find(text)
        val min = range?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..<100.0 } ?: 60.0
        val max = range?.groupValues?.get(2)?.toDoubleOrNull()?.takeIf { it > min && it <= 150 } ?: 100.0
        return EvaluationRules(min, max, gap?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..10.0 } ?: 0.2,
            ratio?.groupValues?.get(2)?.toDoubleOrNull()?.takeIf { it > min && it < max } ?: 90.0,
            ratio?.groupValues?.get(4)?.toDoubleOrNull()?.div(100)?.takeIf { it in 0.0..1.0 } ?: 0.4,
            Regex("""满分[^。；\n]{0,80}上限\s*\d+(?:\.\d+)?%""").find(text)?.value,
            inclusiveHighThreshold = ratio?.groupValues?.get(3)?.isNotEmpty() == true)
    }

    fun validateEvaluationDraft(
        rows: List<EvaluationRow>, scores: Map<String, String>, comments: Map<String, String> = emptyMap(),
        rules: EvaluationRules = EvaluationRules(),
    ): EvaluationValidation {
        val low = scaled(rules.minScore)
        val high = scaled(rules.maxScore)
        val threshold = highScoreFloor(rules)
        val minGap = scaled(rules.minGap)
        val maxHigh = floor(rows.size * rules.maxHighRatio + 1e-9).toInt()
        val missing = mutableListOf<String>()
        val range = mutableListOf<String>()
        val long = mutableListOf<String>()
        val valid = mutableListOf<Pair<EvaluationRow, Int>>()
        for (row in rows) {
            val score = parseScoreInput(scores[row.scoreField].orEmpty())?.let(::scaled)
            when {
                score == null -> missing += row.scoreField
                score !in low..high -> range += row.scoreField
                else -> valid += row to score
            }
            if (comments[row.contentField].orEmpty().length > row.maxCommentLength.takeIf { it > 0 }.let { it ?: 200 }) {
                long += row.contentField
            }
        }
        val count = valid.count { it.second >= threshold }
        val sorted = valid.sortedByDescending { it.second }
        val conflicts = buildList {
            for (i in sorted.indices) {
                val (a, sa) = sorted[i]
                for (j in (i + 1) until sorted.size) {
                    val (b, sb) = sorted[j]
                    if (sa - sb >= minGap) break
                    add(EvaluationGapConflict(a.scoreField, b.scoreField, "${a.courseName}（${a.teacherName}）",
                        "${b.courseName}（${b.teacherName}）", (sa - sb) / 100.0))
                }
            }
        }
        val conflictFields = conflicts.flatMap { listOf(it.aField, it.bField) }.toSet()
        val issues = buildList {
            if (rows.isEmpty()) add("暂无可提交的评教课程")
            if (missing.isNotEmpty()) add("还有 ${missing.size} 位老师未填写有效分数")
            if (range.isNotEmpty()) add("有 ${range.size} 项分数不在 ${rules.minScore}-${rules.maxScore} 区间")
            if (conflicts.isNotEmpty()) add("有 ${conflictFields.size} 项分差不足 ${rules.minGap}")
            if (count > maxHigh) add("${rules.highThreshold} 分及以上共 $count 人，超过上限 $maxHigh 人")
            if (long.isNotEmpty()) add("有 ${long.size} 条评语超过字数上限")
        }
        return EvaluationValidation(issues.isEmpty(), valid.size, rows.size, missing, range, long, conflictFields, conflicts,
            count, maxHigh, if (rows.isEmpty()) 0.0 else count.toDouble() / rows.size, count > maxHigh, issues)
    }

    fun generateCompliantScores(
        rows: List<EvaluationRow>, preset: EvaluationPreset = EvaluationPreset.HIGH_GRADIENT, rules: EvaluationRules = EvaluationRules(),
    ): Map<String, String> {
        val n = rows.size
        if (n == 0) return emptyMap()
        val bottom = scaled(rules.minScore)
        val top = scaled(rules.maxScore)
        val threshold = scaled(rules.highThreshold)
        val maxLow = minOf(top, highScoreFloor(rules) - 1)
        val minGap = scaled(rules.minGap).coerceAtLeast(1)
        val maxHigh = floor(n * rules.maxHighRatio + 1e-9).toInt().coerceIn(0, n)
        val highCount = if (preset == EvaluationPreset.GENTLE_GRADIENT) minOf(maxHigh, n / 5) else maxHigh
        val lowCount = n - highCount
        var highStart = minOf(top, listOf(9800, 9500, 9300)[preset.ordinal])
        var lowStart = minOf(threshold - 1, listOf(8950, 8850, 8750)[preset.ordinal])
        if (highCount > 0 && lowCount > 0 && highStart <= threshold) highStart = minOf(top, threshold + minGap)

        val candidates = listOf(50, 40, 30, 25, 20, minGap).filter { it >= minGap }.distinct().sortedDescending()
        var step = candidates.firstOrNull { stride ->
            val lastHigh = highStart - (highCount - 1) * stride
            (highCount == 0 || lastHigh > threshold) &&
                (lowCount == 0 || lowStart - (lowCount - 1) * stride >= bottom) &&
                (highCount == 0 || lowCount == 0 || lastHigh - lowStart >= minGap)
        } ?: minGap

        if (lowCount > 0 && lowStart - (lowCount - 1) * step < bottom) {
            val tightLowStart = threshold - (minGap / 2).coerceIn(10, 50)
            lowStart = maxOf(bottom + (lowCount - 1) * minGap, minOf(maxLow, tightLowStart))
            step = fitStride(step, lowStart - bottom, lowCount, minGap)
        }
        if (highCount > 0 && highStart - (highCount - 1) * step <= threshold) {
            highStart = top
            step = fitStride(step, top - (threshold + 1), highCount, minGap)
        }

        val lowStep = fitStride(step, lowStart - bottom, lowCount, minGap)
        val safeLowStart = maxOf(bottom + (lowCount - 1) * lowStep, minOf(maxLow, lowStart))
        val minHigh = if (lowCount > 0) maxOf(threshold + 1, safeLowStart + minGap) else threshold + 1
        val highStep = fitStride(step, top - minHigh, highCount, minGap)
        val safeHighStart = minOf(top, maxOf(highStart, minHigh + (highCount - 1) * highStep))
        fun scores(high: Int, low: Int, highStride: Int, lowStride: Int): Map<String, String> {
            val values = List(highCount) { high - it * highStride } + List(lowCount) { low - it * lowStride }
            return rows.zip(values).associate { (row, score) -> row.scoreField to (score / 100.0).toString() }
        }

        val preferred = scores(safeHighStart, safeLowStart, highStep, lowStep)
        if (validateEvaluationDraft(rows, preferred, rules = rules).valid) return preferred
        val packedHigh = maxOf(threshold + 1, if (lowCount > 0) maxLow + minGap else threshold + 1)
        val packed = scores(packedHigh + (highCount - 1) * minGap, maxLow, minGap, minGap)
        return packed.takeIf { validateEvaluationDraft(rows, it, rules = rules).valid }.orEmpty()
    }

    private fun fitStride(step: Int, available: Int, count: Int, minimum: Int): Int =
        if (count > 1) (available / (count - 1)).coerceIn(minimum, step) else step

    private val comments = listOf(
        "老师备课充分，讲解条理清晰，重点突出。",
        "授课耐心细致，课堂氛围融洽，收获很多。",
        "内容扎实，理论联系实际，答疑及时认真。",
        "教学态度严谨负责，讲解通俗易懂。",
        "课程结构合理，案例丰富，学习体验很好。",
        "老师亲和力强，注重引导思考，值得推荐。",
    )

    fun generateDefaultComments(rows: List<EvaluationRow>): Map<String, String> =
        rows.mapIndexed { index, row ->
            row.contentField to comments[index % comments.size].take(row.maxCommentLength.takeIf { it > 0 } ?: 200)
        }.toMap()
}
