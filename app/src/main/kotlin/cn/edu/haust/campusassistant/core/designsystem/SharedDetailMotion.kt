package cn.edu.haust.campusassistant.core.designsystem

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CancellationException

internal enum class SharedDetailMotion(val duration: Int, interactive: Boolean = false) {
    Open(520), Close(420), Gesture(420, interactive = true);

    // Dragging and the release spring already drive progress. Only taps need an easing curve.
    private val curve = if (interactive) LinearEasing else CubicBezierEasing(0.25f, 0f, 0.20f, 1f)
    val card = tween<Rect>(duration, easing = curve)
    val badge = tween<Rect>(if (interactive) duration else 360, easing = curve)

    companion object {
        val settle = spring<Float>(dampingRatio = 1f, stiffness = 240f, visibilityThreshold = 0.002f)
    }
}

private val LocalDetailMotion = staticCompositionLocalOf { SharedDetailMotion.Open }
private enum class BackPhase { Idle, Dragging, Commit, Cancel }

/** One timeline for both ends of a shared transition, including predictive back. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun <T> SharedDetailLayout(
    target: T,
    backTarget: T,
    depth: (T) -> Int,
    onBack: () -> Unit,
    content: @Composable SharedTransitionScope.(Transition<T>) -> Unit,
) {
    val state = remember { SeekableTransitionState(target) }
    val transition = rememberTransition(state, label = "SharedDetail")
    var phase by remember(target) { mutableStateOf(BackPhase.Idle) }
    val latestOnBack by rememberUpdatedState(onBack)
    val latestTarget by rememberUpdatedState(target)
    val haptics = rememberNativeHaptics()

    // A target change or a new gesture cancels the previous effect. Never pop in finally.
    LaunchedEffect(target, phase) {
        when (phase) {
            BackPhase.Idle -> {
                // No outer easing: Compose advances the child animations on their own timeline.
                if (state.targetState != target || state.currentState != target) state.animateTo(target)
            }
            BackPhase.Dragging -> Unit
            BackPhase.Commit -> {
                state.animateTo(backTarget, SharedDetailMotion.settle)
                if (phase == BackPhase.Commit && latestTarget == target) {
                    latestOnBack()
                    // The new target resets the phase, even if the ViewModel emits it asynchronously.
                }
            }
            BackPhase.Cancel -> {
                state.animateTo(target, SharedDetailMotion.settle)
                phase = BackPhase.Idle
            }
        }
    }

    PredictiveBackHandler(enabled = depth(target) > 0) { events ->
        var dragged = false
        var ticked = false
        try {
            events.collect { event ->
                if (latestTarget != target) return@collect
                if (!dragged) {
                    dragged = true
                    phase = BackPhase.Dragging
                }
                val fraction = event.progress.coerceIn(0f, 1f)
                state.seekTo(fraction, backTarget)
                if (!ticked && fraction >= 0.25f) {
                    ticked = true
                    haptics.perform(HapticKind.TICK)
                } else if (fraction < 0.16f) {
                    ticked = false
                }
            }
            if (latestTarget == target) {
                haptics.perform(HapticKind.CLICK)
                // A hardware back key / three-button navigation sends an empty flow.
                if (dragged) phase = BackPhase.Commit else latestOnBack()
            }
        } catch (_: CancellationException) {
            if (dragged && phase == BackPhase.Dragging) phase = BackPhase.Cancel
        }
    }

    val motion = when {
        phase != BackPhase.Idle -> SharedDetailMotion.Gesture
        depth(target) < depth(state.currentState) -> SharedDetailMotion.Close
        else -> SharedDetailMotion.Open
    }
    CompositionLocalProvider(LocalDetailMotion provides motion) {
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) { content(transition) }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedDetailBounds(
    scope: SharedTransitionScope?,
    visibility: AnimatedVisibilityScope?,
    key: String,
    badge: Boolean = false,
): Modifier {
    if (scope == null || visibility == null) return this
    val motion = LocalDetailMotion.current
    val spec = if (badge) motion.badge else motion.card
    return with(scope) {
        this@sharedDetailBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> spec },
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(220)),
        )
    }
}
