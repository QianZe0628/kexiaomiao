package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun PublicElectiveCard(
    audit: PublicElectiveAudit,
    modifier: Modifier = Modifier,
    onOpenElectives: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    var expanded by rememberSaveable { mutableStateOf(false) }
    val ratio = (audit.projectedCappedTotal / audit.requiredTotal.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)

    IrisCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "公选课毕业核查（12 学分 · 5 桶）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    Text(
                        text = if (audit.remainingTotal <= 1e-6) {
                            "5 个公选类别已全部达标（已修 ${fmtCredit(audit.earnedCappedTotal)} / 预计 ${fmtCredit(audit.projectedCappedTotal)}）"
                        } else {
                            "已修 ${fmtCredit(audit.earnedCappedTotal)} · 预计 ${fmtCredit(audit.projectedCappedTotal)} / ${fmtCredit(audit.requiredTotal)} 学分 · 仍缺 ${fmtCredit(audit.remainingTotal)} 学分"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.grey,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起公选核查" else "展开公选核查",
                    tint = iris.grey,
                )
            }

            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = if (audit.remainingTotal <= 1e-6) iris.hueTeal else iris.iris,
                trackColor = iris.chip,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                audit.buckets.forEach { b ->
                    val accent = when (b.status) {
                        BucketProgressStatus.DONE -> iris.hueTeal
                        BucketProgressStatus.IN_PROGRESS -> iris.iris
                        BucketProgressStatus.MISSING -> iris.hueApricot
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = CouiShape(12.dp, 2.5f),
                        color = accent.copy(alpha = 0.10f),
                        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.25f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = b.bucket.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${fmtCredit(b.projectedCredits)}/${fmtCredit(b.bucket.requiredCredits)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    audit.buckets.forEach { b ->
                        val (icon, tint, statusText) = when (b.status) {
                            BucketProgressStatus.DONE -> Triple(Icons.Rounded.CheckCircle, iris.hueTeal, "已达标")
                            BucketProgressStatus.IN_PROGRESS -> Triple(Icons.Rounded.Schedule, iris.iris, "在修达标")
                            BucketProgressStatus.MISSING -> Triple(Icons.Rounded.WarningAmber, iris.hueApricot, "缺 ${fmtCredit(b.remainingCredits)} 学分")
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = iris.ground,
                            border = BorderStroke(0.75.dp, iris.hairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
                                        Text(b.bucket.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = iris.ink)
                                    }
                                    Text(statusText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = tint)
                                }
                                val allRefs = b.passedCourses + b.enrolledCourses
                                if (allRefs.isEmpty()) {
                                    Text("暂无已修或在修课程", style = MaterialTheme.typography.labelSmall, color = iris.grey)
                                } else {
                                    allRefs.forEach { ref ->
                                        Text(
                                            text = "• ${ref.name}（${fmtCredit(ref.credits)} 学分${if (ref.inProgress) " · 在修" else ""}）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = iris.body,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (onOpenElectives != null) {
                LiquidButton(
                    text = if (audit.remainingTotal > 1e-6) "前往教务选课中心补选公选课" else "打开教务直连选课中心",
                    onClick = onOpenElectives,
                    primary = false,
                    height = 38.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun fmtCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)
