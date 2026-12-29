package cn.edu.haust.campusassistant.core.designsystem

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

/** Measure the menu once. The reveal is a draw-time clip, not a second tree of menu actions. */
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var expanded by remember { mutableStateOf(false) }
    var popupVisible by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (expanded) {
            popupVisible = true
            progress.animateTo(1f, SleepDownMotionSpecs.spatialSpring)
        } else if (popupVisible) {
            progress.animateTo(0f, tween(195, easing = SleepDownMotionSpecs.detailEasing))
            popupVisible = false
        }
    }

    fun openMenu() {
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
                        val x = (if (layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - popupContentSize.width)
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
                val surface = if (dark) iris.chipGround else iris.card
                Box(
                    Modifier.widthIn(min = menuMinWidth, max = menuMaxWidth)
                        .drawWithCache {
                            val outline = Path()
                            val stroke = Stroke(0.5.dp.toPx().coerceAtLeast(1f))
                            val topRim = Brush.verticalGradient(listOf(
                                Color.White.copy(alpha = if (dark) 0.20f else 0.92f), iris.hairline,
                            ))
                            onDrawWithContent {
                                val p = progress.value.coerceIn(0f, 1f)
                                val w = lerp(buttonSizePx, size.width, p)
                                val h = lerp(buttonSizePx, size.height, p)
                                val radius = lerp(buttonSizePx / 2f, targetCornerPx, p)
                                val left = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width - w
                                outline.rewind()
                                outline.addRoundRect(RoundRect(left, 0f, left + w, h, CornerRadius(radius)))
                                drawPath(outline, surface)
                                clipPath(outline) { this@onDrawWithContent.drawContent() }
                                drawPath(outline, topRim, style = stroke)
                            }
                        },
                ) {
                    Box(
                        Modifier.graphicsLayer {
                            val p = progress.value
                            transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 0f)
                            alpha = ((p - 0.28f) / 0.60f).coerceIn(0f, 1f)
                            scaleX = 0.94f + 0.06f * p
                            scaleY = scaleX
                        }.verticalScroll(rememberScrollState()),
                    ) {
                        MorphMenuContentColumn(items, dark) { item ->
                            if (expanded) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                expanded = false
                                item.onClick()
                            }
                        }
                    }
                    Icon(
                        icon, null, tint = iris.ink,
                        modifier = Modifier.align(Alignment.TopEnd).size(buttonSize)
                            .padding(((buttonSize - 20.dp) / 2f).coerceAtLeast(0.dp))
                            .graphicsLayer { alpha = (1f - progress.value * 3f).coerceIn(0f, 1f) },
                    )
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
                item.destructive -> iris.hueRose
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
