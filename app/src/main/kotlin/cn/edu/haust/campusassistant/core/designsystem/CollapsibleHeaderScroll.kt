package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 计算 `LazyColumn` 的归一化标题折叠进度（0f = 完全展开，1f = 完全折叠）。
 * 纯函数便于 JVM 单元测试。
 */
fun computeLazyListCollapseProgress(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    collapseRangePx: Float,
): Float {
    if (collapseRangePx <= 0f) return 0f
    if (firstVisibleItemIndex > 0) return 1f
    return (firstVisibleItemScrollOffset.toFloat() / collapseRangePx).coerceIn(0f, 1f)
}

/**
 * 计算普通 `ScrollState` 的归一化标题折叠进度（0f..1f）。
 */
fun computeScrollCollapseProgress(
    scrollOffsetPx: Int,
    collapseRangePx: Float,
): Float {
    if (collapseRangePx <= 0f) return 0f
    return (scrollOffsetPx.toFloat() / collapseRangePx).coerceIn(0f, 1f)
}

@Composable
fun rememberLazyListCollapseProgress(
    listState: LazyListState,
    collapseRange: Dp = 64.dp,
): State<Float> {
    val rangePx = with(LocalDensity.current) { collapseRange.toPx() }
    return remember(listState, rangePx) {
        derivedStateOf {
            computeLazyListCollapseProgress(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                collapseRangePx = rangePx,
            )
        }
    }
}

@Composable
fun rememberScrollCollapseProgress(
    scrollState: ScrollState,
    collapseRange: Dp = 64.dp,
): State<Float> {
    val rangePx = with(LocalDensity.current) { collapseRange.toPx() }
    return remember(scrollState, rangePx) {
        derivedStateOf {
            computeScrollCollapseProgress(
                scrollOffsetPx = scrollState.value,
                collapseRangePx = rangePx,
            )
        }
    }
}

/**
 * 供宿主 Shell（Codex 负责的 `MainShellScreen` 底栏/侧栏）读取当前页面滚动折叠进度的轻量状态容器。
 * 不消费任何滚动距离，也不引起列表顶部跳位。
 */
@Stable
class NavChromeCollapseState {
    var progress: Float by mutableFloatStateOf(0f)
        private set

    fun update(value: Float) {
        progress = value.coerceIn(0f, 1f)
    }

    fun reset() {
        progress = 0f
    }
}

val LocalNavChromeCollapse = staticCompositionLocalOf<NavChromeCollapseState?> { null }

/**
 * 将当前页面的折叠进度被动同步到宿主 `LocalNavChromeCollapse`；页面销毁时自动归零。
 */
@Composable
fun BindNavChromeCollapse(progress: () -> Float) {
    val host = LocalNavChromeCollapse.current ?: return
    val currentProgress by rememberUpdatedState(progress)
    LaunchedEffect(host) {
        snapshotFlow { currentProgress() }.collect { value ->
            host.update(value)
        }
    }
    DisposableEffect(host) {
        onDispose { host.reset() }
    }
}
