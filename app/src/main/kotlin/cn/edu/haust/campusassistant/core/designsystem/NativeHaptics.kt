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
    TOGGLE_ON,
    TOGGLE_OFF,
    GESTURE_THRESHOLD,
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

internal fun resolveViewHapticConstant(kind: HapticKind, sdkInt: Int): Int = when (kind) {
    HapticKind.TICK -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.SEGMENT_TICK
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    HapticKind.CLICK -> HapticFeedbackConstants.VIRTUAL_KEY
    HapticKind.CONFIRM -> if (sdkInt >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.VIRTUAL_KEY
    }
    HapticKind.HEAVY -> HapticFeedbackConstants.LONG_PRESS
    HapticKind.REJECT -> if (sdkInt >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.REJECT
    } else {
        HapticFeedbackConstants.LONG_PRESS
    }
    HapticKind.TOGGLE_ON -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.TOGGLE_ON
    } else {
        HapticFeedbackConstants.VIRTUAL_KEY
    }
    HapticKind.TOGGLE_OFF -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.TOGGLE_OFF
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    HapticKind.GESTURE_THRESHOLD -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
    } else {
        HapticFeedbackConstants.CLOCK_TICK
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

            HapticKind.TOGGLE_ON -> when {
                click in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(click, 0.65f)))
                tick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(tick, 0.75f)))
                else -> HapticPlan.OneShot(durationMs = 12L, amplitude = 130)
            }

            HapticKind.TOGGLE_OFF -> when {
                hasApi31 && lowTick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(lowTick, 0.60f)))
                tick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(tick, 0.45f)))
                else -> HapticPlan.OneShot(durationMs = 8L, amplitude = 85)
            }

            HapticKind.GESTURE_THRESHOLD -> when {
                tick in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(tick, 0.75f)))
                click in supportedPrimitives ->
                    HapticPlan.Composition(listOf(PrimitiveStep(click, 0.55f)))
                else -> HapticPlan.OneShot(durationMs = 10L, amplitude = 120)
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
        HapticKind.TOGGLE_ON -> HapticPlan.OneShot(durationMs = 12L, amplitude = 130)
        HapticKind.TOGGLE_OFF -> HapticPlan.OneShot(durationMs = 8L, amplitude = 85)
        HapticKind.GESTURE_THRESHOLD -> HapticPlan.OneShot(durationMs = 10L, amplitude = 120)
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
        if (hostView != null && !hostView.isHapticFeedbackEnabled) return

        // Android 14+ 语义化系统调校常用于开关与手势阈值，优先交给 View 原生触觉通道
        val prefersSystemSemantic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            (kind == HapticKind.TOGGLE_ON || kind == HapticKind.TOGGLE_OFF || kind == HapticKind.GESTURE_THRESHOLD)
        if (prefersSystemSemantic && hostView != null) {
            val handled = runCatching {
                hostView.performHapticFeedback(resolveViewHapticConstant(kind, Build.VERSION.SDK_INT))
            }.getOrDefault(false)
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

        // API 30+ 且硬件支持线性马达原语时，优先走 Composition 避免被 View.performHapticFeedback 提前截断
        val shouldPreferComposition = plan is HapticPlan.Composition && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val dispatched = if (shouldPreferComposition && vib != null) {
            dispatchVibrationPlan(vib, plan)
        } else {
            false
        }
        if (dispatched) return

        if (hostView != null) {
            val handled = runCatching {
                hostView.performHapticFeedback(resolveViewHapticConstant(kind, Build.VERSION.SDK_INT))
            }.getOrDefault(false)
            if (handled) return
        }

        if (vib != null && plan != HapticPlan.None) {
            dispatchVibrationPlan(vib, plan)
        }
    }

    private fun dispatchVibrationPlan(vib: Vibrator, plan: HapticPlan): Boolean = runCatching {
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
