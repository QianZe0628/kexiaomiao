package cn.edu.haust.campusassistant.feature.fitness

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiShape
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.fitness.FitnessRecord

@Composable
internal fun FitnessScoreCard(record: FitnessRecord) {
    val iris = IrisKeepsake.palette
    val levelColor = when (record.level) {
        "优秀", "良好" -> iris.hueTeal
        "不及格" -> iris.hueRose
        else -> iris.iris
    }
    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(record.year, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (record.level.isNotBlank()) {
                        Text(
                            record.level,
                            Modifier.clip(CircleShape).background(levelColor.copy(alpha = .14f)).padding(horizontal = 12.dp, vertical = 5.dp),
                            color = iris.ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                FitnessScoreRing(record.total.toDoubleOrNull(), levelColor, ink = iris.ink, label = record.total)
            }
            record.metrics.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { metric ->
                        Column(
                            Modifier.weight(1f).clip(CouiShape(12.dp, 2.5f)).background(iris.chipGround)
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(metric.name, color = iris.body, style = MaterialTheme.typography.labelMedium)
                            Text(metric.value.ifBlank { "—" }, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
                            val detail = listOfNotNull(metric.score.takeIf(String::isNotBlank)?.plus(" 分"), metric.level.takeIf(String::isNotBlank))
                            if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = iris.grey, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun FitnessScoreRing(
    score: Double?,
    accent: Color,
    ink: Color = accent,
    label: String = score?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "—",
) {
    Box(Modifier.size(82.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val line = 4.dp.toPx()
            val bounds = Size(size.width - line, size.height - line)
            val inset = Offset(line / 2, line / 2)
            val stroke = Stroke(width = line, cap = StrokeCap.Round)
            drawArc(accent.copy(alpha = 0.24f), -90f, 360f, false, inset, bounds, style = stroke)
            val sweep = (score?.takeIf(Double::isFinite)?.coerceIn(0.0, 100.0) ?: 0.0).toFloat() * 3.6f
            if (sweep > 0) drawArc(accent, -90f, sweep, false, inset, bounds, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = ink, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold, maxLines = 1)
            if (label != "—") Text("分", color = ink, style = MaterialTheme.typography.labelSmall)
        }
    }
}
