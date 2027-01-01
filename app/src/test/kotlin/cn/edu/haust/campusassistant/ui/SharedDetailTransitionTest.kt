package cn.edu.haust.campusassistant.ui

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.SharedDetailLayout
import cn.edu.haust.campusassistant.core.designsystem.sharedDetailBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SharedDetailTransitionTest {
    @get:Rule val rule = createComposeRule()
    private var open by mutableStateOf(false)
    private var pops = 0
    private lateinit var transition: Transition<Boolean>
    private lateinit var dispatcher: OnBackPressedDispatcher

    private fun mount() {
        rule.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SharedDetailLayout(open, false, { if (it) 1 else 0 }, { pops++; open = false }) { nav ->
                transition = nav
                nav.AnimatedContent { detail ->
                    Box(Modifier.fillMaxSize(), contentAlignment = if (detail) Alignment.Center else Alignment.TopStart) {
                        Box(Modifier.size(if (detail) 180.dp else 60.dp)
                            .sharedDetailBounds(this@SharedDetailLayout, this@AnimatedContent, "test"))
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
        drag()
        rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        rule.mainClock.advanceTimeBy(1200)
        rule.runOnUiThread {
            assertEquals(0, pops)
            assertTrue(transition.currentState && transition.targetState)
        }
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
