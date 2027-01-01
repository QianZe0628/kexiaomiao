package cn.edu.haust.campusassistant.core.designsystem

import android.graphics.RuntimeShader
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 1:1 复刻 SleepDown-Schedule `DetailPageNavigationEasing`：
 * 物理临界阻尼弹簧曲线（response=0.8f, damping=0.95f），用于全宽页面推入与视差退让。
 */
class SleepDownDetailEasing(
    response: Float = 0.8f,
    damping: Float = 0.95f,
) : Easing {
    private val decay: Float
    private val frequency: Float
    private val phase: Float

    init {
        val omega = 2.0 * PI / response
        val stiffness = omega * omega
        val friction = damping * 4.0 * PI / response
        frequency = (sqrt(4.0 * stiffness - friction * friction) / 2.0).toFloat()
        decay = (-friction / 2.0).toFloat()
        phase = decay / frequency
    }

    override fun transform(fraction: Float): Float {
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        val time = fraction.toDouble()
        val attenuation = exp(decay * time)
        return (attenuation * (-cos(frequency * time) + phase * sin(frequency * time)) + 1.0).toFloat()
    }
}

/**
 * 1:1 对标 SleepDown-Schedule & Apple Fluid Interfaces 的原生 Compose 弹簧动效规范。
 */
object SleepDownMotionSpecs {
    val press = spring<Float>(dampingRatio = 0.86f, stiffness = 880f)
    val release = spring<Float>(dampingRatio = 0.76f, stiffness = 460f)
    val pageSettle = spring<Float>(dampingRatio = 1f, stiffness = 470f, visibilityThreshold = 0.0005f)
    val homeReveal = tween<Float>(520, easing = CubicBezierEasing(0.24f, 0.48f, 0.20f, 1f))
    val detailEasing = SleepDownDetailEasing(response = 0.72f, damping = 0.95f)
    private val pageEasing = CubicBezierEasing(0.22f, 0f, 0.18f, 1f)
    val detailSlideSpec = tween<IntOffset>(durationMillis = 460, easing = pageEasing)
    val detailExitSpec = tween<IntOffset>(durationMillis = 380, easing = pageEasing)
    val detailFloatSpec = tween<Float>(durationMillis = 360, easing = detailEasing)

    val spatialSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.84f,
        stiffness = 380f,
    )
    val spatialIntOffsetSpring: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.88f,
        stiffness = 380f,
    )
    val bouncySpring: SpringSpec<Float> = spring(
        dampingRatio = 0.60f,
        stiffness = 480f,
    )
    val morphSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 420f,
    )
}

private const val FOLLOW_LIGHT_AGSL = """
uniform float2 uSize;
uniform float2 uTouch;
uniform float uIntensity;
uniform float uDark;

half4 main(float2 coord) {
    float2 delta = coord - uTouch;
    float radius = max(uSize.y * 1.65, uSize.x * 0.26);
    float dist = length(delta) / radius;
    float core = exp(-dist * dist * 3.4);
    float2 inset = min(coord, uSize - coord);
    float edge = 1.0 - smoothstep(0.0, uSize.y * 0.24, min(inset.x, inset.y));
    float glow = (core * 0.42 + core * edge * 0.58) * uIntensity;
    half3 lightColor = uDark > 0.5
        ? half3(0.76, 0.82, 1.0)
        : half3(1.0, 1.0, 1.0);
    float alpha = clamp(glow * (uDark > 0.5 ? 0.32 : 0.56), 0.0, 0.56);
    return half4(lightColor * alpha, alpha);
}
"""

/**
 * 对标 SleepDown-Schedule `NativeFollowLightRenderer.kt`：
 * Android 13+ 原生 AGSL RuntimeShader 凝光追光效果，按压/轻扫时在触点绽放镜面光晕，松手弹簧消散。
 * Android 12 及以下自动安全降级为径向渐变高光，零崩溃。
 */
fun Modifier.followLightSurface(enabled: Boolean = true): Modifier = if (!enabled) this else composed {
    val press = rememberOpticalPress()
    this.then(press.input).followLightSurface(press)
}

@Stable
internal class OpticalPress(private val scope: CoroutineScope) {
    private val spring = Animatable(0f, 0.001f)
    private var animation: Job? = null
    var touch by mutableStateOf(Offset.Unspecified)
        private set
    val progress: Float get() = spring.value.coerceIn(0f, 1f)

    private fun animate(pressed: Boolean) {
        animation?.cancel()
        animation = scope.launch {
            spring.animateTo(
                if (pressed) 1f else 0f,
                if (pressed) SleepDownMotionSpecs.press else SleepDownMotionSpecs.release,
            )
        }
    }

    val input = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touch = down.position
            animate(true)
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    touch = change.position
                }
            } finally {
                animate(false)
            }
        }
    }
}

@Composable
internal fun rememberOpticalPress(): OpticalPress {
    val scope = rememberCoroutineScope()
    return remember(scope) { OpticalPress(scope) }
}

internal fun Modifier.followLightSurface(
    press: OpticalPress,
    shape: Shape = RectangleShape,
    useRuntimeShader: Boolean = true,
): Modifier = composed {
    val dark = LocalIsDarkTheme.current
    val accelerated = useRuntimeShader && LocalView.current.isHardwareAccelerated
    val shader = remember(accelerated) {
        if (accelerated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(FOLLOW_LIGHT_AGSL)
        } else {
            null
        }
    }

    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val shaderBrush = shader?.let(::ShaderBrush)
        onDrawWithContent {
            drawContent()
            val alpha = press.progress
            val pos = press.touch
            if (alpha > 0.005f && pos != Offset.Unspecified) {
                if (shader != null && shaderBrush != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    shader.setFloatUniform("uSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    shader.setFloatUniform("uTouch", pos.x, pos.y)
                    shader.setFloatUniform("uIntensity", alpha)
                    shader.setFloatUniform("uDark", if (dark) 1f else 0f)
                    drawOutline(outline, brush = shaderBrush)
                } else {
                    val radius = (minOf(size.width, size.height) * 0.9f).coerceAtLeast(120f)
                    drawOutline(
                        outline,
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = alpha * if (dark) 0.16f else 0.28f),
                                Color.Transparent,
                            ),
                            center = pos,
                            radius = radius,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * 对标 SleepDown-Schedule `HapticOverscroll.kt`：
 * 列表与短页面越界橡皮筋阻尼 + 原生线性马达微震 + 松手物理弹簧回弹。
 */
fun Modifier.hapticOverscroll(
    maxOffsetDp: Float = 44f,
): Modifier = composed {
    val view = LocalView.current
    val nativeHaptics = rememberNativeHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxPx = with(density) { maxOffsetDp.dp.toPx() }
    val offset = remember { Animatable(0f) }
    var triggeredHaptic by remember { mutableStateOf(false) }

    val connection = remember(maxPx, view, nativeHaptics) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || abs(available.y) < 0.5f) {
                    return Offset.Zero
                }
                val raw = offset.value + available.y * 0.42f
                val damped = sign(raw) * maxPx * (1f - exp(-abs(raw) / (maxPx * 1.4f)))
                if (!triggeredHaptic && abs(damped) > maxPx * 0.38f) {
                    triggeredHaptic = true
                    nativeHaptics.perform(HapticKind.TICK)
                }
                scope.launch { offset.snapTo(damped) }
                return Offset(0f, available.y)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                triggeredHaptic = false
                if (abs(offset.value) > 0.5f) {
                    offset.animateTo(0f, SleepDownMotionSpecs.bouncySpring)
                }
                return Velocity.Zero
            }
        }
    }

    this
        .nestedScroll(connection)
        .graphicsLayer { translationY = offset.value }
}

/**
 * 通用预测性返回容器（Android 14–16 系统级边缘返回 1:1 跟手缩回 + 线性马达触觉）。
 */
@Composable
fun PredictiveBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val nativeHaptics = rememberNativeHaptics()
    var rawProgress by remember { mutableFloatStateOf(0f) }
    var swipeEdge by remember { mutableStateOf(BackEventCompat.EDGE_LEFT) }
    var thresholdTicked by remember { mutableStateOf(false) }
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = if (rawProgress > 0f) {
            spring(dampingRatio = 1f, stiffness = Spring.StiffnessHigh)
        } else {
            SleepDownMotionSpecs.spatialSpring
        },
        label = "Predictive back progress",
    )

    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        thresholdTicked = false
        try {
            progressFlow.collect { event ->
                swipeEdge = event.swipeEdge
                rawProgress = event.progress.coerceIn(0f, 1f)
                if (!thresholdTicked && rawProgress >= 0.25f) {
                    thresholdTicked = true
                    nativeHaptics.perform(HapticKind.TICK)
                }
            }
            rawProgress = 0f
            thresholdTicked = false
            nativeHaptics.perform(HapticKind.CLICK)
            onBack()
        } catch (_: CancellationException) {
            rawProgress = 0f
            thresholdTicked = false
        }
    }

    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    Box(
        modifier = modifier
            .graphicsLayer {
                val p = smoothProgress.coerceIn(0f, 1f)
                if (p > 0.001f) {
                    val scale = 1f - p * 0.085f
                    scaleX = scale
                    scaleY = scale
                    translationX = if (swipeEdge == BackEventCompat.EDGE_RIGHT) {
                        -p * size.width * 0.10f
                    } else {
                        p * size.width * 0.14f
                    }
                    if (!lowPower) {
                        shadowElevation = 24.dp.toPx()
                        shape = RoundedCornerShape((p * 28f).dp)
                        clip = true
                    }
                }
            },
    ) {
        content()
    }
}

/**
 * 对标 SleepDown-Schedule `PaneTransitions.kt` + `SoftBlurEnter.kt`：
 * 取代生硬直出的 Dialog，提供：
 * - 右侧物理弹簧推入 + 微缩放 + 柔光淡入；
 * - 左侧边缘 1:1 跟手右滑返回手势（含快滑惯性与橡皮筋回弹）；
 * - Android 预测性返回手势（PredictiveBackHandler）实时缩回预览与触觉反馈。
 */
@Composable
fun FluidSubpageOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    enableEdgeSwipeBack: Boolean = true,
    backEnabled: Boolean = visible,
    tabletFullWidth: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val view = LocalView.current
    val nativeHaptics = rememberNativeHaptics()
    val adaptive = LocalAdaptiveLayout.current
    val useTabletModal = adaptive.isTablet && !tabletFullWidth
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER

    val dragOffsetState = remember { mutableFloatStateOf(0f) }
    val isDraggingState = remember { mutableStateOf(false) }
    val predictiveProgressState = remember { mutableFloatStateOf(0f) }
    val predictiveEdgeState = remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var predictiveTicked by remember { mutableStateOf(false) }
    val animatedDragState = animateFloatAsState(
        targetValue = if (isDraggingState.value) dragOffsetState.floatValue else 0f,
        animationSpec = SleepDownMotionSpecs.spatialSpring,
        label = "Subpage edge swipe",
    )
    val animatedPredictiveState = animateFloatAsState(
        targetValue = predictiveProgressState.floatValue,
        animationSpec = if (predictiveProgressState.floatValue > 0f) {
            spring(dampingRatio = 1f, stiffness = Spring.StiffnessHigh)
        } else {
            SleepDownMotionSpecs.spatialSpring
        },
        label = "Subpage predictive back",
    )

    PredictiveBackHandler(enabled = backEnabled) { progressFlow ->
        predictiveTicked = false
        isDraggingState.value = false
        dragOffsetState.floatValue = 0f
        try {
            progressFlow.collect { event ->
                predictiveEdgeState.intValue = event.swipeEdge
                val p = event.progress.coerceIn(0f, 1f)
                predictiveProgressState.floatValue = p
                if (!predictiveTicked && p >= 0.25f) {
                    predictiveTicked = true
                    nativeHaptics.perform(HapticKind.TICK)
                }
            }
            predictiveProgressState.floatValue = 0f
            predictiveTicked = false
            nativeHaptics.perform(HapticKind.CLICK)
            onDismiss()
        } catch (_: CancellationException) {
            predictiveProgressState.floatValue = 0f
            predictiveTicked = false
        }
    }

    val enterSpec = if (useTabletModal) {
        fadeIn(spring(stiffness = Spring.StiffnessMedium)) + scaleIn(
            initialScale = 0.94f,
            animationSpec = SleepDownMotionSpecs.detailFloatSpec,
        )
    } else {
        slideInHorizontally(
            animationSpec = SleepDownMotionSpecs.detailSlideSpec,
            initialOffsetX = { fullWidth -> fullWidth },
        )
    }
    val exitSpec = if (useTabletModal) {
        fadeOut(spring(stiffness = Spring.StiffnessMedium)) + scaleOut(
            targetScale = 0.95f,
            animationSpec = SleepDownMotionSpecs.detailFloatSpec,
        )
    } else {
        slideOutHorizontally(
            animationSpec = SleepDownMotionSpecs.detailExitSpec,
            targetOffsetX = { fullWidth -> fullWidth },
        )
    }
    val roundedModalShape = remember { RoundedCornerShape(28.dp) }

    AnimatedVisibility(
        visible = visible,
        enter = enterSpec,
        exit = exitSpec,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (useTabletModal) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                    .padding(horizontal = 36.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .fillMaxHeight(0.94f)
                        .graphicsLayer {
                            val pBack = animatedPredictiveState.value.coerceIn(0f, 1f)
                            val scale = 1f - pBack * 0.06f
                            scaleX = scale
                            scaleY = scale
                            shape = roundedModalShape
                            clip = !lowPower
                            shadowElevation = if (lowPower) 0f else 28.dp.toPx()
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    content = content,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val currentOffset = if (isDraggingState.value) dragOffsetState.floatValue else animatedDragState.value
                        val pBack = animatedPredictiveState.value.coerceIn(0f, 1f)
                        val usePredictive = pBack > 0.002f
                        if (usePredictive) {
                            val scale = 1f - pBack * 0.085f
                            scaleX = scale
                            scaleY = scale
                            translationX = if (predictiveEdgeState.intValue == BackEventCompat.EDGE_RIGHT) {
                                -pBack * size.width * 0.10f
                            } else {
                                pBack * size.width * 0.14f
                            }
                            shape = roundedModalShape
                            clip = !lowPower
                            shadowElevation = if (lowPower) 0f else 24.dp.toPx()
                        } else {
                            translationX = currentOffset.coerceAtLeast(0f)
                            val progress = (currentOffset / (size.width.coerceAtLeast(1f))).coerceIn(0f, 1f)
                            val scale = 1f - progress * 0.035f
                            scaleX = scale
                            scaleY = scale
                            if (!lowPower && currentOffset > 2f) {
                                shape = roundedModalShape
                                clip = true
                                shadowElevation = 24.dp.toPx()
                            } else {
                                clip = false
                                shadowElevation = 0f
                            }
                        }
                    },
            ) {
                content()
                if (enableEdgeSwipeBack) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(24.dp)
                            .pointerInput(onDismiss, nativeHaptics) {
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        if (predictiveProgressState.floatValue <= 0.001f) {
                                            isDraggingState.value = true
                                            dragOffsetState.floatValue = 0f
                                        }
                                    },
                                    onHorizontalDrag = { _, dragAmount ->
                                        if (predictiveProgressState.floatValue <= 0.001f) {
                                            dragOffsetState.floatValue = (dragOffsetState.floatValue + dragAmount).coerceAtLeast(0f)
                                        }
                                    },
                                    onDragEnd = {
                                        val threshold = view.width * 0.26f
                                        if (dragOffsetState.floatValue > threshold) {
                                            nativeHaptics.perform(HapticKind.CLICK)
                                            isDraggingState.value = false
                                            dragOffsetState.floatValue = 0f
                                            onDismiss()
                                        } else {
                                            isDraggingState.value = false
                                            dragOffsetState.floatValue = 0f
                                        }
                                    },
                                    onDragCancel = {
                                        isDraggingState.value = false
                                        dragOffsetState.floatValue = 0f
                                    },
                                )
                            },
                    )
                }
            }
        }
    }
}

internal fun shouldDismissPage(progress: Float, widthsPerSecond: Float): Boolean =
    (progress + widthsPerSecond.coerceIn(-2f, 2f) * 0.12f >= 0.30f && progress > 0.06f)
