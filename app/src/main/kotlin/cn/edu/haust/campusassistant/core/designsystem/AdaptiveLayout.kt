package cn.edu.haust.campusassistant.core.designsystem

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class DevicePerformanceTier {
    HIGH,
    LOW_END,
}

/**
 * 自动识别低端机 / 低内存 / 低版本系统 / 系统省电模式，
 * 用于在用户未手动强制开启高画质时默认启用轻量顺滑渲染，兼顾 120Hz 旗舰机与低端机体验。
 */
fun detectDevicePerformanceTier(context: Context): DevicePerformanceTier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return DevicePerformanceTier.LOW_END
    }
    val appCtx = context.applicationContext
    val am = runCatching { appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
    if (am != null) {
        if (am.isLowRamDevice) return DevicePerformanceTier.LOW_END
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(memInfo) }
        val totalBytes = memInfo.totalMem
        // 低于 5.5 GB 总内存视为低/中低端设备，默认轻量顺滑渲染
        if (totalBytes in 1L until 5_500_000_000L) return DevicePerformanceTier.LOW_END
    }
    val pm = runCatching { appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
    if (pm?.isPowerSaveMode == true) return DevicePerformanceTier.LOW_END
    return DevicePerformanceTier.HIGH
}

enum class SideRailPosition(val key: String, val label: String) {
    LEFT("left", "左侧（左手）"),
    RIGHT("right", "右侧（右手）");

    companion object {
        fun fromKey(raw: String?): SideRailPosition =
            entries.firstOrNull { it.key == raw } ?: LEFT
    }
}

@Immutable
data class AdaptiveLayoutSpec(
    val widthDp: Int = 390,
    val heightDp: Int = 844,
    val isTablet: Boolean = false,
    val isExpanded: Boolean = false,
    val sideRailWidth: Dp = 74.dp,
    val sideRailStartMargin: Dp = 10.dp,
    val sideRailPosition: SideRailPosition = SideRailPosition.LEFT,
    val sideRailCollapsed: Boolean = false,
) {
    /** 平板模式下，悬浮液态玻璃侧边栏展开时占据的安全边留白 */
    val sideRailInset: Dp get() = if (isTablet) sideRailWidth + sideRailStartMargin + 12.dp else 0.dp

    /** 考虑左/右手与自动收起后的实际左侧安全避让 */
    val contentStartInset: Dp get() = when {
        !isTablet -> 0.dp
        sideRailPosition == SideRailPosition.LEFT && !sideRailCollapsed -> sideRailInset
        else -> 0.dp
    }

    /** 考虑左/右手与自动收起后的实际右侧安全避让 */
    val contentEndInset: Dp get() = when {
        !isTablet -> 0.dp
        sideRailPosition == SideRailPosition.RIGHT && !sideRailCollapsed -> sideRailInset
        else -> 0.dp
    }

    /** 宽屏下居中内容区的最大舒适阅读宽度 */
    val contentMaxWidth: Dp get() = when {
        isExpanded -> 880.dp
        isTablet -> 720.dp
        else -> Dp.Unspecified
    }
}

val LocalAdaptiveLayout = staticCompositionLocalOf { AdaptiveLayoutSpec() }

@Composable
fun rememberAdaptiveLayoutSpec(
    sideRailPosition: SideRailPosition = SideRailPosition.LEFT,
    sideRailCollapsed: Boolean = false,
): AdaptiveLayoutSpec {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    val heightDp = config.screenHeightDp
    return remember(widthDp, heightDp, sideRailPosition, sideRailCollapsed) {
        AdaptiveLayoutSpec(
            widthDp = widthDp,
            heightDp = heightDp,
            isTablet = widthDp >= 600,
            isExpanded = widthDp >= 840,
            sideRailPosition = sideRailPosition,
            sideRailCollapsed = sideRailCollapsed,
        )
    }
}
