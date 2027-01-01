package cn.edu.haust.campusassistant.ui

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Transition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.LocalDetailMotion
import cn.edu.haust.campusassistant.core.designsystem.LocalVisualEffectMode
import cn.edu.haust.campusassistant.core.designsystem.SharedDetailLayout
import cn.edu.haust.campusassistant.core.designsystem.VisualEffectMode
import cn.edu.haust.campusassistant.core.designsystem.sharedDetailBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SharedDetailTransitionTest {
    private val scale = object : MotionDurationScale { override var scaleFactor = 1f }
    @get:Rule val rule = createComposeRule(effectContext = scale)
    private var taps = 0
    private var enabled by mutableStateOf(true)
    private var open by mutableStateOf(false)
    private var pops = 0
    private lateinit var transition: Transition<Boolean>
    private lateinit var dispatcher: OnBackPressedDispatcher

    private fun mount(mode: VisualEffectMode = VisualEffectMode.LIQUID_GLASS) {
        rule.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CompositionLocalProvider(LocalVisualEffectMode provides mode) {
                SharedDetailLayout(open, false, { if (it) 1 else 0 }, { pops++; open = false }, backEnabled = enabled) { nav ->
                    transition = nav
                    val motion = LocalDetailMotion.current
                    nav.AnimatedContent(transitionSpec = { motion.pageEnter togetherWith motion.pageExit }) { detail ->
                        Box(
                            Modifier.fillMaxSize().clickable { taps++ },
                            contentAlignment = if (detail) Alignment.Center else Alignment.TopStart,
                        ) {
                            Box(Modifier.size(if (detail) 180.dp else 60.dp)
                                .sharedDetailBounds(this@SharedDetailLayout, this@AnimatedContent, "test"))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    // Shared bounds are registered during layout, so let Android measure between clock ticks.
    private fun frames(count: Int) {
        repeat(count) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
    }

    @Test fun tapTransitionTracksElapsedTimeAndBackIsShorter() {
        mount()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        frames(13)
        rule.runOnUiThread {
            assertEquals(520L, transition.totalDurationNanos / 1_000_000L)
            val playTime = transition.playTimeNanos / 1_000_000L
            assertTrue("Expected a linear timeline, got $playTime ms", playTime in 144L..208L)
        }
        rule.mainClock.advanceTimeBy(480)
        rule.runOnUiThread {
            assertTrue(transition.currentState)
            dispatcher.onBackPressed()
        }
        frames(10)
        rule.runOnUiThread { assertEquals(420L, transition.totalDurationNanos / 1_000_000L) }
        rule.mainClock.advanceTimeBy(480)
        rule.runOnUiThread {
            assertEquals(false, transition.currentState)
            assertEquals(1, pops)
        }
    }

    private fun beginAtZero() {
        rule.runOnUiThread {
            val start = BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)
            dispatcher.dispatchOnBackStarted(start)
            dispatcher.dispatchOnBackProgressed(start)
        }
        frames(4)
    }

    private fun drag() {
        rule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
        }
        frames(4)
        rule.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(BackEventCompat(90f, 100f, .5f, BackEventCompat.EDGE_LEFT))
        }
        frames(6)
    }

    @Test fun predictiveCancelStaysOpenAndCommitPopsExactlyOnce() {
        open = true
        mount()
        rule.mainClock.autoAdvance = false
        drag()
        rule.runOnUiThread {
            assertEquals(420L, transition.totalDurationNanos / 1_000_000L)
            assertEquals(.5f, transition.playTimeNanos.toFloat() / transition.totalDurationNanos, .01f)
            dispatcher.dispatchOnBackCancelled()
        }
        rule.mainClock.advanceTimeBy(1200)
        rule.runOnUiThread {
            assertEquals(0, pops)
            assertTrue(transition.currentState && transition.targetState)
        }
        drag()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(1200)
        rule.runOnUiThread {
            assertEquals(1, pops)
            assertEquals(false, transition.currentState)
        }
    }

    @Test fun interruptCommitThenCancelDoesNotPopThePage() {
        open = true
        mount()
        rule.mainClock.autoAdvance = false
        drag()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        frames(3)
        val before = rule.runOnUiThread { transition.playTimeNanos }
        rule.onRoot().performTouchInput { click(center) }
        rule.runOnUiThread { assertEquals(0, taps) }
        beginAtZero()
        rule.runOnUiThread {
            val after = transition.playTimeNanos
            assertTrue("Spring jumped from $before to $after", before > 0 && after in before..(before + 50_000_000))
            dispatcher.dispatchOnBackCancelled()
        }
        rule.mainClock.advanceTimeBy(1200)
        rule.runOnUiThread {
            assertEquals(0, pops)
            assertTrue(transition.currentState && transition.targetState)
        }
    }

    @Test fun backGestureScrubsThePartiallyOpenTimelineInReverse() {
        mount()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        frames(11)
        val before = rule.runOnUiThread { transition.playTimeNanos }
        beginAtZero()
        val anchor = rule.runOnUiThread { transition.playTimeNanos }
        assertTrue("Open jumped from $before to $anchor", before in 120_000_000..180_000_000 && anchor in before..(before + 32_000_000))
        rule.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(BackEventCompat(90f, 100f, .5f, BackEventCompat.EDGE_LEFT))
        }
        frames(4)
        rule.runOnUiThread {
            assertEquals(.5f, transition.playTimeNanos.toFloat() / anchor, .02f)
            dispatcher.onBackPressed()
        }
        frames(40)
        rule.runOnUiThread {
            assertEquals(1, pops)
            assertTrue(!transition.currentState && !transition.targetState)
        }
    }

    @Test fun zeroScaleSettlesTapCancelAndGestureCommit() {
        scale.scaleFactor = 0f
        mount()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        frames(7)
        rule.runOnUiThread {
            assertTrue(transition.currentState)
            dispatcher.onBackPressed()
        }
        frames(7)
        rule.runOnUiThread {
            assertEquals(false, transition.currentState)
            open = true
        }
        frames(7)
        drag()
        rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        frames(7)
        rule.runOnUiThread { assertTrue(transition.currentState && transition.targetState) }
        drag()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        frames(7)
        rule.runOnUiThread {
            assertEquals(2, pops)
            assertTrue(!transition.currentState && !transition.targetState)
        }
    }

    @Test fun losingBackOwnershipCancelsARelease() {
        open = true
        mount()
        rule.mainClock.autoAdvance = false
        drag()
        rule.runOnUiThread { dispatcher.onBackPressed() }
        frames(3)
        rule.runOnUiThread { enabled = false }
        frames(40)
        rule.runOnUiThread {
            assertEquals(0, pops)
            assertTrue(transition.targetState && transition.currentState)
        }
    }

    @Test fun lowPowerUsesOnlyTheShortPageFade() {
        mount(VisualEffectMode.LOW_POWER)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        frames(8)
        rule.runOnUiThread { assertEquals(220L, transition.totalDurationNanos / 1_000_000) }
        frames(16)
        rule.runOnUiThread { assertTrue(transition.currentState) }
    }

    @Test fun backDuringOpenDoesNotLeaveAnOverlay() {
        mount()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        frames(9)
        rule.runOnUiThread { dispatcher.onBackPressed() }
        frames(6)
        rule.mainClock.advanceTimeBy(1000)
        rule.runOnUiThread {
            assertEquals(1, pops)
            assertEquals(false, transition.currentState)
            assertEquals(false, transition.targetState)
        }
    }
}
