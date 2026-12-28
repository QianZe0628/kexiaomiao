package cn.edu.haust.campusassistant.core.designsystem

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

internal val LocalAmbientHaze = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun rememberOpticalBackdrop() = if (
    LocalVisualEffectMode.current != VisualEffectMode.LOW_POWER &&
    LiquidOpticalTokens.supportsLiquidGlass() && LocalView.current.isHardwareAccelerated
) {
    rememberLayerBackdrop()
} else {
    null
}

/**
 * Iris Keepsake cool-pearl / deep-ink ground with subtle Iris & Teal corner halos,
 * recorded into a LayerBackdrop so floating Liquid Glass controls refract cleanly.
 */
@Composable
fun AmbientGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val effectMode = LocalVisualEffectMode.current
    val hardwareAccelerated = LocalView.current.isHardwareAccelerated
    val backdrop = rememberOpticalBackdrop()
    val haze = if (effectMode != VisualEffectMode.LOW_POWER && hardwareAccelerated &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdrop == null
    ) {
        remember { HazeState() }
    } else {
        null
    }
    val source = when {
        backdrop != null -> Modifier.layerBackdrop(backdrop)
        haze != null -> Modifier.hazeSource(haze)
        else -> Modifier
    }

    val dark = LocalIsDarkTheme.current
    val palette = IrisKeepsake.palette

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize().then(source).drawWithCache {
                val span = maxOf(size.width, size.height, 1f)
                val baseWash = Brush.verticalGradient(
                    0f to palette.groundTop,
                    1f to palette.ground,
                )
                // Ultra-subtle iOS 26 top ambient whisper in Light mode; pure OLED #000000 in Dark mode.
                val whisperAlpha = if (effectMode == VisualEffectMode.LOW_POWER) 0f else 0.035f
                val irisHalo = Brush.radialGradient(
                    colors = listOf(
                        palette.iris.copy(alpha = whisperAlpha),
                        palette.iris.copy(alpha = 0f),
                    ),
                    center = Offset(size.width * 0.18f, size.height * 0.04f),
                    radius = span * 0.48f,
                )
                onDrawBehind {
                    drawRect(baseWash)
                    if (!dark && whisperAlpha > 0f) {
                        drawRect(irisHalo)
                    }
                }
            },
        )
        CompositionLocalProvider(
            LocalLiquidBackdrop provides backdrop,
            LocalAmbientHaze provides haze,
            LocalContentColor provides palette.ink,
        ) {
            content()
        }
    }
}
