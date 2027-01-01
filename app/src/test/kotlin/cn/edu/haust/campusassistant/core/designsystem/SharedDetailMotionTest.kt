package cn.edu.haust.campusassistant.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedDetailMotionTest {
    @Test fun tapTimingUsesOneCurveAndKeepsTravelVisible() {
        val open = SharedDetailMotion.Open.card
        assertEquals(520, open.durationMillis)
        assertEquals(420, SharedDetailMotion.Close.card.durationMillis)
        assertEquals(360, SharedDetailMotion.Open.badge.durationMillis)
        assertEquals(0.489f, open.easing.transform(150f / open.durationMillis), 0.003f)
        assertEquals(0.664f, open.easing.transform(200f / open.durationMillis), 0.003f)
        val ninety = (0..open.durationMillis).first {
            open.easing.transform(it.toFloat() / open.durationMillis) >= 0.9f
        }
        assertTrue("90% reached at $ninety ms", ninety in 300..330)
    }

    @Test fun dragIsOneToOneEvenForSmallElements() {
        val gesture = SharedDetailMotion.Gesture
        assertEquals(gesture.card.durationMillis, gesture.badge.durationMillis)
        for (i in 0..100) {
            val x = i / 100f
            assertEquals(x, gesture.card.easing.transform(x), 0.0001f)
            assertEquals(x, gesture.badge.easing.transform(x), 0.0001f)
        }
    }
}
