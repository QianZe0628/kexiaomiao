package cn.edu.haust.campusassistant.feature.electives

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import com.itos.coui.shape.CouiShape
import java.util.Locale

// 纯 UI 内存数据模型；禁止写入 SharedPreferences / DataStore / Room / 文件
data class ElectiveTimetableUnitUi(
    val unit: Int,
    val label: String,
    val isNoonBreak: Boolean = false,
)

data class ElectiveTimetableCourseUi(
    val lessonId: String,
    val name: String,
    val credits: Double,
    val teachers: String = "",
    val campus: String = "",
    val category: String = "",
    val scheduleText: String = "",
    val isOnline: Boolean = false,
    val preElected: Boolean = false,
    val fromOtherRound: Boolean = false,
    val hasConflict: Boolean = false,
    val fillsMissingBucket: Boolean = false,
    val seatText: String = "",
)

sealed interface ElectiveTimetableCellUi {
    data object Empty : ElectiveTimetableCellUi
    data object Spanned : ElectiveTimetableCellUi

    data class Block(
        val weekday: Int,
        val startUnit: Int,
        val endUnit: Int,
        val rowSpan: Int,
        val scheduled: List<ElectiveTimetableCourseUi> = emptyList(),
        val candidates: List<ElectiveTimetableCourseUi> = emptyList(),
    ) : ElectiveTimetableCellUi {
        val isScheduled: Boolean get() = scheduled.isNotEmpty()
        val isPreElected: Boolean get() = scheduled.isNotEmpty() && scheduled.all { it.preElected }
    }
}

data class ElectiveTimetableGridUi(
    val units: List<ElectiveTimetableUnitUi>,
    val cells: Map<String, ElectiveTimetableCellUi>,
    val unscheduledScheduled: List<ElectiveTimetableCourseUi> = emptyList(),
    val unscheduledCandidateCount: Int = 0,
    val termCredits: Double = 0.0,
    val termCreditLimit: Double? = null,
)

fun buildElectiveTimetableUnits(includeNoon: Boolean = true): List<ElectiveTimetableUnitUi> = buildList {
    for (u in 1..4) add(ElectiveTimetableUnitUi(u, "$u"))
    if (includeNoon) {
        add(ElectiveTimetableUnitUi(101, "午1", isNoonBreak = true))
        add(ElectiveTimetableUnitUi(102, "午2", isNoonBreak = true))
    }
    for (u in 5..12) add(ElectiveTimetableUnitUi(u, "$u"))
}

private val WEEKDAY_SHORT = listOf("一", "二", "三", "四", "五", "六", "日")
private val UNIT_ROW_HEIGHT: Dp = 44.dp
private val NOON_ROW_HEIGHT: Dp = 26.dp

private fun fmtTtCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.ROOT, "%.1f", value)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ElectiveTimetableSection(
    grid: ElectiveTimetableGridUi,
    operatingLessonId: String? = null,
    modifier: Modifier = Modifier,
    onElectCourse: ((ElectiveTimetableCourseUi) -> Unit)? = null,
    onDropCourse: ((ElectiveTimetableCourseUi) -> Unit)? = null,
    onViewOnlineCandidates: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val electedBg = if (isDark) Color(0xFF1E3A5F) else Color(0xFFE0F2FE)
    val electedFg = if (isDark) Color(0xFF7DD3FC) else Color(0xFF0369A1)
    val electedBorder = if (isDark) Color(0xFF3B82F6).copy(alpha = 0.55f) else Color(0xFF4C9BE8)
    val preBg = if (isDark) Color(0xFF423A16) else Color(0xFFFEF3C7)
    val preFg = if (isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
    val preBorder = if (isDark) Color(0xFFE0B200).copy(alpha = 0.65f) else Color(0xFFE0B200)
    val candBg = iris.irisTint
    val candFg = iris.iris
    val candBorder = iris.iris.copy(alpha = 0.45f)

    var selectedSlot by remember { mutableStateOf<ElectiveTimetableCellUi.Block?>(null) }
    var slotLimit by remember { mutableIntStateOf(30) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部学分上限 + 图例
        IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(16.dp, 2.5f)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = if (grid.termCreditLimit != null) {
                        "本学期学分上限：${fmtTtCredit(grid.termCreditLimit)}（已选 ${fmtTtCredit(grid.termCredits)}）"
                    } else {
                        "本学期已选：${fmtTtCredit(grid.termCredits)} 学分"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot("已选课程", electedBg, electedBorder)
                    LegendDot("预选课程", preBg, preBorder)
                    LegendDot("数字 = 该节可选课数", candBg, candBorder)
                }
            }
        }

        // 7天 × (12节 + 可选午1/午2) 合并格子课表
        IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // 表头
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "节",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            fontWeight = FontWeight.Bold,
                            color = iris.grey,
                        )
                    }
                    WEEKDAY_SHORT.forEach { d ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = "周$d",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                        }
                    }
                }

                // 左侧节次列 + 7 天独立列（支持 rowSpan 合并块且避免嵌套滚动）
                val rowHeights = grid.units.map { if (it.isNoonBreak) NOON_ROW_HEIGHT else UNIT_ROW_HEIGHT }
                val gap = 2.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 节次标尺列
                    Column(
                        modifier = Modifier.width(28.dp),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        grid.units.forEachIndexed { idx, u ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeights[idx])
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (u.isNoonBreak) iris.chip.copy(alpha = 0.5f) else iris.ground),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = u.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = if (u.isNoonBreak) 9.sp else 10.5.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = iris.grey,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // 周一 ~ 周日 7 列
                    for (weekday in 1..7) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            var rowIndex = 0
                            while (rowIndex < grid.units.size) {
                                val u = grid.units[rowIndex]
                                val cell = grid.cells["$weekday-${u.unit}"] ?: ElectiveTimetableCellUi.Empty
                                if (cell is ElectiveTimetableCellUi.Spanned) {
                                    rowIndex++
                                    continue
                                }
                                if (cell is ElectiveTimetableCellUi.Block) {
                                    val span = cell.rowSpan.coerceIn(1, grid.units.size - rowIndex)
                                    var totalHeight = 0.dp
                                    for (offset in 0 until span) {
                                        totalHeight += rowHeights[rowIndex + offset]
                                        if (offset > 0) totalHeight += gap
                                    }
                                    TimetableBlockTile(
                                        cell = cell,
                                        height = totalHeight,
                                        electedBg = electedBg,
                                        electedFg = electedFg,
                                        electedBorder = electedBorder,
                                        preBg = preBg,
                                        preFg = preFg,
                                        preBorder = preBorder,
                                        candBg = candBg,
                                        candFg = candFg,
                                        candBorder = candBorder,
                                        onClick = {
                                            slotLimit = 30
                                            selectedSlot = cell
                                        },
                                    )
                                    rowIndex += span
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(rowHeights[rowIndex])
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (u.isNoonBreak) iris.chip.copy(alpha = 0.28f)
                                                else iris.ground.copy(alpha = 0.65f),
                                            ),
                                    )
                                    rowIndex++
                                }
                            }
                        }
                    }
                }
            }
        }

        // 线上 / 无固定时间已选课程条
        if (grid.unscheduledScheduled.isNotEmpty()) {
            IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(16.dp, 2.5f)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "线上 / 无固定时间已选（${grid.unscheduledScheduled.size} 门）",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        grid.unscheduledScheduled.forEach { c ->
                            val bg = if (c.preElected) preBg else electedBg
                            val fg = if (c.preElected) preFg else electedFg
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bg)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${c.name} (${fmtTtCredit(c.credits)}分)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (grid.unscheduledCandidateCount > 0 && onViewOnlineCandidates != null) {
            LiquidButton(
                text = "还有 ${grid.unscheduledCandidateCount} 门线上 / 无固定时间可选课，去查看 →",
                onClick = onViewOnlineCandidates,
                primary = false,
                height = 40.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    selectedSlot?.let { slot ->
        TimetableSlotDialog(
            slot = slot,
            operatingLessonId = operatingLessonId,
            limit = slotLimit,
            onLoadMore = { slotLimit += 40 },
            onElect = { course ->
                onElectCourse?.invoke(course)
            },
            onDrop = { course ->
                onDropCourse?.invoke(course)
            },
            onDismiss = { selectedSlot = null },
        )
    }
}

@Composable
private fun LegendDot(label: String, bg: Color, borderColor: Color) {
    val iris = IrisKeepsake.palette
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(12.dp),
            shape = RoundedCornerShape(4.dp),
            color = bg,
            border = BorderStroke(1.dp, borderColor),
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = iris.slate,
        )
    }
}

@Composable
private fun TimetableBlockTile(
    cell: ElectiveTimetableCellUi.Block,
    height: Dp,
    electedBg: Color,
    electedFg: Color,
    electedBorder: Color,
    preBg: Color,
    preFg: Color,
    preBorder: Color,
    candBg: Color,
    candFg: Color,
    candBorder: Color,
    onClick: () -> Unit,
) {
    val bg = when {
        cell.isPreElected -> preBg
        cell.isScheduled -> electedBg
        else -> candBg
    }
    val fg = when {
        cell.isPreElected -> preFg
        cell.isScheduled -> electedFg
        else -> candFg
    }
    val border = when {
        cell.isPreElected -> preBorder
        cell.isScheduled -> electedBorder
        else -> candBorder
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(7.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(7.dp),
        color = bg,
        border = BorderStroke(0.8.dp, border),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (cell.isScheduled) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    cell.scheduled.take(2).forEach { c ->
                        Text(
                            text = c.name,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                lineHeight = 11.sp,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                            maxLines = if (cell.scheduled.size > 1) 2 else 4,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (cell.scheduled.size > 2) {
                        Text(
                            text = "+${cell.scheduled.size - 2}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = fg.copy(alpha = 0.85f),
                        )
                    }
                }
            } else {
                Text(
                    text = "${cell.candidates.size}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = fg,
                )
            }
        }
    }
}

@Composable
private fun TimetableSlotDialog(
    slot: ElectiveTimetableCellUi.Block,
    operatingLessonId: String?,
    limit: Int,
    onLoadMore: () -> Unit,
    onElect: (ElectiveTimetableCourseUi) -> Unit,
    onDrop: (ElectiveTimetableCourseUi) -> Unit,
    onDismiss: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val unitRange = if (slot.startUnit == slot.endUnit) "${slot.startUnit}" else "${slot.startUnit}-${slot.endUnit}"
    val title = "周${WEEKDAY_SHORT.getOrElse(slot.weekday - 1) { "?" }} 第${unitRange}节"
    val sortedCandidates = remember(slot.candidates) {
        slot.candidates.sortedWith(
            compareByDescending<ElectiveTimetableCourseUi> { it.fillsMissingBucket }
                .thenByDescending { it.credits }
                .thenByDescending { it.isOnline }
                .thenBy { it.hasConflict },
        )
    }
    val visibleCandidates = sortedCandidates.take(limit)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(max = 620.dp),
            shape = CouiShape(24.dp, 2.5f),
            color = iris.card,
            border = BorderStroke(0.75.dp, iris.hairline),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = iris.grey)
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (slot.scheduled.isNotEmpty()) {
                        item(key = "slot_sched_head") {
                            Text(
                                text = "已安排课程（${slot.scheduled.size} 门）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                        }
                        items(slot.scheduled, key = { "sched_${it.lessonId}" }) { course ->
                            SlotCourseCard(
                                course = course,
                                actionLabel = if (!course.fromOtherRound && onDrop != null) "退选" else null,
                                isDrop = true,
                                busy = operatingLessonId == course.lessonId,
                                onAction = { onDrop(course) },
                            )
                        }
                    }

                    if (sortedCandidates.isNotEmpty()) {
                        item(key = "slot_cand_head") {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "本节可选课程（${sortedCandidates.size} 门）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                        }
                        items(visibleCandidates, key = { "cand_${it.lessonId}" }) { course ->
                            SlotCourseCard(
                                course = course,
                                actionLabel = "选课",
                                isDrop = false,
                                busy = operatingLessonId == course.lessonId,
                                onAction = { onElect(course) },
                            )
                        }
                        if (sortedCandidates.size > limit) {
                            item(key = "slot_more") {
                                LiquidButton(
                                    text = "展开更多（已显示 $limit / ${sortedCandidates.size} 门）",
                                    onClick = onLoadMore,
                                    primary = false,
                                    height = 38.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotCourseCard(
    course: ElectiveTimetableCourseUi,
    actionLabel: String?,
    isDrop: Boolean,
    busy: Boolean,
    onAction: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val dropColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val onlineColor = if (isDark) Color(0xFF34D399) else Color(0xFF16A34A)
    val preColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = iris.ground,
        border = BorderStroke(0.75.dp, iris.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${course.name} · ${fmtTtCredit(course.credits)}学分",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isDrop) {
                        SlotTag(
                            text = if (course.preElected) "预选课程" else "已选课程",
                            color = if (course.preElected) preColor else onlineColor,
                        )
                        if (course.fromOtherRound) SlotTag("其他轮次", iris.grey)
                    } else {
                        if (course.fillsMissingBucket) SlotTag("补缺口", iris.iris)
                        if (course.isOnline) SlotTag("线上", onlineColor)
                        if (course.hasConflict) SlotTag("时间冲突", dropColor)
                        if (course.seatText.isNotBlank()) SlotTag(course.seatText, iris.slate)
                    }
                    if (course.category.isNotBlank()) SlotTag(course.category, iris.grey)
                }
                val meta = listOf(course.teachers.ifBlank { "教师待定" }, course.campus, course.scheduleText)
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = iris.grey,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (actionLabel != null) {
                Surface(
                    shape = CircleShape,
                    color = if (isDrop) dropColor.copy(alpha = 0.14f) else iris.iris,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !busy) { onAction() },
                ) {
                    Text(
                        text = if (busy) "处理中…" else actionLabel,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = if (isDrop) dropColor else Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotTag(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}
