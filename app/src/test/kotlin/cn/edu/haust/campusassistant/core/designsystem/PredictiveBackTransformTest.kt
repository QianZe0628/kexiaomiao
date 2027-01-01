package cn.edu.haust.campusassistant.core.designsystem

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackTransformTest {
    @Test
    fun slideFrameAtSettledOpenDepth() {
        val ltr = computeMiuixSlideFrame(depth = 1f, widthPx = 1080f, rtl = false)
        assertEquals(0f, ltr.topTranslationX, 0.0001f)
        assertEquals(-270f, ltr.coveredTranslationX, 0.01f)
        assertEquals(0.90f, ltr.coveredAlpha, 0.0001f)
        assertEquals(0.50f, ltr.scrimAlpha, 0.0001f)
        assertFalse(ltr.clipLeadingCorners)

        val rtl = computeMiuixSlideFrame(depth = 1f, widthPx = 1080f, rtl = true)
        assertEquals(0f, rtl.topTranslationX, 0.0001f)
        assertEquals(270f, rtl.coveredTranslationX, 0.01f)
        assertEquals(0.90f, rtl.coveredAlpha, 0.0001f)
        assertEquals(0.50f, rtl.scrimAlpha, 0.0001f)
        assertFalse(rtl.clipLeadingCorners)
    }

    @Test
    fun slideFrameAtMidTransitionClipsLeadingCorners() {
        val ltr = computeMiuixSlideFrame(depth = 0.5f, widthPx = 1080f, rtl = false)
        assertEquals(540f, ltr.topTranslationX, 0.0001f)
        assertEquals(-135f, ltr.coveredTranslationX, 0.01f)
        assertEquals(0.95f, ltr.coveredAlpha, 0.0001f)
        assertEquals(0.25f, ltr.scrimAlpha, 0.0001f)
        assertTrue(ltr.clipLeadingCorners)

        val rtl = computeMiuixSlideFrame(depth = 0.5f, widthPx = 1080f, rtl = true)
        assertEquals(-540f, rtl.topTranslationX, 0.0001f)
        assertEquals(135f, rtl.coveredTranslationX, 0.01f)
        assertTrue(rtl.clipLeadingCorners)
    }

    @Test
    fun slideFrameAtClosedDepthAndPixelSnap() {
        val closed = computeMiuixSlideFrame(depth = 0f, widthPx = 1080f, rtl = false)
        assertEquals(1080f, closed.topTranslationX, 0.0001f)
        assertEquals(0f, closed.coveredTranslationX, 0.0001f)
        assertEquals(1f, closed.coveredAlpha, 0.0001f)
        assertEquals(0f, closed.scrimAlpha, 0.0001f)
        assertFalse(closed.clipLeadingCorners)

        val fractional = computeMiuixSlideFrame(depth = 0.3333f, widthPx = 1080f, rtl = false)
        assertEquals(fractional.topTranslationX, kotlin.math.round(fractional.topTranslationX), 0f)
    }

    @Test
    fun anchoredProgressAndClamping() {
        assertEquals(0.2f, miuixAnchoredProgress(anchor = 0.2f, fingerProgress = 0f), 0.0001f)
        assertEquals(0.7f, miuixAnchoredProgress(anchor = 0.2f, fingerProgress = 0.5f), 0.0001f)
        assertEquals(MiuixNavSpecs.MAX_FINGER_PROGRESS, miuixAnchoredProgress(anchor = 0.4f, fingerProgress = 0.9f), 0.0001f)
        assertEquals(-0.1f, miuixAnchoredProgress(anchor = -0.1f, fingerProgress = -0.5f), 0.0001f)
    }

    @Test
    fun commitVelocityFloorMatchesCriticalDamping() {
        val rem = 0.6f
        val floor = miuixCommitVelocityFloor(rem, stiffness = MiuixNavSpecs.STIFFNESS)
        assertEquals(-sqrt(300f) * rem, floor, 0.001f)
        assertEquals(0f, miuixCommitVelocityFloor(-0.2f), 0.0001f)
    }
}
