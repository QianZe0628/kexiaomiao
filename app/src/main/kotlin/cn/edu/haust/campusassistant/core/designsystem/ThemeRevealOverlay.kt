package cn.edu.haust.campusassistant.core.designsystem

import android.graphics.Bitmap
import android.os.Build
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 计算从点击触点扩散到容器四个角中最远一角的欧氏距离（保证 100% 覆盖整屏）。
 */
fun computeFarthestCornerRadius(origin: Offset, width: Float, height: Float): Float {
    val w = width.coerceAtLeast(1f)
    val h = height.coerceAtLeast(1f)
    val ox = origin.x.coerceIn(0f, w)
    val oy = origin.y.coerceIn(0f, h)
    val dTopLeft = hypot(ox, oy)
    val dTopRight = hypot(w - ox, oy)
    val dBottomLeft = hypot(ox, h - oy)
    val dBottomRight = hypot(w - ox, h - oy)
    return maxOf(dTopLeft, dTopRight, dBottomLeft, dBottomRight)
}

private fun captureViewFallbackBitmap(view: View, width: Int, height: Int): ImageBitmap? {
    val w = width.coerceIn(1, 2048)
    val h = height.coerceIn(1, 2048)
    return try {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        view.draw(canvas)
        bmp.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

internal data class ThemeRevealRequest(
    val seq: Int,
    val originInScreenPx: Offset,
    val targetDark: Boolean,
    val applyTheme: () -> Unit,
)

/**
 * 深浅色主题圆形扩散控制器：
 * - 单实例应用树，绝不重复挂载两个完整应用；
 * - 冷启动、跟随系统自动切换或缺少触点时直接平稳切换，不触发额外圆形扩散；
 * - 切换途中再次点击时安全取消上一次扩散并从最新画面继续。
 */
@Stable
class ThemeRevealController {
    var currentDarkTheme: Boolean = false
        internal set
    var systemDark: Boolean = false
        internal set
    private var nextSeq = 0
    internal var pendingRequest by mutableStateOf<ThemeRevealRequest?>(null)
        private set

    fun syncThemeState(darkTheme: Boolean, systemDark: Boolean) {
        this.currentDarkTheme = darkTheme
        this.systemDark = systemDark
    }

    fun requestThemeModeChange(
        targetMode: String,
        originInScreenPx: Offset?,
        applyTheme: () -> Unit,
    ) {
        val nextDark = resolveDarkTheme(targetMode, systemDark)
        requestDarkToggle(nextDark, originInScreenPx, applyTheme)
    }

    fun requestDarkToggle(
        nextDark: Boolean,
        originInScreenPx: Offset?,
        applyTheme: () -> Unit,
    ) {
        if (originInScreenPx == null || nextDark == currentDarkTheme) {
            applyTheme()
            return
        }
        nextSeq += 1
        pendingRequest = ThemeRevealRequest(
            seq = nextSeq,
            originInScreenPx = originInScreenPx,
            targetDark = nextDark,
            applyTheme = applyTheme,
        )
    }

    internal fun consumeRequest(seq: Int) {
        if (pendingRequest?.seq == seq) pendingRequest = null
    }
}

val LocalThemeRevealController = staticCompositionLocalOf<ThemeRevealController?> { null }

/**
 * 单层应用树主题圆形扩散宿主：
 * 切换瞬间先将旧主题画面抓拍到临时 `GraphicsLayer -> ImageBitmap`，再切换真实主题，
 * 最后用反裁切（`ClipOp.Difference`）圆形揭示层露出底层已切换的新主题实时界面；
 * 保留导航栈、滚动位置、输入草稿、动态取色和系统栏对比度。
 */
@Composable
fun ThemeRevealHost(
    darkTheme: Boolean,
    systemDark: Boolean,
    controller: ThemeRevealController = remember { ThemeRevealController() },
    modifier: Modifier = Modifier,
    durationMillis: Int = 460,
    content: @Composable () -> Unit,
) {
    controller.syncThemeState(darkTheme, systemDark)
    val latestDark by rememberUpdatedState(darkTheme)
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    val view = LocalView.current
    val captureLayer = rememberGraphicsLayer()

    var hostSize by remember { mutableStateOf(IntSize.Zero) }
    var hostRootOffset by remember { mutableStateOf(Offset.Zero) }
    var pendingCaptureSignal by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    var frozenOldFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    var activeOriginLocal by remember { mutableStateOf(Offset.Zero) }
    var activeTargetDark by remember { mutableStateOf(darkTheme) }
    val revealFraction = remember { Animatable(1f) }
    val clipPath = remember { Path() }
    val locationBuffer = remember { IntArray(2) }

    val request = controller.pendingRequest

    // Clear temporary bitmap immediately if window size changes mid-reveal
    LaunchedEffect(hostSize) {
        if (frozenOldFrame != null) {
            frozenOldFrame = null
            revealFraction.snapTo(1f)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            frozenOldFrame = null
            pendingCaptureSignal?.cancel()
            pendingCaptureSignal = null
        }
    }

    LaunchedEffect(request?.seq) {
        val req = request ?: return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f || lowPower || hostSize.width <= 0 || hostSize.height <= 0) {
            req.applyTheme()
            controller.consumeRequest(req.seq)
            frozenOldFrame = null
            revealFraction.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            val prevDark = latestDark
            // Convert screen coordinates into host-local coordinates
            view.getLocationOnScreen(locationBuffer)
            val localOrigin = Offset(
                x = req.originInScreenPx.x - locationBuffer[0] - hostRootOffset.x,
                y = req.originInScreenPx.y - locationBuffer[1] - hostRootOffset.y,
            )
            activeOriginLocal = Offset(
                x = localOrigin.x.coerceIn(0f, hostSize.width.toFloat()),
                y = localOrigin.y.coerceIn(0f, hostSize.height.toFloat()),
            )
            activeTargetDark = req.targetDark

            // Capture current rendered theme frame exactly once (no state mutation inside draw phase).
            // Use software fallback on Robolectric / non-hardware-accelerated views to avoid ImageReader stalls.
            val useHardwareLayerCapture = view.isHardwareAccelerated &&
                !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

            val bitmap = if (useHardwareLayerCapture) {
                val signal = CompletableDeferred<Unit>()
                pendingCaptureSignal = signal
                view.invalidate()
                val capturedReady = withTimeoutOrNull(120L) {
                    withFrameNanos { }
                    signal.await()
                    true
                } ?: false
                pendingCaptureSignal = null

                val gpuBitmap = if (capturedReady) {
                    withTimeoutOrNull(180L) {
                        try {
                            captureLayer.toImageBitmap()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        }
                    }
                } else null
                gpuBitmap ?: captureViewFallbackBitmap(view, hostSize.width, hostSize.height)
            } else {
                captureViewFallbackBitmap(view, hostSize.width, hostSize.height)
            }

            if (bitmap == null) {
                req.applyTheme()
                controller.consumeRequest(req.seq)
                frozenOldFrame = null
                revealFraction.snapTo(1f)
                return@LaunchedEffect
            }

            // Show frozen old frame above live content, then flip live theme underneath
            frozenOldFrame = bitmap
            revealFraction.snapTo(0f)
            req.applyTheme()
            withTimeoutOrNull(260L) {
                snapshotFlow { latestDark }.first { it != prevDark }
            }
            revealFraction.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = durationMillis,
                    easing = CubicBezierEasing(0.25f, 0f, 0.20f, 1f),
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            pendingCaptureSignal?.cancel()
            pendingCaptureSignal = null
            frozenOldFrame = null
            controller.consumeRequest(req.seq)
        }
    }

    CompositionLocalProvider(LocalThemeRevealController provides controller) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onSizeChanged { hostSize = it }
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) hostRootOffset = coords.positionInRoot()
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val signal = pendingCaptureSignal
                        if (signal != null) {
                            try {
                                captureLayer.record { this@drawWithContent.drawContent() }
                                drawLayer(captureLayer)
                            } finally {
                                signal.complete(Unit)
                            }
                        } else {
                            drawContent()
                        }
                    },
            ) {
                content()
            }

            val oldFrame = frozenOldFrame
            if (oldFrame != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val p = revealFraction.value.coerceIn(0f, 1f)
                    val maxRadius = computeFarthestCornerRadius(activeOriginLocal, size.width, size.height)
                    val currentRadius = (maxRadius * p).coerceAtLeast(0.5f)
                    clipPath.reset()
                    clipPath.addOval(
                        Rect(
                            left = activeOriginLocal.x - currentRadius,
                            top = activeOriginLocal.y - currentRadius,
                            right = activeOriginLocal.x + currentRadius,
                            bottom = activeOriginLocal.y + currentRadius,
                        ),
                    )
                    clipPath(clipPath, ClipOp.Difference) {
                        drawImage(oldFrame)
                    }
                    // Subtle luminous wave rim along the expanding edge
                    if (p in 0.02f..0.98f) {
                        val rimColor = if (activeTargetDark) {
                            Color(0xFF9FB8FF).copy(alpha = (1f - p) * 0.45f)
                        } else {
                            Color.White.copy(alpha = (1f - p) * 0.65f)
                        }
                        drawCircle(
                            color = rimColor,
                            radius = currentRadius,
                            center = activeOriginLocal,
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}
