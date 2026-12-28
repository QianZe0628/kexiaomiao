package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import com.itos.coui.shape.CouiShape
import java.text.Normalizer
import java.util.Locale
import kotlin.math.min
import kotlin.math.round

enum class PublicElectiveBucketId(
    val label: String,
    val shortLabel: String,
    val requiredCredits: Double,
    val pattern: Regex,
) {
    HUMANITIES_SCIENCE("人文社科与自然科学", "人文·自然", 4.0, Regex("^(人文社科|人文社会科学|自然科学)$")),
    ARTS_PE("艺体教育", "艺体", 2.0, Regex("^(艺体教育|艺术教育|艺术体育|艺体|美育)$")),
    CAREER("就业指导", "就业", 2.0, Regex("^就业指导$")),
    INNOVATION("创新创业", "创新", 2.0, Regex("^创新创业$")),
    MENTAL_HEALTH("心理健康", "心理", 2.0, Regex("^心理健康$")),
}

enum class BucketProgressStatus { DONE, IN_PROGRESS, MISSING }

data class PublicElectiveCourseRef(
    val code: String,
    val name: String,
    val category: String,
    val credits: Double,
    val term: String,
    val inProgress: Boolean,
)

data class PublicElectiveBucketProgress(
    val bucket: PublicElectiveBucketId,
    val earnedCredits: Double,
    val inProgressCredits: Double,
    val projectedCredits: Double,
    val remainingCredits: Double,
    val status: BucketProgressStatus,
    val passedCourses: List<PublicElectiveCourseRef>,
    val enrolledCourses: List<PublicElectiveCourseRef>,
)

data class PublicElectiveAudit(
    val requiredTotal: Double,
    val earnedCappedTotal: Double,
    val projectedCappedTotal: Double,
    val remainingTotal: Double,
    val buckets: List<PublicElectiveBucketProgress>,
    val hasGradeHistory: Boolean,
)

object PublicElectiveCalculator {
    private val prefixRegex = Regex("^(公共选修课?|公选课?|通识选修课?)[\\-:·/：]?")
    private val termRegex = Regex("(20\\d{2})\\s*[-–/]\\s*(20\\d{2})\\D*([123一二三])")

    fun normalizeBucket(category: String?): PublicElectiveBucketId? {
        val cleaned = Normalizer.normalize(category.orEmpty(), Normalizer.Form.NFKC)
            .replace(Regex("\\s+"), "")
            .replace(prefixRegex, "")
            .replace("(", "")
            .replace(")", "")
            .replace("（", "")
            .replace("）", "")
            .removeSuffix("类")
        return PublicElectiveBucketId.entries.firstOrNull { it.pattern.matches(cleaned) }
    }

    fun isPublicElective(category: String?): Boolean = normalizeBucket(category) != null

    fun normalizeTerm(term: String?): String {
        val s = Normalizer.normalize(term.orEmpty(), Normalizer.Form.NFKC).trim()
        if (s.isEmpty()) return ""
        val m = termRegex.find(s)
        if (m != null) {
            val sem = when (m.groupValues[3]) {
                "一" -> "1"
                "二" -> "2"
                "三" -> "3"
                else -> m.groupValues[3]
            }
            return "${m.groupValues[1]}-${m.groupValues[2]}-$sem"
        }
        return s.lowercase().replace(Regex("\\s+"), "")
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().replace(Regex("\\s+"), "")

    private fun sameCourse(codeA: String, nameA: String, codeB: String, nameB: String): Boolean {
        val ca = norm(codeA)
        val cb = norm(codeB)
        if (ca.isNotEmpty() && cb.isNotEmpty()) return ca == cb
        val na = norm(nameA)
        return na.isNotEmpty() && na == norm(nameB)
    }

    private fun r4(v: Double): Double = round(v * 10000.0) / 10000.0

    fun compute(
        grades: List<GradeItem>,
        enrolledCourses: List<CourseItem> = emptyList(),
        currentTerm: String = "",
    ): PublicElectiveAudit {
        val passed = grades.filter { it.passed && it.credits.isFinite() && it.credits > 0.0 }
        val accepted = mutableListOf<PublicElectiveCourseRef>()
        val inProgress = mutableListOf<PublicElectiveCourseRef>()

        for (g in passed) {
            if (!isPublicElective(g.category)) continue
            if (accepted.any { sameCourse(it.code, it.name, g.courseCode, g.courseName) }) continue
            accepted += PublicElectiveCourseRef(
                code = g.courseCode,
                name = g.courseName,
                category = g.category,
                credits = g.credits,
                term = g.semester,
                inProgress = false,
            )
        }

        val normCurrentTerm = normalizeTerm(currentTerm)
        val uniqueEnrolled = enrolledCourses.distinctBy { it.name.trim().lowercase() }
        for (c in uniqueEnrolled) {
            val cat = c.category.orEmpty()
            val cr = c.credits ?: 0.0
            if (!isPublicElective(cat) || !cr.isFinite() || cr <= 0.0) continue
            if (passed.any { sameCourse(it.courseCode, it.courseName, c.code, c.name) }) continue
            if (normCurrentTerm.isNotEmpty() && grades.any { g ->
                    !g.passed &&
                        sameCourse(g.courseCode, g.courseName, c.code, c.name) &&
                        normalizeTerm(g.semester) == normCurrentTerm
                }
            ) {
                continue
            }
            if (inProgress.any { sameCourse(it.code, it.name, c.code, c.name) }) continue
            inProgress += PublicElectiveCourseRef(
                code = c.code,
                name = c.name,
                category = cat,
                credits = cr,
                term = currentTerm,
                inProgress = true,
            )
        }

        val buckets = PublicElectiveBucketId.entries.map { bucket ->
            val pList = accepted.filter { normalizeBucket(it.category) == bucket }
            val eList = inProgress.filter { normalizeBucket(it.category) == bucket }
            val earned = r4(pList.sumOf { it.credits })
            val prog = r4(eList.sumOf { it.credits })
            val projected = r4(earned + prog)
            val remEarned = (bucket.requiredCredits - earned).coerceAtLeast(0.0)
            val remProj = (bucket.requiredCredits - projected).coerceAtLeast(0.0)
            val status = when {
                remEarned <= 1e-6 -> BucketProgressStatus.DONE
                remProj <= 1e-6 -> BucketProgressStatus.IN_PROGRESS
                else -> BucketProgressStatus.MISSING
            }
            PublicElectiveBucketProgress(
                bucket = bucket,
                earnedCredits = earned,
                inProgressCredits = prog,
                projectedCredits = projected,
                remainingCredits = r4(remProj),
                status = status,
                passedCourses = pList,
                enrolledCourses = eList,
            )
        }
        val reqTotal = buckets.sumOf { it.bucket.requiredCredits }
        val earnedCapped = r4(buckets.sumOf { min(it.earnedCredits, it.bucket.requiredCredits) })
        val projCapped = r4(buckets.sumOf { min(it.projectedCredits, it.bucket.requiredCredits) })
        return PublicElectiveAudit(
            requiredTotal = reqTotal,
            earnedCappedTotal = earnedCapped,
            projectedCappedTotal = projCapped,
            remainingTotal = r4((reqTotal - projCapped).coerceAtLeast(0.0)),
            buckets = buckets,
            hasGradeHistory = grades.isNotEmpty(),
        )
    }
}

enum class PublicElectiveCardMode {
    COMPACT,
    EXPANDED,
    INTERACTIVE,
}

private fun inProgressWord(courses: List<RoundElectedCourseRef>): String {
    val hasEnrolled = courses.any { it.source == PublicElectiveSource.ENROLLED }
    val hasElected = courses.any { it.source == PublicElectiveSource.ELECTED }
    return when {
        hasElected && hasEnrolled -> "在修/已选"
        hasElected -> "已选"
        else -> "在修"
    }
}

private fun PublicElectiveAudit.toResult(): PublicElectiveAuditResult {
    val mappedBuckets = buckets.map { b ->
        PublicElectiveBucketResult(
            id = b.bucket,
            earnedCredits = b.earnedCredits,
            inProgressCredits = b.inProgressCredits,
            projectedCredits = b.projectedCredits,
            remainingCredits = b.remainingCredits,
            remainingEarnedOnly = (b.bucket.requiredCredits - b.earnedCredits).coerceAtLeast(0.0),
            status = b.status,
            passedCourses = b.passedCourses.map { ref ->
                RoundElectedCourseRef(ref.code, ref.name, ref.category, ref.credits, ref.term, source = PublicElectiveSource.PASSED)
            },
            enrolledCourses = b.enrolledCourses.map { ref ->
                RoundElectedCourseRef(ref.code, ref.name, ref.category, ref.credits, ref.term, source = PublicElectiveSource.ENROLLED)
            },
        )
    }
    return PublicElectiveAuditResult(
        requiredTotal = requiredTotal,
        earnedCappedTotal = earnedCappedTotal,
        projectedCappedTotal = projectedCappedTotal,
        earnedRawTotal = mappedBuckets.sumOf { it.earnedCredits },
        inProgressRawTotal = mappedBuckets.sumOf { it.inProgressCredits },
        remainingTotal = remainingTotal,
        buckets = mappedBuckets,
        hasGradeHistory = hasGradeHistory,
    )
}

@Composable
fun PublicElectiveCard(
    audit: PublicElectiveAudit,
    modifier: Modifier = Modifier,
    mode: PublicElectiveCardMode = PublicElectiveCardMode.COMPACT,
    defaultExpanded: Boolean = true,
    title: String? = null,
    activeBucket: PublicElectiveBucketId? = null,
    onSelectBucket: ((PublicElectiveBucketId?) -> Unit)? = null,
    onOpenElectives: (() -> Unit)? = null,
    onOpenElectivesForBucket: ((PublicElectiveBucketId?) -> Unit)? = null,
    onSyncGrades: (() -> Unit)? = null,
    syncingGrades: Boolean = false,
) = PublicElectiveCard(
    audit = audit.toResult(),
    modifier = modifier,
    mode = mode,
    defaultExpanded = defaultExpanded,
    title = title,
    activeBucket = activeBucket,
    onSelectBucket = onSelectBucket,
    onOpenElectives = onOpenElectives,
    onOpenElectivesForBucket = onOpenElectivesForBucket,
    onSyncGrades = onSyncGrades,
    syncingGrades = syncingGrades,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PublicElectiveCard(
    audit: PublicElectiveAuditResult,
    modifier: Modifier = Modifier,
    mode: PublicElectiveCardMode = PublicElectiveCardMode.COMPACT,
    defaultExpanded: Boolean = true,
    title: String? = null,
    activeBucket: PublicElectiveBucketId? = null,
    onSelectBucket: ((PublicElectiveBucketId?) -> Unit)? = null,
    onOpenElectives: (() -> Unit)? = null,
    onOpenElectivesForBucket: ((PublicElectiveBucketId?) -> Unit)? = null,
    onSyncGrades: (() -> Unit)? = null,
    syncingGrades: Boolean = false,
) {
    val iris = IrisKeepsake.palette
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val doneColor = if (isDark) Color(0xFF34D399) else Color(0xFF16A34A)
    val missingColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val partialColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    var expanded by rememberSaveable(mode) { mutableStateOf(defaultExpanded) }

    val requiredTotal = audit.requiredTotal.takeIf { it > 0.0 } ?: 12.0
    val earnedRatio = (audit.earnedCappedTotal / requiredTotal).toFloat().coerceIn(0f, 1f)
    val inProgCapped = (audit.projectedCappedTotal - audit.earnedCappedTotal).coerceAtLeast(0.0)
    val inProgRatio = (inProgCapped / requiredTotal).toFloat().coerceIn(0f, (1f - earnedRatio).coerceAtLeast(0f))

    val earnedRaw = audit.earnedRawTotal
    val inProgRaw = audit.inProgressRawTotal
    val doneBuckets = audit.doneBuckets
    val inProgBuckets = audit.inProgressBuckets
    val missingBuckets = audit.missingBuckets
    val globalInProgWord = inProgressWord(audit.buckets.flatMap { it.enrolledCourses })

    val totalStatusColor = when {
        missingBuckets.isNotEmpty() -> missingColor
        inProgBuckets.isNotEmpty() -> iris.iris
        else -> doneColor
    }
    val totalStatusText = when {
        missingBuckets.isNotEmpty() -> "缺 ${missingBuckets.size} 类"
        inProgBuckets.isNotEmpty() -> "${globalInProgWord}可齐"
        else -> "已全部达标"
    }

    val openForBucket: (PublicElectiveBucketId?) -> Unit = { bucket ->
        when {
            onOpenElectivesForBucket != null -> onOpenElectivesForBucket(bucket)
            onOpenElectives != null -> onOpenElectives()
        }
    }
    val hasOpenAction = onOpenElectivesForBucket != null || onOpenElectives != null

    fun bucketAccent(b: PublicElectiveBucketResult): Color = when {
        b.status == BucketProgressStatus.DONE -> doneColor
        b.status == BucketProgressStatus.IN_PROGRESS -> iris.iris
        b.earnedCredits > 0.0 || b.inProgressCredits > 0.0 -> partialColor
        else -> missingColor
    }

    fun bucketCompactValue(b: PublicElectiveBucketResult): String {
        val e = fmtCredit(b.earnedCredits)
        val ip = fmtCredit(b.inProgressCredits)
        val req = fmtCredit(b.requiredCredits)
        return when {
            b.status == BucketProgressStatus.DONE -> "$e/$req ✓"
            b.status == BucketProgressStatus.IN_PROGRESS -> "$e+$ip/$req ${inProgressWord(b.enrolledCourses)}"
            b.earnedCredits > 0.0 && b.inProgressCredits > 0.0 -> "$e+$ip/$req 差${fmtCredit(b.remainingCredits)}"
            b.earnedCredits > 0.0 -> "$e/$req 差${fmtCredit(b.remainingCredits)}"
            b.inProgressCredits > 0.0 -> "0+$ip/$req 差${fmtCredit(b.remainingCredits)}"
            else -> "0/$req 未修"
        }
    }

    fun bucketPillText(b: PublicElectiveBucketResult): String {
        val req = fmtCredit(b.requiredCredits)
        return when {
            b.status == BucketProgressStatus.DONE -> "${b.shortLabel} ${fmtCredit(b.earnedCredits)}/$req ✓"
            b.status == BucketProgressStatus.IN_PROGRESS ->
                "${b.shortLabel} ${fmtCredit(b.earnedCredits)}+${fmtCredit(b.inProgressCredits)}/$req"
            b.earnedCredits > 0.0 || b.inProgressCredits > 0.0 ->
                "${b.shortLabel} ${fmtCredit(b.projectedCredits)}/$req"
            else -> "${b.shortLabel} 缺${fmtCredit(b.remainingCredits)}"
        }
    }

    IrisCard(modifier = modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
        when (mode) {
            PublicElectiveCardMode.INTERACTIVE -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title ?: "公选课缺口核查（点类型筛选）",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        Text(
                            text = buildString {
                                append("已修").append(fmtCredit(earnedRaw))
                                if (inProgRaw > 0.0) append("+$globalInProgWord").append(fmtCredit(inProgRaw))
                                append(" / ").append(fmtCredit(requiredTotal)).append("分")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Bold,
                            color = iris.iris,
                        )
                    }

                    DualSegmentBar(
                        earnedRatio = earnedRatio,
                        inProgRatio = inProgRatio,
                        earnedColor = doneColor,
                        inProgColor = iris.iris,
                        trackColor = iris.chip,
                        height = 5.dp,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        audit.buckets.forEach { b ->
                            val accent = bucketAccent(b)
                            val selected = activeBucket == b.id
                            Surface(
                                shape = CircleShape,
                                color = if (selected) accent else accent.copy(alpha = 0.12f),
                                border = BorderStroke(
                                    width = if (selected) 1.dp else 0.75.dp,
                                    color = if (selected) accent else accent.copy(alpha = 0.30f),
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onSelectBucket?.invoke(if (selected) null else b.id) },
                            ) {
                                Text(
                                    text = bucketPillText(b),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (!audit.hasGradeHistory) {
                        SyncHintBox(
                            text = "尚未同步历年成绩，当前仅统计本学期课程。",
                            syncing = syncingGrades,
                            onSyncGrades = onSyncGrades,
                        )
                    }
                }
            }

            PublicElectiveCardMode.EXPANDED -> {
                val coveredBuckets = audit.buckets.filter { it.earnedCredits > 0.0 || it.inProgressCredits > 0.0 }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title ?: "公选课毕业学分进度",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        StatusBadgePill(totalStatusText, totalStatusColor)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                append("已修 ")
                                withStyle(SpanStyle(color = doneColor, fontWeight = FontWeight.Bold)) {
                                    append(fmtCredit(earnedRaw))
                                }
                                if (inProgRaw > 0.0) {
                                    append(" + $globalInProgWord ")
                                    withStyle(SpanStyle(color = iris.iris, fontWeight = FontWeight.Bold)) {
                                        append(fmtCredit(inProgRaw))
                                    }
                                }
                                append(" / ")
                                withStyle(SpanStyle(color = iris.ink, fontWeight = FontWeight.Bold)) {
                                    append("${fmtCredit(requiredTotal)} 学分")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.slate,
                        )
                        Text(
                            text = if (audit.remainingTotal > 1e-6) "仍缺 ${fmtCredit(audit.remainingTotal)} 学分" else "5 类均已覆盖",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.slate,
                        )
                    }

                    DualSegmentBar(
                        earnedRatio = earnedRatio,
                        inProgRatio = inProgRatio,
                        earnedColor = doneColor,
                        inProgColor = iris.iris,
                        trackColor = iris.chip,
                        height = 7.dp,
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = iris.ground,
                        border = BorderStroke(0.75.dp, iris.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "已达标 / 本学期在修或已选补齐",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.ink,
                                )
                                Text(
                                    text = "${coveredBuckets.size} / ${audit.buckets.size} 类",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = iris.grey,
                                )
                            }
                            if (coveredBuckets.isEmpty()) {
                                Text(
                                    text = "暂未检测到已修或本学期在修的公选课。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iris.grey,
                                )
                            } else {
                                coveredBuckets.forEach { b ->
                                    val accent = bucketAccent(b)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = iris.card,
                                        border = BorderStroke(0.75.dp, iris.hairline),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = b.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = iris.ink,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = bucketCompactValue(b),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.Bold,
                                                    color = accent,
                                                )
                                            }
                                            if (b.passedCourses.isNotEmpty() || b.enrolledCourses.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    b.passedCourses.forEach { ref ->
                                                        CourseTagChip("已修 · ${ref.name} (${fmtCredit(ref.credits)}分)", enrolled = false)
                                                    }
                                                    b.enrolledCourses.forEach { ref ->
                                                        val prefix = if (ref.source == PublicElectiveSource.ELECTED) "已选" else "在修"
                                                        CourseTagChip("$prefix · ${ref.name} (${fmtCredit(ref.credits)}分)", enrolled = true)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (missingBuckets.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = iris.ground,
                            border = BorderStroke(0.75.dp, iris.hairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "仍缺未选（毕业前需补齐）",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    Text(
                                        text = "${missingBuckets.size} 类待补",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = missingColor,
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    missingBuckets.forEach { b ->
                                        Surface(
                                            shape = CircleShape,
                                            color = missingColor.copy(alpha = 0.14f),
                                            border = BorderStroke(0.75.dp, missingColor.copy(alpha = 0.35f)),
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable(enabled = hasOpenAction) { openForBucket(b.id) },
                                        ) {
                                            Text(
                                                text = "${b.shortLabel} 差 ${fmtCredit(b.remainingCredits)} 分",
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                color = missingColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!audit.hasGradeHistory) {
                        SyncHintBox(
                            text = "尚未同步历年成绩，无法排除已修公选课。",
                            syncing = syncingGrades,
                            onSyncGrades = onSyncGrades,
                        )
                    }

                    if (hasOpenAction) {
                        LiquidButton(
                            text = if (missingBuckets.isNotEmpty()) "去选课中心补齐缺口" else "前往选课中心",
                            onClick = { openForBucket(missingBuckets.firstOrNull()?.id) },
                            primary = true,
                            height = 40.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            PublicElectiveCardMode.COMPACT -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { expanded = !expanded }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(iris.irisTint)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "公选",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = iris.iris,
                                )
                            }
                            Text(
                                text = title ?: "公选课毕业学分进度",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (expanded) "收起公选核查" else "展开公选核查",
                                tint = iris.grey,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (hasOpenAction) {
                            Text(
                                text = "去选课 ›",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = iris.iris,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { openForBucket(missingBuckets.firstOrNull()?.id) }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                append("已修通过 ")
                                withStyle(SpanStyle(color = doneColor, fontWeight = FontWeight.Bold)) {
                                    append(fmtCredit(earnedRaw))
                                }
                                if (inProgRaw > 0.0) {
                                    append(" + $globalInProgWord ")
                                    withStyle(SpanStyle(color = iris.iris, fontWeight = FontWeight.Bold)) {
                                        append(fmtCredit(inProgRaw))
                                    }
                                }
                                append(" / ")
                                withStyle(SpanStyle(color = iris.ink, fontWeight = FontWeight.Bold)) {
                                    append("${fmtCredit(requiredTotal)} 学分")
                                }
                                append("（${doneBuckets.size}/${audit.buckets.size} 类达标）")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = iris.slate,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        StatusBadgePill(totalStatusText, totalStatusColor)
                    }

                    if (expanded) {
                        val rows = audit.buckets.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rows.forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { b ->
                                        val accent = bucketAccent(b)
                                        val eRatio = (b.earnedCredits / b.requiredCredits).toFloat().coerceIn(0f, 1f)
                                        val iRatio = (b.inProgressCredits / b.requiredCredits)
                                            .toFloat()
                                            .coerceIn(0f, (1f - eRatio).coerceAtLeast(0f))
                                        val earnedBarColor = if (b.status == BucketProgressStatus.DONE) doneColor else partialColor
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = b.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = iris.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).padding(end = 4.dp),
                                                )
                                                Text(
                                                    text = bucketCompactValue(b),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    fontWeight = FontWeight.Bold,
                                                    color = accent,
                                                    maxLines = 1,
                                                )
                                            }
                                            DualSegmentBar(
                                                earnedRatio = eRatio,
                                                inProgRatio = iRatio,
                                                earnedColor = earnedBarColor,
                                                inProgColor = iris.iris,
                                                trackColor = iris.chip,
                                                height = 5.dp,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SyncHintBox(
                            text = if (audit.hasGradeHistory) {
                                "直读教务「课程类别」精准归类 · 仅本机内存计算，退出登录即清空"
                            } else {
                                "尚未同步历年成绩，当前仅统计本学期课程。"
                            },
                            syncing = syncingGrades,
                            onSyncGrades = if (!audit.hasGradeHistory) onSyncGrades else null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadgePill(text: String, accent: Color) {
    Surface(
        shape = CircleShape,
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun DualSegmentBar(
    earnedRatio: Float,
    inProgRatio: Float,
    earnedColor: Color,
    inProgColor: Color,
    trackColor: Color,
    height: androidx.compose.ui.unit.Dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor),
    ) {
        if (earnedRatio > 0.001f) {
            Box(
                Modifier
                    .weight(earnedRatio)
                    .fillMaxHeight()
                    .background(earnedColor),
            )
        }
        if (inProgRatio > 0.001f) {
            Box(
                Modifier
                    .weight(inProgRatio)
                    .fillMaxHeight()
                    .background(inProgColor),
            )
        }
        val rest = (1f - earnedRatio - inProgRatio).coerceAtLeast(0f)
        if (rest > 0.001f) {
            Box(Modifier.weight(rest).fillMaxHeight())
        }
    }
}

@Composable
private fun CourseTagChip(text: String, enrolled: Boolean) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (enrolled) iris.irisTint else iris.chip,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Medium,
            color = if (enrolled) iris.iris else iris.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SyncHintBox(
    text: String,
    syncing: Boolean,
    onSyncGrades: (() -> Unit)?,
) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = iris.ground,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                color = iris.grey,
                modifier = Modifier.weight(1f),
            )
            if (onSyncGrades != null) {
                Text(
                    text = if (syncing) "同步中…" else "同步成绩",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = iris.iris,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !syncing) { onSyncGrades() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private fun fmtCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)
