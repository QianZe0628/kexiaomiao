package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min

/**
 * 轻柔自然的 SleepDown 切页动效规格：
 * - 页面主曲线：360ms CubicBezier(0.22, 0.72, 0.20, 1.0)
 * - 仅对「新进入页面」施加 5 段 × 14ms 轻柔弹性落位（离开页保持 0 偏移整体干净滑出）
 * - 无论跨 1 页还是跨 4 页均归一化为 0→1 单次弹性弧线，避免夸张撕裂与硬截断
 */
object SleepDownTabMotionSpec {
    const val FollowGroups = 5
    const val FollowDelayMillis = 14L
    val PageEasing = CubicBezierEasing(0.22f, 0.72f, 0.20f, 1f)
    val pageTween = tween<Float>(360, easing = PageEasing)
    val followerSpring = spring<Float>(
        dampingRatio = 0.82f,
        stiffness = 340f,
        visibilityThreshold = 0.001f,
    )

    fun smoothSeam(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }
}

@Stable
class TabSwitchWaveMotion(initialPage: Int) {
    private val tracks = List(SleepDownTabMotionSpec.FollowGroups) { mutableFloatStateOf(1f) }
    var running by mutableStateOf(false)
        private set
    var activeTargetPage by mutableIntStateOf(initialPage)
        private set
    private var previousPage = initialPage
    private var travelSign by mutableFloatStateOf(1f)

    fun snapTo(page: Int) {
        tracks.forEach { it.floatValue = 1f }
        previousPage = page
        activeTargetPage = page
        running = false
    }

    /**
     * Returns subtle horizontal settle offset in dp-equivalent fraction (0 = settled)
     * ONLY for the incoming target page; outgoing pages stay at 0 so they slide away intact.
     */
    fun incomingOffsetPx(pageIndex: Int, group: Int, maxTravelPx: Float): Float {
        if (!running || pageIndex != activeTargetPage) return 0f
        val idx = group.coerceIn(0, SleepDownTabMotionSpec.FollowGroups - 1)
        val remaining = 1f - tracks[idx].floatValue
        return travelSign * maxTravelPx * remaining
    }

    suspend fun animateTo(targetPage: Int) {
        if (targetPage == previousPage) {
            snapTo(targetPage)
            return
        }
        val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (durationScale <= 0f) {
            snapTo(targetPage)
            return
        }
        travelSign = if (targetPage > previousPage) 1f else -1f
        previousPage = targetPage
        activeTargetPage = targetPage
        tracks.forEach { it.floatValue = 0f }

        val followers = List(SleepDownTabMotionSpec.FollowGroups) {
            TargetBasedAnimation(
                animationSpec = SleepDownTabMotionSpec.followerSpring,
                typeConverter = Float.VectorConverter,
                initialValue = 0f,
                targetValue = 1f,
            )
        }
        running = true
        var playTime = 0L
        var previousTime = withFrameNanos { it }
        while (true) {
            val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            if (scale <= 0f) break
            var complete = true
            followers.forEachIndexed { group, anim ->
                val delayNs = group * SleepDownTabMotionSpec.FollowDelayMillis * 1_000_000L
                val time = (playTime - delayNs).coerceAtLeast(0L)
                val done = playTime >= delayNs && anim.isFinishedFromNanos(time)
                tracks[group].floatValue = if (playTime < delayNs) 0f else anim.getValueFromNanos(time)
                complete = complete && done
            }
            if (complete) break
            val now = withFrameNanos { it }
            playTime += ((now - previousTime) / scale).toLong()
            previousTime = now
        }
        snapTo(targetPage)
    }
}

@Composable
fun rememberTabSwitchWaveMotion(
    initialPage: Int,
): TabSwitchWaveMotion = remember { TabSwitchWaveMotion(initialPage) }

internal class TabSwitchWaveScope(
    val motion: TabSwitchWaveMotion,
    val pagerPosition: () -> Float,
    val pageWidth: State<Int>,
    val direction: Float,
)

internal val LocalTabSwitchWave = staticCompositionLocalOf<TabSwitchWaveScope?> { null }
internal val LocalTabSwitchPageIndex = staticCompositionLocalOf { -1 }

private val cachedSeamShapes = Array(9) { step ->
    if (step == 0) RectangleShape else RoundedCornerShape((step * 4).dp)
}

/**
 * 1:1 SleepDown 移动圆角接缝：在切页滑动期间自动给页面套上 32dp 动态圆角，静止时不裁切零开销。
 * 首页（pageIndex == 0）含 WebGL 3D 地图 WebView，跳过整页圆角裁切以避免离屏纹理重绘掉帧。
 */
fun Modifier.tabSwitchPaneSeam(
    pagerPosition: () -> Float,
    pageIndex: Int,
): Modifier = if (pageIndex == 0) this else graphicsLayer {
    val dist = abs(pagerPosition() - pageIndex)
    val moving = dist > 0.005f && dist < 1.995f
    if (moving) {
        val edge = min(dist % 1f, 1f - (dist % 1f))
        val cornerFraction = SleepDownTabMotionSpec.smoothSeam((edge / 0.10f).coerceIn(0f, 1f))
        val bucket = (cornerFraction * 8f).toInt().coerceIn(0, 8)
        clip = bucket > 0
        shape = cachedSeamShapes[bucket]
    } else {
        clip = false
        shape = RectangleShape
    }
}

/**
 * 轻柔自然的纵向 5 段错峰落位：仅作用于新进入页面，最大位移 24dp，绘制期零重组。
 */
@Composable
fun Modifier.tabSwitchGroup(): Modifier {
    val wave = LocalTabSwitchWave.current ?: return this
    val pageIndex = LocalTabSwitchPageIndex.current
    if (pageIndex < 0) return this
    val band = remember { mutableIntStateOf(-1) }
    return this
        .onGloballyPositioned { coords ->
            if (band.intValue < 0 || !wave.motion.running) {
                val rootH = coords.findRootCoordinates().size.height.coerceAtLeast(1)
                val topY = coords.localToRoot(Offset.Zero).y
                val frac = (topY / rootH.toFloat()).coerceIn(0f, 1f)
                band.intValue = (frac * SleepDownTabMotionSpec.FollowGroups)
                    .toInt()
                    .coerceIn(0, SleepDownTabMotionSpec.FollowGroups - 1)
            }
        }
        .graphicsLayer {
            val motion = wave.motion
            if (!motion.running || band.intValue < 0 || pageIndex != motion.activeTargetPage) {
                translationX = 0f
            } else {
                val maxTravelPx = 24.dp.toPx()
                translationX = wave.direction * motion.incomingOffsetPx(pageIndex, band.intValue, maxTravelPx)
            }
            clip = false
        }
}
