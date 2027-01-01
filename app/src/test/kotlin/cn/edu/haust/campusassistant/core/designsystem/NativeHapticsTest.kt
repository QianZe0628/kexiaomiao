package cn.edu.haust.campusassistant.core.designsystem

import android.os.VibrationEffect
import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHapticsTest {
    @Test
    fun returnsNoneWhenDeviceHasNoVibrator() {
        HapticKind.entries.forEach { kind ->
            val plan = resolveHapticPlan(
                kind = kind,
                sdkInt = 36,
                hasVibrator = false,
                supportedPrimitives = setOf(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                    VibrationEffect.Composition.PRIMITIVE_THUD,
                    VibrationEffect.Composition.PRIMITIVE_QUICK_FALL,
                ),
            )
            assertEquals(HapticPlan.None, plan)
        }
    }

    @Test
    fun usesNativePrimitivesOnApi36WhenFullySupported() {
        val all = setOf(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_CLICK,
            VibrationEffect.Composition.PRIMITIVE_THUD,
            VibrationEffect.Composition.PRIMITIVE_QUICK_FALL,
        )

        val tick = resolveHapticPlan(HapticKind.TICK, 36, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_LOW_TICK), tick.steps.map { it.primitiveId })

        val click = resolveHapticPlan(HapticKind.CLICK, 36, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_CLICK), click.steps.map { it.primitiveId })

        val confirm = resolveHapticPlan(HapticKind.CONFIRM, 36, true, all) as HapticPlan.Composition
        assertEquals(
            listOf(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
            ),
            confirm.steps.map { it.primitiveId },
        )

        val heavy = resolveHapticPlan(HapticKind.HEAVY, 36, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_THUD), heavy.steps.map { it.primitiveId })

        val reject = resolveHapticPlan(HapticKind.REJECT, 36, true, all) as HapticPlan.Composition
        assertEquals(
            listOf(
                VibrationEffect.Composition.PRIMITIVE_QUICK_FALL,
                VibrationEffect.Composition.PRIMITIVE_TICK,
            ),
            reject.steps.map { it.primitiveId },
        )
    }

    @Test
    fun fallsBackToTickAndClickPrimitivesOnApi30() {
        val api30 = setOf(
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_CLICK,
        )

        val tick = resolveHapticPlan(HapticKind.TICK, 30, true, api30) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_TICK), tick.steps.map { it.primitiveId })

        val heavy = resolveHapticPlan(HapticKind.HEAVY, 30, true, api30) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_CLICK), heavy.steps.map { it.primitiveId })

        val reject = resolveHapticPlan(HapticKind.REJECT, 30, true, api30) as HapticPlan.Composition
        assertEquals(3, reject.steps.size)
        assertTrue(reject.steps.all { it.primitiveId == VibrationEffect.Composition.PRIMITIVE_TICK })
    }

    @Test
    fun fallsBackToOneShotAndWaveformOnApi28() {
        assertTrue(resolveHapticPlan(HapticKind.TICK, 28, true, emptySet()) is HapticPlan.OneShot)
        assertTrue(resolveHapticPlan(HapticKind.CLICK, 28, true, emptySet()) is HapticPlan.OneShot)
        assertTrue(resolveHapticPlan(HapticKind.CONFIRM, 28, true, emptySet()) is HapticPlan.Waveform)
        assertTrue(resolveHapticPlan(HapticKind.HEAVY, 28, true, emptySet()) is HapticPlan.OneShot)
        assertTrue(resolveHapticPlan(HapticKind.REJECT, 28, true, emptySet()) is HapticPlan.Waveform)
        assertTrue(resolveHapticPlan(HapticKind.TOGGLE_ON, 28, true, emptySet()) is HapticPlan.OneShot)
        assertTrue(resolveHapticPlan(HapticKind.TOGGLE_OFF, 28, true, emptySet()) is HapticPlan.OneShot)
        assertTrue(resolveHapticPlan(HapticKind.GESTURE_THRESHOLD, 28, true, emptySet()) is HapticPlan.OneShot)
    }

    @Test
    fun mapsToggleAndGestureThresholdToNativePrimitivesAndApi34Constants() {
        val all = setOf(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_CLICK,
        )

        val toggleOn = resolveHapticPlan(HapticKind.TOGGLE_ON, 34, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_CLICK), toggleOn.steps.map { it.primitiveId })

        val toggleOff = resolveHapticPlan(HapticKind.TOGGLE_OFF, 34, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_LOW_TICK), toggleOff.steps.map { it.primitiveId })

        val threshold = resolveHapticPlan(HapticKind.GESTURE_THRESHOLD, 34, true, all) as HapticPlan.Composition
        assertEquals(listOf(VibrationEffect.Composition.PRIMITIVE_TICK), threshold.steps.map { it.primitiveId })

        assertEquals(HapticFeedbackConstants.SEGMENT_TICK, resolveViewHapticConstant(HapticKind.TICK, 34))
        assertEquals(HapticFeedbackConstants.TOGGLE_ON, resolveViewHapticConstant(HapticKind.TOGGLE_ON, 34))
        assertEquals(HapticFeedbackConstants.TOGGLE_OFF, resolveViewHapticConstant(HapticKind.TOGGLE_OFF, 34))
        assertEquals(
            HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE,
            resolveViewHapticConstant(HapticKind.GESTURE_THRESHOLD, 34),
        )
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, resolveViewHapticConstant(HapticKind.TICK, 33))
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, resolveViewHapticConstant(HapticKind.TOGGLE_ON, 30))
        assertEquals(HapticFeedbackConstants.CONFIRM, resolveViewHapticConstant(HapticKind.CONFIRM, 30))
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, resolveViewHapticConstant(HapticKind.CONFIRM, 28))
    }
}
