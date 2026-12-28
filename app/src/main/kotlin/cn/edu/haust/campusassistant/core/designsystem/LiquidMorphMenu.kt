package cn.edu.haust.campusassistant.core.designsystem

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.itos.coui.shape.CouiShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * SleepDown 风格「按钮原地连续变形为毛玻璃浮层菜单」菜单项模型。
 */
data class LiquidMorphMenuItem(
    val label: String,
    val icon: ImageVector,
    val badge: String? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

private val morphRowShape = CouiShape(14.dp, 2.5f)

// 1:1 移植自 SleepDown-Schedule HomeMenuMotion.kt 的单调三次 Hermite 轮廓插值曲线：
// [ms, refWidth, refHeight, xTravel, yTravel, radiusX, radiusY]
private val MorphOpening = MorphContourTrack(
    floatArrayOf(0f, 100f, 36f, 0f, 0f, 18f, 18f),
    floatArrayOf(30f, 86f, 36f, .04f, .08f, 24f, 18f),
    floatArrayOf(55f, 96f, 52f, .18f, .28f, 28f, 24f),
    floatArrayOf(85f, 134f, 88f, .44f, .62f, 38f, 36f),
    floatArrayOf(125f, 188f, 124f, .74f, .96f, 44f, 42f),
    floatArrayOf(165f, 224f, 140f, .90f, 1.06f, 44f, 42f),
    floatArrayOf(210f, 246f, 146f, .99f, 1.05f, 42f, 42f),
    floatArrayOf(270f, 253f, 147f, 1.01f, 1.01f, 40f, 40f),
    floatArrayOf(360f, 250.5f, 146.2f, 1f, 1f, 40f, 40f),
    floatArrayOf(480f, 250f, 146f, 1f, 1f, 40f, 40f),
)

private val MorphClosing = MorphContourTrack(
    floatArrayOf(0f, 250f, 146f, 1f, 1f, 40f, 40f),
    floatArrayOf(30f, 236f, 142f, .93f, 1.04f, 44f, 44f),
    floatArrayOf(75f, 192f, 128f, .74f, .96f, 42f, 42f),
    floatArrayOf(125f, 138f, 98f, .46f, .68f, 36f, 34f),
    floatArrayOf(180f, 102f, 64f, .20f, .30f, 28f, 26f),
    floatArrayOf(240f, 96f, 42f, .04f, .06f, 21f, 20f),
    floatArrayOf(300f, 100f, 36f, 0f, 0f, 18f, 18f),
)

private const val MorphOpenMillis = 480
private const val MorphCloseMillis = 300

private fun smoothReveal(startMs: Float, endMs: Float, ms: Float): Float {
    val t = ((ms - startMs) / (endMs - startMs)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private class MorphContourTrack(private vararg val keys: FloatArray) {
    private val slopes = Array(keys.size) { i ->
        FloatArray(keys[i].size) { c ->
            if (i == 0 || i == keys.lastIndex) return@FloatArray 0f
            val before = keys[i][0] - keys[i - 1][0]
            val after = keys[i + 1][0] - keys[i][0]
            val a = (keys[i][c] - keys[i - 1][c]) / before
            val b = (keys[i + 1][c] - keys[i][c]) / after
            if (a * b <= 0f) 0f
            else 3f * (before + after) / ((2f * after + before) / a + (after + 2f * before) / b)
        }
    }

    fun segment(ms: Float): Int {
        var i = 0
        while (i < keys.lastIndex - 1 && keys[i + 1][0] < ms) i++
        return i
    }

    fun sample(ms: Float, i: Int, channel: Int): Float {
        val span = keys[i + 1][0] - keys[i][0]
        val t = ((ms - keys[i][0]) / span).coerceIn(0f, 1f)
        val value = lerp(keys[i][channel], keys[i + 1][channel], t * t * (3f - 2f * t))
        return value + span * t * (1f - t) * ((1f - t) * slopes[i][channel] - t * slopes[i + 1][channel])
    }
}

private enum class MorphSlot { MeasureMenu, MorphContainer }

/**
 * 1:1 对齐 SleepDown 右上角圆形毛玻璃「⋮」按钮连续形变菜单：
 * - 静止态为 42dp 圆形 LiquidGlass 按钮；
 * - 点击后以原圆形按钮几何尺寸（42dp×42dp, r=21dp）为起点，使用 SleepDown 同款单调三次 Hermite 轮廓曲线
 *   连续拉伸形变为圆角毛玻璃菜单卡片（不跳切、不生硬覆盖），同时原「⋮」图标与菜单条目在同一裁切轮廓内顺滑交叉淡入；
 * - 收起时反向按物理轮廓缩回至原圆形按钮位置。
 */
@Composable
fun LiquidMorphMenuButton(
    items: List<LiquidMorphMenuItem>,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.MoreVert,
    contentDescription: String = "更多操作",
    buttonSize: Dp = 42.dp,
    menuMinWidth: Dp = 200.dp,
    menuMaxWidth: Dp = 244.dp,
    badgeDot: Boolean = false,
) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var expanded by remember { mutableStateOf(false) }
    var popupVisible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(expanded) {
        if (expanded) {
            closing = false
            popupVisible = true
            val remaining = ((1f - progress.value).coerceIn(0f, 1f) * MorphOpenMillis).roundToInt().coerceAtLeast(1)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = remaining, easing = LinearEasing),
            )
        } else if (popupVisible) {
            closing = true
            val remaining = (progress.value.coerceIn(0f, 1f) * MorphCloseMillis).roundToInt().coerceAtLeast(1)
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = remaining, easing = LinearEasing),
            )
            popupVisible = false
            closing = false
        }
    }

    fun openMenu() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        expanded = true
    }

    fun closeMenu() {
        expanded = false
    }

    Box(modifier = modifier) {
        // 静止态圆形按钮：展开期间隐藏（由 Popup 内同一坐标起点的连续形变容器无缝接管）
        LiquidCircleButton(
            onClick = { if (expanded) closeMenu() else openMenu() },
            contentDescription = contentDescription,
            size = buttonSize,
            modifier = Modifier.graphicsLayer {
                alpha = if (popupVisible) 0f else 1f
            },
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.align(Alignment.Center).size(20.dp),
                tint = iris.ink,
            )
            if (badgeDot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(iris.iris),
                )
            }
        }

        if (popupVisible) {
            val edgeMarginPx = with(density) { 12.dp.roundToPx() }
            val buttonSizePx = with(density) { buttonSize.toPx() }
            val targetCornerPx = with(density) { 24.dp.toPx() }
            val positionProvider = remember(edgeMarginPx) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        val x = (anchorBounds.right - popupContentSize.width)
                            .coerceIn(edgeMarginPx, (windowSize.width - popupContentSize.width - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                        val y = anchorBounds.top
                            .coerceIn(edgeMarginPx, (windowSize.height - popupContentSize.height - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                        return IntOffset(x, y)
                    }
                }
            }

            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = ::closeMenu,
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true,
                    clippingEnabled = false,
                ),
            ) {
                val p = progress.value.coerceIn(0f, 1f)
                val ms = if (closing) (1f - p) * MorphCloseMillis else p * MorphOpenMillis
                val track = if (closing) MorphClosing else MorphOpening
                val seg = track.segment(ms)
                val wSample = track.sample(ms, seg, 1)
                val hSample = track.sample(ms, seg, 2)
                val sourceMix = if (closing) smoothReveal(0f, 240f, ms) else 1f - smoothReveal(0f, 45f, ms)
                val roundMix = if (closing) smoothReveal(130f, 270f, ms) else 1f - smoothReveal(0f, 85f, ms)

                val sourceAlpha = if (closing) smoothReveal(90f, 210f, ms) else (1f - ms / 65f).coerceIn(0f, 1f)
                val contentAlpha = if (closing) 1f - smoothReveal(0f, 130f, ms) else smoothReveal(35f, 155f, ms)
                val contentScale = if (closing) lerp(1f, 0.92f, smoothReveal(0f, 160f, ms))
                else lerp(0.92f, 1f, smoothReveal(35f, 220f, ms))

                val fillTop = if (dark) Color(0xE822222B) else Color(0xEBFFFFFF)
                val fillBottom = if (dark) Color(0xE4181820) else Color(0xE6F4F6FB)
                val rimBorder = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.94f)
                val outerStroke = if (dark) Color.Black.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.06f)

                SubcomposeLayout { constraints ->
                    val menuConstraints = Constraints(
                        minWidth = with(density) { menuMinWidth.roundToPx() },
                        maxWidth = with(density) { menuMaxWidth.roundToPx() },
                        minHeight = 0,
                        maxHeight = constraints.maxHeight,
                    )
                    val measuredMenu = subcompose(MorphSlot.MeasureMenu) {
                        MorphMenuContentColumn(
                            items = items,
                            dark = dark,
                            onSelectItem = { item ->
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                expanded = false
                                scope.launch { item.onClick() }
                            },
                        )
                    }.single().measure(menuConstraints)

                    val targetW = measuredMenu.width.toFloat().coerceAtLeast(buttonSizePx)
                    val targetH = measuredMenu.height.toFloat().coerceAtLeast(buttonSizePx)

                    val curW = when (p) {
                        0f -> buttonSizePx
                        1f -> targetW
                        else -> (wSample * lerp(targetW / 250f, buttonSizePx / 100f, sourceMix)).coerceIn(buttonSizePx * 0.85f, targetW * 1.04f)
                    }
                    val curH = when (p) {
                        0f -> buttonSizePx
                        1f -> targetH
                        else -> (hSample * lerp(targetH / 146f, buttonSizePx / 36f, sourceMix)).coerceIn(buttonSizePx * 0.88f, targetH * 1.04f)
                    }
                    val cornerPx = lerp(targetCornerPx, curH / 2f, roundMix).coerceAtMost(minOf(curW, curH) / 2f)
                    val cornerDp = with(density) { cornerPx.toDp() }
                    val curShape = RoundedCornerShape(cornerDp)

                    val morphPlaceable = subcompose(MorphSlot.MorphContainer) {
                        Box(
                            modifier = Modifier
                                .size(with(density) { curW.toDp() }, with(density) { curH.toDp() })
                                .shadow(
                                    elevation = lerp(8f, if (dark) 22f else 18f, p).dp,
                                    shape = curShape,
                                    ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.12f),
                                    spotColor = Color.Black.copy(alpha = if (dark) 0.58f else 0.16f),
                                )
                                .clip(curShape)
                                .background(Brush.verticalGradient(listOf(fillTop, fillBottom)), curShape)
                                .border(1.dp, rimBorder, curShape)
                                .border(0.5.dp, outerStroke, curShape),
                        ) {
                            // 原圆形按钮图标：与展开菜单共享同一几何容器，前 65ms 顺滑淡出
                            if (sourceAlpha > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(buttonSize)
                                        .graphicsLayer { alpha = sourceAlpha },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = iris.ink,
                                    )
                                }
                            }
                            // 菜单项内容：在形变容器内按轮廓自然裁切显现
                            if (contentAlpha > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = menuMinWidth, max = menuMaxWidth)
                                        .graphicsLayer {
                                            transformOrigin = TransformOrigin(1f, 0f)
                                            alpha = contentAlpha
                                            scaleX = contentScale
                                            scaleY = contentScale
                                        },
                                ) {
                                    MorphMenuContentColumn(
                                        items = items,
                                        dark = dark,
                                        onSelectItem = { item ->
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            expanded = false
                                            scope.launch { item.onClick() }
                                        },
                                    )
                                }
                            }
                        }
                    }.single().measure(Constraints.fixed(curW.roundToInt(), curH.roundToInt()))

                    val boxW = targetW.roundToInt()
                    val boxH = targetH.roundToInt()
                    layout(boxW, boxH) {
                        // 右上角精准锚定在原「⋮」按钮右上角，向左下连续生长
                        val offsetX = boxW - morphPlaceable.width
                        morphPlaceable.placeRelative(offsetX, 0)
                    }
                }
            }
        }
    }
}

@Composable
private fun MorphMenuContentColumn(
    items: List<LiquidMorphMenuItem>,
    dark: Boolean,
    onSelectItem: (LiquidMorphMenuItem) -> Unit,
) {
    val iris = IrisKeepsake.palette
    Column(
        modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEachIndexed { index, item ->
            if (item.dividerBefore && index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    thickness = 0.6.dp,
                    color = iris.ink.copy(alpha = if (dark) 0.10f else 0.07f),
                )
            }
            val tint = when {
                !item.enabled -> iris.grey.copy(alpha = 0.45f)
                item.destructive -> Color(0xFFFF453A)
                item.selected -> iris.iris
                else -> iris.ink
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(morphRowShape)
                    .background(
                        if (item.selected) iris.iris.copy(alpha = if (dark) 0.16f else 0.10f)
                        else Color.Transparent,
                    )
                    .clickable(
                        enabled = item.enabled,
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelectItem(item) }
                    .heightIn(min = 46.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = tint,
                )
                Text(
                    text = item.label,
                    modifier = Modifier.weight(1f),
                    fontSize = 15.sp,
                    fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!item.badge.isNullOrBlank()) {
                    Text(
                        text = item.badge,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tint.copy(alpha = if (dark) 0.16f else 0.09f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                        maxLines = 1,
                    )
                } else if (item.selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = iris.iris,
                    )
                }
            }
        }
    }
}
