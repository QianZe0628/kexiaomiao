package cn.edu.haust.campusassistant.feature.academics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.IrisPanelTransition
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.data.CampusZone
import java.time.Instant

internal enum class ExamPhase { LIVE, SOON, LATER, UNKNOWN, FINISHED }

internal data class ExamRow(
    val occurrence: ExamOccurrence,
    val phase: ExamPhase,
    val countdown: String,
    val rowKey: String,
)

internal data class ExamBoard(
    val visible: List<ExamRow>,
    val dismissed: List<ExamOccurrence>,
    val finishedCount: Int,
)

internal fun buildExamBoard(exams: List<ExamOccurrence>, dismissed: Set<String>, now: Long): ExamBoard {
    val today = Instant.ofEpochMilli(now).atZone(CampusZone).toLocalDate()
    val visible = mutableListOf<ExamRow>()
    val removed = mutableListOf<ExamOccurrence>()
    val occurrences = mutableMapOf<String, Int>()
    var finished = 0
    for (item in exams) {
        val phase = when {
            ExamDismissStore.isExamFinished(item, now) -> ExamPhase.FINISHED
            item.date == null -> ExamPhase.UNKNOWN
            item.start != null && item.start <= now -> ExamPhase.LIVE
            item.date == today || (item.start != null && item.start - now <= 86_400_000L) -> ExamPhase.SOON
            else -> ExamPhase.LATER
        }
        if (phase == ExamPhase.FINISHED) {
            if (item.dismissId in dismissed) {
                removed.add(item)
                continue
            }
            finished++
        }
        val id = "exam:${item.dismissId}:${item.exam.id}"
        val index = occurrences.getOrDefault(id, 0)
        occurrences[id] = index + 1
        visible.add(ExamRow(item, phase, item.countdown(now), "$id:$index"))
    }
    return ExamBoard(visible.sortedBy { it.phase.ordinal }, removed, finished)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExamCardRow(
    row: ExamRow,
    modifier: Modifier,
    onDismiss: () -> Unit,
    onLocate: (() -> Unit)?,
) {
    val iris = IrisKeepsake.palette
    val exam = row.occurrence.exam
    val finished = row.phase == ExamPhase.FINISHED
    val urgent = row.phase == ExamPhase.LIVE || row.phase == ExamPhase.SOON
    val accent = when (row.phase) {
        ExamPhase.LIVE, ExamPhase.SOON -> iris.hueRose
        ExamPhase.LATER -> iris.iris
        else -> iris.grey
    }
    IrisCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (urgent) {
                Text(row.countdown, style = MaterialTheme.typography.headlineSmall, color = accent)
                Text(exam.courseName, style = MaterialTheme.typography.titleMedium, color = iris.ink)
            } else {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(exam.courseName, style = MaterialTheme.typography.titleMedium,
                        color = if (finished) iris.body else iris.ink)
                    Text(row.countdown, Modifier.background(iris.chip, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
                }
            }
            val date = listOf(exam.dateText, exam.timeText).filter(String::isNotBlank).distinct().joinToString("  ")
            if (date.isNotBlank()) Text(date, style = MaterialTheme.typography.bodyMedium, color = iris.body)
            if (exam.room.isNotBlank() || exam.seatNumber.isNotBlank()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (exam.room.isNotBlank()) Text(exam.room, style = MaterialTheme.typography.titleSmall, color = iris.ink)
                    if (exam.seatNumber.isNotBlank()) {
                        Text("座位 ${exam.seatNumber}", style = MaterialTheme.typography.titleSmall, color = iris.body)
                    }
                }
            }
            if (exam.status.isNotBlank()) Text(exam.status, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            if (finished || onLocate != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onLocate != null) {
                        LiquidChip("定位考场", urgent, onLocate, leadingIcon = Icons.Outlined.LocationOn)
                    }
                    if (finished) LiquidChip("移除已考完", false, onDismiss)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DismissedExamsCard(
    dismissed: List<ExamOccurrence>,
    expanded: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
    onRestore: (String) -> Unit,
    onRestoreAll: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    IrisCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已移除 ${dismissed.size} 场考试", style = MaterialTheme.typography.titleSmall, color = iris.body)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidChip(if (expanded) "收起" else "展开", false, onToggle)
                LiquidChip("全部恢复", false, onRestoreAll)
            }
            IrisPanelTransition(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    dismissed.forEach { occ ->
                        HorizontalDivider(thickness = 0.5.dp, color = iris.hairline)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(occ.exam.courseName, style = MaterialTheme.typography.titleSmall, color = iris.body)
                                Text(occ.context, style = MaterialTheme.typography.labelSmall, color = iris.grey)
                            }
                            LiquidChip("恢复", false, { onRestore(occ.dismissId) })
                        }
                    }
                }
            }
        }
    }
}
