package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The slot spring already tracks velocity. Do not launch a second spring per frame. */
@Stable
internal class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    initialValue: Float,
    private val lastIndex: Int,
    private val pressedScaleX: Float = 66f / 56f,
    private val pressedScaleY: Float = 71f / 55f,
) {
    private val valueRange = 0f..lastIndex.coerceAtLeast(1).toFloat()
    private val visibilityThreshold = 0.001f
    private val valueAnimationSpec = spring(1f, 1000f, visibilityThreshold)
    private val pressProgressAnimationSpec = spring(1f, 1000f, 0.001f)
    private val scaleXAnimationSpec = spring(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec = spring(0.7f, 250f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(1f, 0.001f)
    private val scaleYAnimation = Animatable(1f, 0.001f)

    private var releaseJob: Job? = null
    private var moveJob: Job? = null

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value.coerceIn(0f, 1f)
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = valueAnimation.velocity / valueRange.endInclusive

    fun press() {
        releaseJob?.cancel()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScaleX, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScaleY, scaleYAnimationSpec) }
        }
    }

    fun release() {
        releaseJob?.cancel()
        releaseJob = animationScope.launch {
            awaitFrame()
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(1f, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(1f, scaleYAnimationSpec) }
        }
    }

    fun updateValue(slot: Float) {
        moveJob?.cancel()
        moveJob = animationScope.launch { valueAnimation.animateTo(slot, valueAnimationSpec) }
    }

    fun settleToValue(slot: Float) = updateValue(slot.coerceIn(valueRange))

    fun animateToValue(slot: Float) {
        press()
        settleToValue(slot)
        release()
    }
}

internal fun applyDockOverscroll(raw: Float, lastIndex: Int): Float {
    val maxIndex = lastIndex.toFloat()
    val edge = raw.coerceIn(0f, maxIndex)
    val excess = raw - edge
    if (excess == 0f) return edge
    val limit = 0.11f
    val resistance = 0.20f
    return edge + excess * limit / (abs(excess) + limit / resistance)
}
