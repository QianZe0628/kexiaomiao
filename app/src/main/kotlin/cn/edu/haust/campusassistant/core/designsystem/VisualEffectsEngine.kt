package cn.edu.haust.campusassistant.core.designsystem

import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiShape
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.effect
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/**
 * 1:1 对标 SleepDown-Schedule 的双视效引擎模式：
 * - [LIQUID_GLASS]：高折射水晶液态玻璃（2.2dp 低模糊 + 40dp 胶囊柱面折射 + AGSL 定向边缘高光）
 * - [COUI_GLOW]：ColorOS/COUI 凝光流光材质（Kawase 模糊 + AGSL 背景感知流光轮廓）
 * - [LOW_POWER]：低功耗纯净模式（关闭实时背景采样与着色器，保留超椭圆与弹簧物理）
 */
enum class VisualEffectMode(
    val key: String,
    val title: String,
    val subtitle: String,
) {
    LIQUID_GLASS("liquid", "液态玻璃", "水晶折射 · 灵动水滴"),
    COUI_GLOW("glow", "凝光流光", "柔和毛玻璃 · 轮廓微光"),
    LOW_POWER("low_power", "低功耗", "纯净省电 · 保留弹簧动效");

    companion object {
        fun fromKey(key: String?): VisualEffectMode =
            entries.firstOrNull { it.key == key } ?: LIQUID_GLASS
    }
}

val LocalVisualEffectMode = staticCompositionLocalOf { VisualEffectMode.LIQUID_GLASS }

/**
 * 1:1 校准自 SleepDown-Schedule `HomeChromeTokens.kt` & `GlassOptics.kt` 的光学参数。
 */
object LiquidOpticalTokens {
    val DockHeight = 56.dp
    val DockIndicatorHeight = 48.dp
    val DockBlur = 2.2.dp
    val DockLensHeight = 10.dp
    val DockLensAmount = 40.dp
    val DockIndicatorLensHeight = 12.dp
    val DockIndicatorLensAmount = 17.dp
    val PressExpansion = 14.dp

    val PillBlur = DockBlur
    val PillLensHeight = 10.dp
    val PillLensAmount = DockLensAmount

    val CardShape = CouiShape(24.dp, 2.5f)
    val TileShape = CouiShape(20.dp, 2.5f)
    val SheetShape = CouiShape(30.dp, 2.5f)

    fun chromeFill(dark: Boolean): Color =
        (if (dark) Color(0xFF1C1C22) else Color(0xFFF5F5F5))
            .copy(alpha = if (dark) 0.72f else 0.76f)

    /** 1:1 SleepDown resting pill: 6% black on light frosted white, 14% white on OLED dark glass. */
    fun dockIndicatorFill(dark: Boolean): Color =
        if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)

    fun segmentFill(dark: Boolean): Color = if (dark) Color(0xFF393942) else Color.White

    fun glowSurfaceFill(dark: Boolean): Color =
        (if (dark) Color(0xFF1C1C22) else Color(0xFFF8F8FC))
            .copy(alpha = if (dark) 0.78f else 0.76f)

    fun chromeShadow(dark: Boolean): Shadow = if (dark) {
        Shadow(radius = 7.dp, offset = DpOffset(0.dp, 4.dp), color = Color(0x26000000))
    } else {
        Shadow(radius = 7.dp, offset = DpOffset(0.dp, 2.5.dp), color = Color(0x16000000))
    }

    fun chromeHighlight(dark: Boolean): Highlight = if (dark) {
        Highlight.Default.copy(alpha = 0.18f)
    } else {
        Highlight.Default.copy(alpha = 0.22f)
    }

    fun supportsLiquidGlass(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    fun supportsCouiGlow(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

/**
 * 1:1 移植自 SleepDown-Schedule `GlassOptics.kt` 的单遍 AGSL 光学折射与定向高光着色器：
 * 集成胶囊柱面折光（Longitudinal Crown Profile）、Dock 级光学亮度偏移、1.5x 色彩饱和度增强、
 * 升起透镜缩放牵引（Zoom Pull）及 iOS 26 定向顶/底高光边缘线。
 */
internal fun BackdropEffectScope.sleepDownGlassOptics(
    dark: Boolean,
    tier: Float,
    tint: Color,
    lensHeight: Dp,
    lensAmount: Dp,
    rimAlpha: Float,
    rimWidth: Dp = 0.5.dp,
    rimTopRatio: Float = 1f,
    rimInnerGlow: Float = if (dark) 0.04f else 0.095f,
    saturation: Float = if (tier > 2.5f) 1.5f else 1f,
    zoomX: Float = 1f,
    zoomY: Float = 1f,
    dispersion: Float = 0f,
    cornerRadius: Dp? = null,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val minDim = size.minDimension
    if (minDim < 12f) return
    val rPx = (cornerRadius?.toPx() ?: (minDim * 0.5f)).coerceAtMost(minDim * 0.5f)
    val band = lensHeight.toPx().coerceIn(0f, minDim * 0.45f)
    val amount = lensAmount.toPx().coerceAtLeast(0f)
    val safeZoomX = zoomX.coerceAtLeast(0.05f)
    val safeZoomY = zoomY.coerceAtLeast(0.05f)
    val zoomMargin = maxOf(
        if (safeZoomX < 1f) size.width * 0.5f * (1f / safeZoomX - 1f) else 0f,
        if (safeZoomY < 1f) size.height * 0.5f * (1f / safeZoomY - 1f) else 0f,
    )
    padding = maxOf((padding - band).coerceAtLeast(0f), zoomMargin)
    val shader = obtainRuntimeShader("kxm-sleepdown-glass-optics-v2", SleepDownGlassOpticsShader)
    shader.setFloatUniform("halfSize", size.width * 0.5f, size.height * 0.5f)
    shader.setFloatUniform("origin", padding, padding)
    shader.setFloatUniform("corners", rPx, rPx, rPx, rPx)
    shader.setFloatUniform("lens", if (amount > 0.1f) band else 0f, amount)
    shader.setFloatUniform("zoom", safeZoomX, safeZoomY)
    shader.setFloatUniform("dark", if (dark) 1f else 0f)
    shader.setFloatUniform("tier", tier)
    shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
    shader.setFloatUniform("saturation", saturation)
    shader.setFloatUniform("dispersion", dispersion.coerceIn(0f, 1f))
    shader.setFloatUniform("rim", rimAlpha.coerceIn(0f, 1f), rimWidth.toPx(), rimTopRatio, rimInnerGlow.coerceIn(0f, 1f))
    effect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
}

private const val SleepDownGlassOpticsShader = """
uniform shader content;
uniform float2 halfSize;
uniform float2 origin;
uniform float2 lens;
uniform float2 zoom;
uniform float4 corners;
uniform float4 tint;
uniform float4 rim;
uniform float dark;
uniform float tier;
uniform float saturation;
uniform float dispersion;

float3 luminanceShift(float3 c, float target, float strength) {
    float delta = target - dot(c, float3(.3, .59, .11));
    return mix(c, clamp(c + delta, 0., 1.), strength);
}

float3 materialColor(float3 c) {
    if (tier <= .0) return c;
    bool container = tier > 1.5 && tier < 2.5;
    bool dock = tier > 2.5;
    if (container) c = luminanceShift(c, dark > .5 ? .26 : .94, dark > .5 ? .30 : .54);
    if (dark > .5) {
        float k = container ? .16 : .8;
        float3 w = container ? smoothstep(float3(.45), float3(.55), c) : step(float3(.5), c);
        float3 overlay = mix(k * c, 1. - (2. - k) * (1. - c), w);
        c = mix(c, clamp(overlay, 0., 1.), (dock || container) ? .34 : .30);
        return container ? c : luminanceShift(c, .15, dock ? .45 : .42);
    }
    float divisor = container ? .60 : (dock ? .54 : .58);
    c = mix(c, min(c / divisor, float3(1.)), container ? .24 : (dock ? .42 : .36));
    if (container) return mix(c, float3(.985), .20);
    return mix(luminanceShift(c, .95, dock ? .58 : .52), float3(.98), dock ? .18 : .14);
}

float lineProfile(float depth, float width) {
    return pow(1. - smoothstep(.2 * width, width, depth), 3.6);
}

float3 illuminate(float3 base, float3 raw, float2 p, float depth) {
    float luma = dot(raw, float3(.2126, .7152, .0722));
    float band = clamp(min(halfSize.x, halfSize.y) * .25, 16., 96.);
    float gate = 1. - clamp((luma - .55) * 1.6, 0., 1.);
    float bias = mix(.28, 1., smoothstep(-.6 * halfSize.y, .5 * halfSize.y, -p.y));
    float glow = pow(clamp(1. - depth / band, 0., 1.), 3.) * bias * rim.w * gate * gate;
    base = min(base + glow, float3(1.));
    if (depth > rim.y || rim.x < .001) return base;

    float2 edge = abs(p) / max(max(abs(p.x) / halfSize.x, abs(p.y) / halfSize.y), .00001);
    float side = halfSize.x + halfSize.y;
    float distanceFromTop = edge.x + halfSize.y - edge.y;
    if (p.y > 0.) distanceFromTop = 2. * side - distanceFromTop;
    float x = 2. * (distanceFromTop - halfSize.x);
    float y = 2. * (2. * side - distanceFromTop - halfSize.x);
    float top = (1. - smoothstep(-250., 100., x)) * rim.z * lineProfile(depth, rim.y * .85);
    float bottom = .70 * (1. - smoothstep(-200., 150., y)) * lineProfile(depth, rim.y);
    float boost = pow(1. - min(luma * 1.2, 1.), 4.) * .10;
    float3 lit = 2. * min(raw + boost, float3(1.));
    if (dark > .5) lit = min(lit, float3(1.));
    else lit /= max(1., max(lit.r, max(lit.g, lit.b)));
    lit = mix(lit, float3(1.), dark > .5 ? .22 : .30);
    return mix(base, lit, min(1., (top + bottom) * rim.x));
}

half4 main(float2 coord) {
    float2 p = coord - origin - halfSize;
    float r = p.y < 0. ? (p.x < 0. ? corners.x : corners.y) : (p.x < 0. ? corners.w : corners.z);
    float2 q = abs(p) - halfSize + float2(r);
    float2 outer = max(q, float2(0.));
    float depth = max(0., r - length(outer) - min(max(q.x, q.y), 0.));
    float2 sampleAt = coord;
    float2 refractDir = float2(0.);
    float refractMag = 0.;
    if (depth < lens.x && lens.x > .01) {
        float2 normal = length(outer) > .0001 ? normalize(outer)
            : (q.x > q.y ? float2(1., 0.) : float2(0., 1.));
        float2 outward = sign(p) * normal;
        if (tier > 2.5) {
            float straightHalf = max(0., halfSize.x - r);
            if (straightHalf > 0.) {
                float longitudinal = clamp(p.x / max(r, straightHalf), -1., 1.);
                float2 crowned = outward + float2(
                    .28 * longitudinal * (1. - abs(outward.x)) * smoothstep(0., max(r, .001), straightHalf), 0.);
                outward = crowned / max(length(crowned), .0001);
            }
        }
        float t = 1. - depth / lens.x;
        refractMag = (1. - sqrt(max(0., 1. - t * t))) * lens.y;
        refractDir = outward;
        sampleAt -= outward * refractMag;
    }
    if (zoom.x != 1. || zoom.y != 1.) {
        float2 center = origin + halfSize;
        sampleAt = center + (sampleAt - center) / max(zoom, float2(.01));
    }
    half4 pixel = content.eval(sampleAt);
    float3 raw = clamp(pixel.rgb / max(pixel.a, .0001), 0., 1.);
    if (dispersion > .001 && refractMag > .2) {
        float2 chromaShift = refractDir * (refractMag * dispersion * .18);
        half4 pR = content.eval(sampleAt - chromaShift);
        half4 pB = content.eval(sampleAt + chromaShift);
        raw.r = clamp(pR.r / max(pR.a, .0001), 0., 1.);
        raw.b = clamp(pB.b / max(pB.a, .0001), 0., 1.);
    }
    if (saturation != 1.) {
        float gray = dot(raw, float3(.2126, .7152, .0722));
        raw = clamp(mix(float3(gray), raw, saturation), 0., 1.);
    }
    float factor = tier > 1.5 && tier < 2.5 ? (dark > .5 ? .58 : .62) : 1.;
    float opacity = tint.a * factor;
    float alpha = mix(pixel.a, 1., opacity);
    float3 c = mix(raw, materialColor(raw), min(tier, 1.));
    c = mix(c, tint.rgb, opacity / max(.0001, alpha));
    if (rim.x > .001) c = illuminate(c, raw, p, depth);
    float dither = (fract(sin(dot(coord, float2(12.9898, 78.233))) * 43758.5453) - .5) * (1.2 / 255.);
    c = clamp(c + dither, 0., 1.);
    return half4(c * alpha, alpha);
}
"""
