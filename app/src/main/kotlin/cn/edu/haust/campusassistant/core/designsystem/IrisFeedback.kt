package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun GraphicsLayerScope.pressScale(fraction: Float, amount: Float = 0.032f) {
    val scale = 1f - amount * fraction.coerceIn(0f, 1f)
    scaleX = scale
    scaleY = scale
}

/** Only a committed click produces feedback. List scroll cancellation releases the spring. */
@Composable
internal fun Modifier.irisPress(onClick: (() -> Unit)?, enabled: Boolean = true): Modifier {
    if (onClick == null) return this
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fraction = animateFloatAsState(
        if (pressed && enabled) 1f else 0f,
        animationSpec = if (pressed) SleepDownMotionSpecs.press else SleepDownMotionSpecs.release,
        label = "Card press",
    )
    val haptic = LocalHapticFeedback.current
    return clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }.graphicsLayer { pressScale(fraction.value, 0.018f) }
}

@Composable
internal fun IrisIconAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.defaultMinSize(44.dp, 44.dp).irisPress(onClick, enabled),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** The touch target stays 52 × 48 even when the track is compressed. */
@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = IrisKeepsake.palette
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val motion = animateFloatAsState(if (checked) 1f else 0f, SleepDownMotionSpecs.morphSpring, label = "Switch")
    val press = animateFloatAsState(if (pressed) 1f else 0f, SleepDownMotionSpecs.press, label = "Thumb")
    Box(
        modifier.defaultMinSize(52.dp, 48.dp).toggleable(
            value = checked, role = Role.Switch, enabled = enabled, interactionSource = source, indication = null,
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(it)
        },
        contentAlignment = Alignment.Center,
    ) {
        val off = if (LocalIsDarkTheme.current) Color(0xFF656571) else Color(0xFF868893)
        Canvas(Modifier.size(48.dp, 29.dp).graphicsLayer { alpha = if (enabled) 1f else 0.48f }) {
            val progress = motion.value.coerceIn(0f, 1f)
            val knob = size.height / 2f - 2.5.dp.toPx()
            val x = size.height / 2f + (size.width - size.height) *
                if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - progress else progress
            drawRoundRect(lerp(off, palette.iris, progress), cornerRadius = CornerRadius(size.height / 2f))
            drawCircle(lerp(Color.White, palette.iris.readableInk(), progress), knob * (1f - 0.06f * press.value), Offset(x, center.y))
        }
    }
}
