package cn.edu.haust.campusassistant.core.designsystem

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials

/**
 * 科小喵毛玻璃容器：
 * - Android 12+ 使用 Haze 硬件 RenderEffect 实时模糊；
 * - Android 8–11 与不支持硬件模糊的环境自动降级为高透半透明材质。
 */
@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun HazeGlassCard(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val supportsHardwareBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hazeState != null
    val fallbackContainer = if (isDark) {
        Color(0xCC171E2E)
    } else {
        Color(0xE6FFFFFF)
    }
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.White.copy(alpha = 0.72f)
    }

    val blurModifier = if (supportsHardwareBlur && hazeState != null) {
        Modifier
            .clip(shape)
            .hazeEffect(
                state = hazeState,
                style = HazeMaterials.ultraThin(),
            )
    } else {
        Modifier.clip(shape)
    }

    Surface(
        modifier = modifier.then(blurModifier),
        shape = shape,
        color = if (supportsHardwareBlur) fallbackContainer.copy(alpha = 0.56f) else fallbackContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Box(content = content)
    }
}
