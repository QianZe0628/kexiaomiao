package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.MotionDurationScale
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.RuntimeShader
import android.os.Build
import android.view.RoundedCorner
import android.view.WindowManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 1:1 复刻 `compose-miuix-ui/miuix` `NavSettleEasing` / SleepDown `DetailPageNavigationEasing`：
 * 物理阻尼弹簧曲线（response=0.8f, damping=0.95f），用于全宽页面推入与视差退让。共享卡片的曲线独立定义在 SharedDetailMotion。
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
 * 对标 `compose-miuix-ui/miuix` `MiuixEasing.kt` 的 Folme 物理弹簧转换器。
 */
fun <T> folmeSpring(
    damping: Float,
    response: Float,
    visibilityThreshold: T? = null,
): SpringSpec<T> {
    val omega = (2.0 * PI) / response
    val stiffness = (omega * omega).toFloat()
    return spring(
        dampingRatio = damping,
        stiffness = stiffness,
        visibilityThreshold = visibilityThreshold,
    )
}

/**
 * 1:1 对标 `SukiSU-Nova` 所采用的 `miuix-nav` (`NavDriverSpec` + `NavTransitions.MiuixDefault` + `NavDisplayEffects`)。
 */
object MiuixNavSpecs {
    const val DAMPING_RATIO = 1f
    const val STIFFNESS = 300f
    const val VISIBILITY_THRESHOLD = 0.0025f
    const val PROGRAMMATIC_DURATION_MILLIS = 460
    const val DIM_AMOUNT = 0.5f
    const val COVERED_PARALLAX_FRACTION = 0.25f
    const val COVERED_ALPHA_FALLOFF = 0.10f
    const val MAX_FINGER_PROGRESS = 0.999f
    const val COMMIT_VELOCITY_THRESHOLD = 1.0f
    const val COMMIT_POSITION_THRESHOLD = 0.5f

    val programmaticEasing: Easing = CubicBezierEasing(0.22f, 0f, 0.18f, 1f)
    val closeTween = tween<Float>(durationMillis = 380, easing = programmaticEasing)
    val programmaticTween: TweenSpec<Float> = tween(
        durationMillis = PROGRAMMATIC_DURATION_MILLIS,
        easing = programmaticEasing,
    )
    val settleSpring: SpringSpec<Float> = spring(
        dampingRatio = DAMPING_RATIO,
        stiffness = STIFFNESS,
        visibilityThreshold = VISIBILITY_THRESHOLD,
    )
    val listPlacementSpring: SpringSpec<IntOffset> = folmeSpring(damping = 0.88f, response = 0.42f)
    val counterSpring: SpringSpec<IntOffset> = folmeSpring(damping = 0.86f, response = 0.42f)
    val pressSpring: SpringSpec<Float> = folmeSpring(damping = 0.82f, response = 0.30f)
    val tabSlideSpring: SpringSpec<Float> = folmeSpring(damping = 0.90f, response = 0.38f)
    val tabPagerSpring: SpringSpec<Float> = folmeSpring(damping = 0.92f, response = 0.45f)
}

/**
 * 兼容旧页面引用的动效参数集合（已整体对齐 Miuix Folme 柔和节奏）。
 */
object SleepDownMotionSpecs {
    val press = spring<Float>(dampingRatio = 0.86f, stiffness = 880f)
    val release = spring<Float>(dampingRatio = 0.76f, stiffness = 460f)
    val pageSettle = MiuixNavSpecs.settleSpring
    val homeReveal = tween<Float>(520, easing = CubicBezierEasing(0.24f, 0.48f, 0.20f, 1f))
    val detailEasing = MiuixNavSpecs.programmaticEasing
    val detailSlideSpec = tween<IntOffset>(durationMillis = MiuixNavSpecs.PROGRAMMATIC_DURATION_MILLIS, easing = detailEasing)
    val detailExitSpec = tween<IntOffset>(durationMillis = 380, easing = detailEasing)
    val detailFloatSpec = MiuixNavSpecs.programmaticTween

    val spatialSpring: SpringSpec<Float> = folmeSpring(damping = 0.90f, response = 0.42f)
    val spatialIntOffsetSpring: SpringSpec<IntOffset> = MiuixNavSpecs.listPlacementSpring
    val bouncySpring: SpringSpec<Float> = folmeSpring(damping = 0.68f, response = 0.38f)
    val morphSpring: SpringSpec<Float> = folmeSpring(damping = 0.86f, response = 0.38f)

    val expressiveSpatialSpring: SpringSpec<Float> = folmeSpring(damping = 0.88f, response = 0.42f)
    val expressiveFastSpatialSpring: SpringSpec<Float> = MiuixNavSpecs.tabSlideSpring
    val expressiveEffectsSpring: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 360f)
    val jellyPressSpring: SpringSpec<Float> = MiuixNavSpecs.pressSpring
}

/**
 * 1:1 复刻 `NavPredictiveBackDriver.kt` 原子锚点进度映射。
 */
fun miuixAnchoredProgress(anchor: Float, fingerProgress: Float): Float {
    val low = anchor.coerceAtMost(0f)
    return (anchor + fingerProgress).coerceIn(low, MiuixNavSpecs.MAX_FINGER_PROGRESS)
}

/**
 * 1:1 复刻 `NavPredictiveBackDriver.kt` 防过冲提交速度下界：
 * `animatedDepth` 由 `remainingDistance` 收敛到 `0f`，确保高速甩动绝不穿出边界。
 */
fun miuixCommitVelocityFloor(
    remainingDistance: Float,
    stiffness: Float = MiuixNavSpecs.STIFFNESS,
): Float = -sqrt(stiffness) * remainingDistance.coerceAtLeast(0f)

/**
 * 1:1 复刻 `NavTransitions.MiuixDefault` + `NavDisplayEffects` 单轴连续深度几何帧。
 * - `depth = 1f`：顶层页面完全落位在屏幕内
 * - `depth = 0f`：顶层页面完全滑出尾缘（LTR 为右侧）
 */
data class MiuixSlideFrame(
    val topTranslationX: Float,
    val coveredTranslationX: Float,
    val coveredAlpha: Float,
    val scrimAlpha: Float,
    val clipLeadingCorners: Boolean,
)

fun computeMiuixSlideFrame(
    depth: Float,
    widthPx: Float,
    rtl: Boolean = false,
    dimAmount: Float = MiuixNavSpecs.DIM_AMOUNT,
): MiuixSlideFrame {
    val d = depth.coerceIn(0f, 1f)
    val safeW = widthPx.coerceAtLeast(1f)
    val topTx = ((if (rtl) -1f else 1f) * (1f - d) * safeW).roundToInt().toFloat()
    val coveredDir = if (rtl) 1f else -1f
    val coveredTx = coveredDir * d * safeW * MiuixNavSpecs.COVERED_PARALLAX_FRACTION
    val coveredAlpha = 1f - MiuixNavSpecs.COVERED_ALPHA_FALLOFF * d
    val scrimAlpha = (dimAmount * d).coerceIn(0f, 1f)
    val clipLeading = d > 0.001f && d < 0.999f
    return MiuixSlideFrame(
        topTranslationX = topTx,
        coveredTranslationX = coveredTx,
        coveredAlpha = coveredAlpha,
        scrimAlpha = scrimAlpha,
        clipLeadingCorners = clipLeading,
    )
}

/**
 * 多层 `FluidSubpageOverlay` 安全的底层覆盖深度状态表。
 */
@Stable
class MiuixNavBackdropState {
    private val depths = mutableStateMapOf<Any, Float>()

    val coverage: Float
        get() = depths.values.maxOrNull()?.coerceIn(0f, 1f) ?: 0f

    fun update(ownerId: Any, depth: Float) {
        val clamped = depth.coerceIn(0f, 1f)
        if (clamped <= 0.0005f) {
            depths.remove(ownerId)
        } else {
            depths[ownerId] = clamped
        }
    }

    fun clear(ownerId: Any) {
        depths.remove(ownerId)
    }
}

val LocalMiuixNavBackdrop = staticCompositionLocalOf<MiuixNavBackdropState?> { null }

/**
 * 供旧弹窗组件（如 HomeScreen 局部 bottom sheet）使用的温和减速曲线。
 */
val PredictiveBackEasing: Easing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 1:1 复刻 `NavSystemCornerRadius.android.kt`：
 * - 多窗口或非全屏窗口返回 `0.dp`
 * - API 31+ 读取物理 `POSITION_BOTTOM_LEFT` 屏幕圆角
 * - 更低版本回退读取系统 `rounded_corner_radius_bottom` dimen
 */
@Composable
fun rememberDisplayCornerRadiusDp(fallback: Dp = 0.dp): Dp {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    return remember(context, view, density, configuration, fallback) {
        val activity = context.findActivity()
        if (activity?.isInMultiWindowMode == true) {
            return@remember 0.dp
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && activity != null) {
            val wm = activity.getSystemService(WindowManager::class.java)
            if (wm != null && wm.currentWindowMetrics.bounds != wm.maximumWindowMetrics.bounds) {
                return@remember 0.dp
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val insets = view.rootWindowInsets
            val px = insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
                ?.takeIf { it > 0 }
                ?: insets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius
                ?: 0
            if (px > 0) {
                return@remember with(density) { px.toDp() }
            }
        }
        val res = view.resources
        val resId = res.getIdentifier("rounded_corner_radius_bottom", "dimen", "android")
        if (resId > 0) {
            val px = res.getDimensionPixelSize(resId)
            if (px > 0) {
                return@remember with(density) { px.toDp() }
            }
        }
        fallback
    }
}

/**
 * 柔和的 Miuix Folme 按压微缩反馈。
 */
fun Modifier.bouncyPress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MiuixNavSpecs.pressSpring,
        label = "miuixPressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 老虎机滚轮式数字跳变组件（合并无障碍语义为完整文本，保证 TalkBack 与 Compose 测试精确匹配）。
 */
@Composable
fun RollingCounterText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
) {
    val numeric = remember(text) {
        text.filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull()
    }
    val previousRef = remember { mutableStateOf(numeric) }
    val rollingUp = (numeric ?: 0.0) >= (previousRef.value ?: numeric ?: 0.0)
    SideEffect {
        previousRef.value = numeric
    }
    val mergedStyle = style.copy(
        fontFeatureSettings = "tnum",
        fontWeight = fontWeight ?: style.fontWeight,
    )
    Row(
        modifier = modifier.clearAndSetSemantics {
            this.text = AnnotatedString(text)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        text.forEachIndexed { index, ch ->
            if (ch in '0'..'9') {
                androidx.compose.runtime.key(index) {
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val inDir = if (rollingUp) 1 else -1
                            (slideInVertically(MiuixNavSpecs.counterSpring) { it * inDir } + fadeIn(tween(240))) togetherWith
                                (slideOutVertically(MiuixNavSpecs.counterSpring) { -it * inDir } + fadeOut(tween(180))) using
                                SizeTransform(clip = false)
                        },
                        label = "rollingDigit",
                    ) { digit ->
                        Text(
                            text = digit.toString(),
                            style = mergedStyle,
                            color = color,
                            maxLines = maxLines,
                            softWrap = false,
                        )
                    }
                }
            } else {
                Text(
                    text = ch.toString(),
                    style = mergedStyle,
                    color = color,
                    maxLines = maxLines,
                    softWrap = false,
                )
            }
        }
    }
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
 * Android 13+ 原生 AGSL RuntimeShader 凝光追光效果，低版本自动降级径向渐变高光。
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
 * 弹窗/课程详情卡片的预测性返回容器：温和的纵向跟手下拉 + 微缩 + 透明渐隐，取消时使用 Miuix 临界阻尼弹簧复原。
 */
@Composable
fun PredictiveBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val nativeHaptics = rememberNativeHaptics()
    val density = LocalDensity.current
    val uiScope = rememberCoroutineScope()
    val progressAnim = remember { Animatable(0f) }
    var thresholdTicked by remember { mutableStateOf(false) }
    var recoveryJob by remember { mutableStateOf<Job?>(null) }
    val maxPullPx = with(density) { 96.dp.toPx() }
    val latestOnBack by rememberUpdatedState(onBack)

    DisposableEffect(Unit) {
        onDispose { recoveryJob?.cancel() }
    }

    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        recoveryJob?.cancel()
        progressAnim.stop()
        thresholdTicked = false
        try {
            progressFlow.collect { event ->
                val raw = event.progress.coerceIn(0f, 1f)
                progressAnim.snapTo(raw)
                if (!thresholdTicked && raw >= 0.25f) {
                    thresholdTicked = true
                    nativeHaptics.perform(HapticKind.GESTURE_THRESHOLD)
                } else if (thresholdTicked && raw < 0.16f) {
                    thresholdTicked = false
                }
            }
            thresholdTicked = false
            nativeHaptics.perform(HapticKind.CLICK)
            latestOnBack()
            recoveryJob = uiScope.launch {
                val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                if (scale > 0f) delay((SharedDetailMotion.Close.duration * scale).toLong())
                progressAnim.snapTo(0f)
            }
        } catch (_: CancellationException) {
            thresholdTicked = false
            recoveryJob = uiScope.launch {
                progressAnim.animateTo(0f, MiuixNavSpecs.settleSpring)
            }
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val raw = progressAnim.value.coerceIn(0f, 1f)
            if (raw > 0.001f) {
                transformOrigin = TransformOrigin(0.5f, 0.85f)
                translationY = raw * maxPullPx
                val s = 1f - raw * 0.045f
                scaleX = s
                scaleY = s
                alpha = 1f - raw * 0.22f
            } else {
                translationY = 0f
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
            }
        },
    ) {
        content()
    }
}

// Same smoothing time constant on 60, 90 and 120 Hz touch streams.
private fun velocityWeight(dtSeconds: Float) = 1f - exp(-dtSeconds / 0.024f)

/**
 * 1:1 复刻 `SukiSU-Nova` (`compose-miuix-ui/miuix` `miuix-nav`) 的全宽二级页容器：
 * - 单连续深度轴 `depth ∈ [0f, 1f]`（`1f` 完全落位，`0f` 滑出尾缘）
 * - 无缩放、无纵移、无描边：像素对齐全宽平移 + 仅移动时裁剪前导边物理圆角
 * - 底层同步驱动 `-25%` 视差与 `0.90f` 淡出 + 独立 `0.5f` 全屏暗遮罩
 * - 原子抓取锚点：动画途中再次边缘返回从当前位置无缝接管，防过冲速度下界零回弹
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
    val nativeHaptics = rememberNativeHaptics()
    val adaptive = LocalAdaptiveLayout.current
    val backdrop = LocalMiuixNavBackdrop.current
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    val displayCornerDp = if (lowPower) 0.dp else rememberDisplayCornerRadiusDp()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val uiScope = rememberCoroutineScope()
    val useTabletModal = adaptive.isTablet && !tabletFullWidth
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestVisible by rememberUpdatedState(visible)
    val ownerId = remember { Any() }

    val animatedDepth = remember { Animatable(if (visible) 1f else 0f) }
    var mounted by remember { mutableStateOf(visible) }
    var isGestureDismissing by remember { mutableStateOf(false) }
    var lastWidthPx by remember { mutableFloatStateOf(1080f) }
    var legacyDepth by remember { mutableStateOf<Float?>(null) }
    var transitionJob by remember { mutableStateOf<Job?>(null) }

    val leadingRoundedShape = remember(displayCornerDp, isRtl) {
        if (displayCornerDp > 0.5.dp) {
            RoundedCornerShape(
                topStart = displayCornerDp,
                bottomStart = displayCornerDp,
                topEnd = 0.dp,
                bottomEnd = 0.dp,
            )
        } else {
            RectangleShape
        }
    }

    LaunchedEffect(visible, useTabletModal) {
        legacyDepth = null
        if (useTabletModal) {
            backdrop?.clear(ownerId)
            return@LaunchedEffect
        }
        if (visible) {
            transitionJob?.cancel()
            isGestureDismissing = false
            mounted = true
            animatedDepth.animateTo(1f, MiuixNavSpecs.programmaticTween) {
                backdrop?.update(ownerId, value)
            }
            backdrop?.update(ownerId, 1f)
        } else if (mounted && !isGestureDismissing) {
            transitionJob?.cancel()
            animatedDepth.animateTo(0f, MiuixNavSpecs.closeTween) {
                backdrop?.update(ownerId, value)
            }
            backdrop?.clear(ownerId)
            mounted = false
        }
    }

    DisposableEffect(backdrop, ownerId) {
        onDispose {
            transitionJob?.cancel()
            backdrop?.clear(ownerId)
        }
    }

    PredictiveBackHandler(enabled = backEnabled) { progressFlow ->
        transitionJob?.cancel()
        legacyDepth = null
        isGestureDismissing = false
        animatedDepth.stop()
        val anchor = (1f - animatedDepth.value).coerceIn(0f, MiuixNavSpecs.MAX_FINGER_PROGRESS)
        var lastTotalProgress = anchor
        var lastEventNanos = 0L
        var velocityPerSec = 0f
        var thresholdTicked = false

        try {
            progressFlow.collect { event ->
                val totalProgress = miuixAnchoredProgress(anchor, event.progress)
                val depth = (1f - totalProgress).coerceIn(0f, 1f)
                val nowNanos = System.nanoTime()
                if (lastEventNanos > 0L) {
                    val dt = (nowNanos - lastEventNanos) / 1_000_000_000f
                    if (dt > 0.001f) {
                        val instVel = (totalProgress - lastTotalProgress) / dt
                        velocityPerSec = if (velocityPerSec == 0f) instVel else lerp(velocityPerSec, instVel, velocityWeight(dt))
                    }
                }
                lastEventNanos = nowNanos
                lastTotalProgress = totalProgress
                animatedDepth.snapTo(depth)
                backdrop?.update(ownerId, depth)
                if (!thresholdTicked && event.progress >= 0.25f) {
                    thresholdTicked = true
                    nativeHaptics.perform(HapticKind.GESTURE_THRESHOLD)
                } else if (thresholdTicked && event.progress < 0.16f) {
                    thresholdTicked = false
                }
            }
            thresholdTicked = false
            nativeHaptics.perform(HapticKind.CLICK)
            // Three-button / keyboard back has no progress samples. Let visible drive the normal exit.
            if (lastEventNanos == 0L) {
                latestOnDismiss()
                return@PredictiveBackHandler
            }
            if (useTabletModal) {
                latestOnDismiss()
                animatedDepth.snapTo(0f)
                backdrop?.clear(ownerId)
            } else {
                isGestureDismissing = true
                val remaining = animatedDepth.value.coerceAtLeast(0f)
                val initialVelocity = (-velocityPerSec).coerceAtLeast(miuixCommitVelocityFloor(remaining))
                latestOnDismiss()
                transitionJob = uiScope.launch {
                    animatedDepth.animateTo(
                        targetValue = 0f,
                        animationSpec = MiuixNavSpecs.settleSpring,
                        initialVelocity = initialVelocity,
                    ) {
                        backdrop?.update(ownerId, value)
                    }
                    isGestureDismissing = false
                    if (latestVisible) {
                        animatedDepth.animateTo(1f, MiuixNavSpecs.programmaticTween) {
                            backdrop?.update(ownerId, value)
                        }
                    } else {
                        backdrop?.clear(ownerId)
                        mounted = false
                    }
                }
            }
        } catch (_: CancellationException) {
            thresholdTicked = false
            isGestureDismissing = false
            transitionJob = uiScope.launch {
                animatedDepth.animateTo(1f, MiuixNavSpecs.settleSpring) {
                    backdrop?.update(ownerId, value)
                }
            }
        }
    }

    val roundedModalShape = remember { RoundedCornerShape(28.dp) }
    val legacyEdgeSwipeEnabled = enableEdgeSwipeBack && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    if (useTabletModal) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)) + scaleIn(
                initialScale = 0.94f,
                animationSpec = folmeSpring(damping = 0.8f, response = 0.3f),
            ),
            exit = fadeOut(tween(200)) + scaleOut(
                targetScale = 0.92f,
                animationSpec = tween(200),
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(Color.Black, alpha = 0.38f * animatedDepth.value.coerceIn(0.75f, 1f))
                    }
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
        }
    } else if (mounted) {
        // Read motion only while drawing. Rebuilding the page tree on every sample drops frames.
        Box(Modifier.fillMaxSize().drawBehind {
            val depth = legacyDepth ?: animatedDepth.value
            drawRect(Color.Black, alpha = MiuixNavSpecs.DIM_AMOUNT * depth.coerceIn(0f, 1f))
        }) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val w = size.width.coerceAtLeast(1f)
                        lastWidthPx = w
                        val liveFrame = computeMiuixSlideFrame(
                            depth = legacyDepth ?: animatedDepth.value,
                            widthPx = w,
                            rtl = isRtl,
                            dimAmount = MiuixNavSpecs.DIM_AMOUNT,
                        )
                        translationX = liveFrame.topTranslationX
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = 1f
                        if (liveFrame.clipLeadingCorners && displayCornerDp > 0.5.dp) {
                            shape = leadingRoundedShape
                            clip = true
                        } else {
                            clip = false
                        }
                        shadowElevation = 0f
                    },
            ) {
                content()
                if (legacyEdgeSwipeEnabled && backEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(24.dp)
                            .pointerInput(onDismiss, nativeHaptics, isRtl) {
                                var dragVel = 0f
                                var lastTime = 0L
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        transitionJob?.cancel()
                                        legacyDepth = animatedDepth.value
                                        transitionJob = uiScope.launch { animatedDepth.stop() }
                                        dragVel = 0f
                                        lastTime = System.nanoTime()
                                    },
                                    onHorizontalDrag = { _, dragAmount ->
                                        val w = lastWidthPx.coerceAtLeast(1f)
                                        val signed = if (isRtl) -dragAmount else dragAmount
                                        val deltaDepth = -signed / w
                                        val next = ((legacyDepth ?: animatedDepth.value) + deltaDepth).coerceIn(0f, 1f)
                                        val now = System.nanoTime()
                                        val dt = (now - lastTime) / 1_000_000_000f
                                        if (dt > 0.001f) {
                                            dragVel = lerp(dragVel, -deltaDepth / dt, velocityWeight(dt))
                                        }
                                        lastTime = now
                                        legacyDepth = next
                                        backdrop?.update(ownerId, next)
                                    },
                                    onDragEnd = {
                                        val depth = legacyDepth ?: animatedDepth.value
                                        val progress = 1f - depth
                                        val shouldPop = progress >= MiuixNavSpecs.COMMIT_POSITION_THRESHOLD ||
                                            dragVel >= MiuixNavSpecs.COMMIT_VELOCITY_THRESHOLD
                                        transitionJob = uiScope.launch {
                                            animatedDepth.snapTo(depth)
                                            legacyDepth = null
                                            if (shouldPop) {
                                                nativeHaptics.perform(HapticKind.CLICK)
                                                isGestureDismissing = true
                                                val rem = animatedDepth.value.coerceAtLeast(0f)
                                                val v0 = (-dragVel).coerceAtLeast(miuixCommitVelocityFloor(rem))
                                                latestOnDismiss()
                                                animatedDepth.animateTo(0f, MiuixNavSpecs.settleSpring, initialVelocity = v0) {
                                                    backdrop?.update(ownerId, value)
                                                }
                                                isGestureDismissing = false
                                                backdrop?.clear(ownerId)
                                                mounted = false
                                            } else {
                                                animatedDepth.animateTo(1f, MiuixNavSpecs.settleSpring) {
                                                    backdrop?.update(ownerId, value)
                                                }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        transitionJob = uiScope.launch {
                                            legacyDepth?.let { animatedDepth.snapTo(it) }
                                            legacyDepth = null
                                            animatedDepth.animateTo(1f, MiuixNavSpecs.settleSpring) {
                                                backdrop?.update(ownerId, value)
                                            }
                                        }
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
