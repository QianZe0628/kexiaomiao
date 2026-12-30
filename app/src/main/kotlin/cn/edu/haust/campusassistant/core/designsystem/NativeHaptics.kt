package cn.edu.haust.campusassistant.core.designsystem

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * 语义化触觉反馈类型，统一映射到 Android 线性马达原语 (`VibrationEffect.Composition`)
 * 并在 API 26–29 或不支持对应原语的硬件上平滑降级。
 */
enum class HapticKind {
    TICK,
    CLICK,
    CONFIRM,
    HEAVY,
    REJECT,
}

data class PrimitiveStep(
    val primitiveId: Int,
    val scale: Float,
    val delayMs: Int = 0,
)

sealed interface HapticPlan {
    data object None : HapticPlan
    data class Composition(val steps: List<PrimitiveStep>) : HapticPlan
    data class OneShot(val durationMs: Long, val amplitude: Int) : HapticPlan
    data class Waveform(val timings: LongArray, val amplitudes: IntArray) : HapticPlan {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Waveform) return false
            return timings.contentEquals(other.timings) && amplitudes.contentEquals(other.amplitudes)
        }

        override fun hashCode(): Int = 31 * timings.contentHashCode() + amplitudes.contentHashCode()
    }
}

internal fun resolveHapticPlan(
    kind: HapticKind,
    sdkInt: Int,
    hasVibrator: Boolean,
    supportedPrimitives: Set<Int>,
): HapticPlan {
    if (!hasVibrator) return HapticPlan.None

    if (sdkInt >= Build.VERSION_CODES.R) {
        val tick = VibrationEffect.Composition.PRIMITIVE_TICK
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        val lowTick = VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        val thud = VibrationEffect.Composition.PRIMITIVE_THUD
        val quickFall = VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
        val hasApi31 = sdkInt >= Build.VERSION_CODES.S

        return when (kind) {
            HapticKind.TICK -> when {
                hasApi31 && lowTick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(lowTick, 0.55f)))
                tick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(tick, 0.55f)))
                else -> HapticPlan.OneShot(durationMs = 8L, amplitude = 70)
            }

            HapticKind.CLICK -> when {
                click in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(click, 0.72f)))
                tick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(tick, 0.85f)))
                else -> HapticPlan.OneShot(durationMs = 12L, amplitude = 120)
            }

            HapticKind.CONFIRM -> when {
                tick in supportedPrimitives && click in supportedPrimitives ->
                    HapticPlan.Composition(
                        listOf(
                            PrimitiveStep(tick, 0.55f, 0),
                            PrimitiveStep(click, 0.85f, 36),
                        ),
                    )
                click in supportedPrimitives ->
                    HapticPlan.Composition(
                        listOf(
                            PrimitiveStep(click, 0.6f, 0),
                            PrimitiveStep(click, 0.9f, 40),
                        ),
                    )
                else -> HapticPlan.Waveform(
                    timings = longArrayOf(0L, 10L, 32L, 16L),
                    amplitudes = intArrayOf(0, 100, 0, 180),
                )
            }

            HapticKind.HEAVY -> when {
                hasApi31 && thud in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(thud, 0.85f)))
                click in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(click, 1.0f)))
                else -> HapticPlan.OneShot(durationMs = 24L, amplitude = 190)
            }

            HapticKind.REJECT -> when {
                hasApi31 && quickFall in supportedPrimitives && tick in supportedPrimitives ->
                    HapticPlan.Composition(
                        listOf(
                            PrimitiveStep(quickFall, 0.8f, 0),
                            PrimitiveStep(tick, 0.6f, 45),
                        ),
                    )
                tick in supportedPrimitives ->
                    HapticPlan.Composition(
                        listOf(
                            PrimitiveStep(tick, 0.7f, 0),
                            PrimitiveStep(tick, 0.7f, 32),
                            PrimitiveStep(tick, 0.55f, 32),
                        ),
                    )
                else -> HapticPlan.Waveform(
                    timings = longArrayOf(0L, 14L, 30L, 14L, 30L, 12L),
                    amplitudes = intArrayOf(0, 160, 0, 160, 0, 110),
                )
            }
        }
    }

    return when (kind) {
        HapticKind.TICK -> HapticPlan.OneShot(durationMs = 8L, amplitude = 70)
        HapticKind.CLICK -> HapticPlan.OneShot(durationMs = 12L, amplitude = 120)
        HapticKind.CONFIRM -> HapticPlan.Waveform(
            timings = longArrayOf(0L, 10L, 32L, 16L),
            amplitudes = intArrayOf(0, 100, 0, 180),
        )
        HapticKind.HEAVY -> HapticPlan.OneShot(durationMs = 24L, amplitude = 190)
        HapticKind.REJECT -> HapticPlan.Waveform(
            timings = longArrayOf(0L, 14L, 30L, 14L, 30L, 12L),
            amplitudes = intArrayOf(0, 160, 0, 160, 0, 110),
        )
    }
}

class NativeHaptics internal constructor(
    context: Context,
    private val viewProvider: () -> View? = { null },
    private val vibratorOverride: Vibrator? = null,
    private val hasOverride: Boolean = false,
) {
    private val appContext = context.applicationContext

    private val vibrator: Vibrator? by lazy {
        if (hasOverride) return@lazy vibratorOverride
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private val supportedPrimitives: Set<Int> by lazy {
        val vib = vibrator ?: return@lazy emptySet()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@lazy emptySet()
        val candidates = buildList {
            add(VibrationEffect.Composition.PRIMITIVE_TICK)
            add(VibrationEffect.Composition.PRIMITIVE_CLICK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                add(VibrationEffect.Composition.PRIMITIVE_THUD)
                add(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)
            }
        }
        buildSet {
            for (primitive in candidates) {
                val ok = runCatching { vib.areAllPrimitivesSupported(primitive) }.getOrDefault(false)
                if (ok) add(primitive)
            }
        }
    }

    fun perform(kind: HapticKind) {
        val hostView = viewProvider()
        if (hostView != null) {
            if (!hostView.isHapticFeedbackEnabled) return
            val feedbackConstant = when (kind) {
                HapticKind.TICK -> HapticFeedbackConstants.TEXT_HANDLE_MOVE
                HapticKind.CLICK -> HapticFeedbackConstants.CLOCK_TICK
                HapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
                HapticKind.HEAVY -> HapticFeedbackConstants.LONG_PRESS
                HapticKind.REJECT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
            }
            val handled = runCatching { hostView.performHapticFeedback(feedbackConstant) }.getOrDefault(false)
            if (handled) return
        }

        val vib = vibrator
        val hasVib = runCatching { vib?.hasVibrator() == true }.getOrDefault(false)
        val plan = resolveHapticPlan(
            kind = kind,
            sdkInt = Build.VERSION.SDK_INT,
            hasVibrator = hasVib,
            supportedPrimitives = supportedPrimitives,
        )

        val dispatched = runCatching {
            if (vib == null) return@runCatching false
            val effect = when (plan) {
                HapticPlan.None -> return@runCatching false
                is HapticPlan.Composition -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val comp = VibrationEffect.startComposition()
                        plan.steps.forEach { step ->
                            comp.addPrimitive(step.primitiveId, step.scale.coerceIn(0f, 1f), step.delayMs.coerceAtLeast(0))
                        }
                        comp.compose()
                    } else {
                        VibrationEffect.createOneShot(12L, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                }
                is HapticPlan.OneShot -> {
                    val amp = if (runCatching { vib.hasAmplitudeControl() }.getOrDefault(false)) {
                        plan.amplitude.coerceIn(1, 255)
                    } else {
                        VibrationEffect.DEFAULT_AMPLITUDE
                    }
                    VibrationEffect.createOneShot(plan.durationMs.coerceAtLeast(1L), amp)
                }
                is HapticPlan.Waveform -> {
                    val amps = if (runCatching { vib.hasAmplitudeControl() }.getOrDefault(false)) {
                        plan.amplitudes
                    } else {
                        IntArray(plan.amplitudes.size) { idx -> if (plan.amplitudes[idx] > 0) VibrationEffect.DEFAULT_AMPLITUDE else 0 }
                    }
                    VibrationEffect.createWaveform(plan.timings, amps, -1)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(effect)
            }
            true
        }.getOrDefault(false)

        if (!dispatched && hostView != null) {
            runCatching {
                val fallback = when (kind) {
                    HapticKind.TICK -> HapticFeedbackConstants.CLOCK_TICK
                    HapticKind.CLICK -> HapticFeedbackConstants.VIRTUAL_KEY
                    HapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.CONFIRM
                    } else {
                        HapticFeedbackConstants.VIRTUAL_KEY
                    }
                    HapticKind.HEAVY -> HapticFeedbackConstants.LONG_PRESS
                    HapticKind.REJECT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.REJECT
                    } else {
                        HapticFeedbackConstants.VIRTUAL_KEY
                    }
                }
                hostView.performHapticFeedback(fallback)
            }
        }
    }

    companion object {
        fun from(context: Context, view: View? = null): NativeHaptics =
            NativeHaptics(context = context, viewProvider = { view })
    }
}

val LocalNativeHaptics = staticCompositionLocalOf<NativeHaptics?> { null }

@Composable
fun rememberNativeHaptics(): NativeHaptics {
    val provided = LocalNativeHaptics.current
    if (provided != null) return provided
    val context = LocalContext.current
    val view = LocalView.current
    return remember(context, view) { NativeHaptics.from(context, view) }
}
