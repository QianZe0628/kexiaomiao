package cn.edu.haust.campusassistant.core.designsystem

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiShape
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.effect
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.ceil

internal fun Modifier.couiContourGlowEdge(
    backdrop: Backdrop?,
    shape: CouiShape,
    tint: Color,
    dark: Boolean,
    fallbackFill: Color,
    shadow: (() -> Shadow?)? = null,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backdrop == null) {
        return background(fallbackFill, shape).border(
            0.5.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (dark) 0.28f else 0.85f), Color.Transparent),
            ),
            shape,
        )
    }

    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        highlight = null,
        shadow = shadow,
        innerShadow = null,
        layerBlock = layerBlock,
        effects = {
            // Sample outside the outline before material tinting. The shader and clip share the
            // same Lp corner exponent and clamp their radius to half the short side.
            val frost = obtainRuntimeShader("kxm-coui-kawase", KawaseShader)
            val stride = 3.dp.toPx()
            val inset = ceil(stride * 3f)
            padding = inset
            frost.setFloatUniform("stride", stride)
            effect(RenderEffect.createRuntimeShaderEffect(frost, "content"))

            val edge = obtainRuntimeShader("kxm-coui-contour", ContourShader)
            edge.setFloatUniform("halfSize", size.width * 0.5f, size.height * 0.5f)
            edge.setFloatUniform("radius", shape.radius.toPx().coerceAtMost(size.minDimension * 0.5f))
            edge.setFloatUniform("weight", shape.cornerWeight)
            edge.setFloatUniform("inset", inset)
            edge.setFloatUniform("pixelScale", density)
            edge.setFloatUniform("dark", if (dark) 1f else 0f)
            edge.setColorUniform("tint", tint.toArgb())
            effect(RenderEffect.createRuntimeShaderEffect(edge, "content"))
        },
    )
}

private const val KawaseShader = """
    uniform shader content;
    uniform float stride;

    half4 main(float2 p) {
        // Two Kawase passes (diagonals at 1x and 2x), folded into a 4x4 kernel.
        half4 sum = half4(0.0);
        for (int y = -3; y <= 3; y += 2) {
            for (int x = -3; x <= 3; x += 2) {
                sum += content.eval(p + float2(float(x), float(y)) * stride);
            }
        }
        return sum * 0.0625;
    }
"""

private const val ContourShader = """
    uniform shader content;
    uniform float2 halfSize;
    uniform float radius;
    uniform float weight;
    uniform float inset;
    uniform float pixelScale;
    uniform float dark;
    layout(color) uniform half4 tint;

    float contour(float2 p) {
        float2 q = abs(p) - halfSize + radius;
        if (min(q.x, q.y) <= 0.0) return max(q.x, q.y) - radius;
        float m = max(q.x, q.y);
        float2 normalized = q / m;
        return m * pow(pow(normalized.x, weight) + pow(normalized.y, weight), 1.0 / weight) - radius;
    }

    half4 main(float2 coord) {
        float4 raw = content.eval(coord);
        float2 p = coord - inset - halfSize;
        float d = contour(p) / pixelScale;

        float4 material = float4(tint.rgb * tint.a, tint.a) + raw * (1.0 - tint.a);
        if (d < -26.0) return half4(material);

        // As in CouiEdge, the sharper near edge and broader far edge have independent masks.
        float2 uv = p / max(halfSize, float2(1.0));
        float direction = clamp((-uv.x - uv.y) * 0.5 + 0.5, 0.0, 1.0);
        float nearLine = smoothstep(-0.75, -0.1, d) * (0.24 + 0.56 * direction);
        float farLine = smoothstep(-5.5, -0.6, d) * (0.04 + 0.10 * (1.0 - direction));
        float halo = pow(smoothstep(-26.0, 0.0, d), 3.2) * mix(0.10, 0.04, dark);
        float3 background = mix(float3(tint.rgb), raw.rgb / max(raw.a, 0.001), raw.a);
        float luminance = dot(background, float3(0.2126, 0.7152, 0.0722));
        float3 edge = mix(background, float3(1.0), mix(0.78, 0.53, dark));
        float edgeAlpha = clamp((nearLine + farLine) * mix(1.0, 0.68, luminance), 0.0, 1.0);
        float4 glowing = float4(edge * halo, halo) + material * (1.0 - halo);
        return half4(float4(edge * edgeAlpha, edgeAlpha) + glowing * (1.0 - edgeAlpha));
    }
"""

/** Glass scrim with a variable-radius Gaussian, mirrored for bottom bars when requested. */
internal fun Modifier.couiProgressiveTopFade(
    backdrop: Backdrop?,
    tint: Color,
    fromBottom: Boolean = false,
    maxBlur: Dp = 16.dp,
): Modifier = composed {
    val hardware = LocalView.current.isHardwareAccelerated
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hardware && backdrop != null && maxBlur > 0.dp) {
        progressiveBackdrop(backdrop, tint, fromBottom, maxBlur)
    } else {
        val colors = listOf(tint, tint.copy(alpha = tint.alpha * 0.90f), tint.copy(alpha = tint.alpha * 0.48f), tint.copy(alpha = 0f))
        background(Brush.verticalGradient(if (fromBottom) colors.asReversed() else colors))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun Modifier.progressiveBackdrop(
    backdrop: Backdrop,
    tint: Color,
    fromBottom: Boolean,
    maxBlur: Dp,
): Modifier = composed {
    val horizontal = rememberGraphicsLayer()
    val vertical = rememberGraphicsLayer()
    val density = LocalDensity.current
    val limit = with(density) { ceil(maxBlur.toPx() / 2f).toInt().coerceIn(2, 24) }
    val shaders = remember(limit) {
        listOf(RuntimeShader(gradientShader(limit, false)), RuntimeShader(gradientShader(limit, true)))
    }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    onGloballyPositioned { coordinates = it }.drawWithCache {
        val pad = limit * 2 + 1
        val extent = size.height.coerceAtLeast(1f)
        val frame = IntSize(ceil(size.width).toInt() + 2 * pad, ceil(size.height).toInt() + 2 * pad)
        val direction = layoutDirection
        shaders.forEachIndexed { index, shader ->
            shader.setFloatUniform("axis", if (index == 0) 2f else 0f, if (index == 1) 2f else 0f)
            shader.setFloatUniform("bounds", frame.width.toFloat(), frame.height.toFloat())
            shader.setFloatUniform("ramp", pad.toFloat(), extent, if (fromBottom) 1f else 0f)
            if (index == 1) shader.setColorUniform("tint", tint.toArgb())
        }
        horizontal.renderEffect = RenderEffect.createRuntimeShaderEffect(shaders[0], "content").asComposeRenderEffect()
        vertical.renderEffect = RenderEffect.createRuntimeShaderEffect(shaders[1], "content").asComposeRenderEffect()
        vertical.record(density, direction, frame) { drawLayer(horizontal) }

        onDrawWithContent {
            val target = coordinates
            if (target != null && target.isAttached) {
                horizontal.record(density, direction, frame) {
                    translate(pad.toFloat(), pad.toFloat()) {
                        with(backdrop) { drawBackdrop(density, target, null) }
                    }
                }
                clipRect {
                    translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(vertical) }
                }
            }
            drawContent()
        }
    }
}

// CouiGradientBlur's separable Gaussian: row-dependent integer tap radius, preserved center
// coverage and two hardware layers so the vertical pass samples a rasterized horizontal pass.
private fun gradientShader(limit: Int, finalPass: Boolean): String = """
    const int MaxTaps = $limit;
    uniform shader content;
    uniform float2 axis;
    uniform float2 bounds;
    uniform float3 ramp;
    ${if (finalPass) "layout(color) uniform half4 tint;" else ""}

    float4 sampleAt(float2 p) {
        return content.eval(clamp(p, float2(0.5), bounds - 0.5));
    }

    half4 main(float2 p) {
        float y = clamp((p.y - ramp.x) / ramp.y, 0.0, 1.0);
        y = mix(y, 1.0 - y, ramp.z);
        float amount = 1.0 - smoothstep(0.08, 1.0, y);
        float4 center = sampleAt(p);
        float4 blurred = center;
        int taps = int(float(MaxTaps) * amount);
        if (taps > 1 && center.a > 0.0) {
            float sigma = max(0.7, float(taps) / 3.0);
            float decay = exp(-0.5 / (sigma * sigma));
            float stepRatio = decay * decay;
            float ratio = decay * stepRatio;
            float weight = decay;
            float4 total = center;
            for (int i = 1; i <= MaxTaps; ++i) {
                if (i > taps) break;
                float2 delta = axis * float(i);
                total += (sampleAt(p + delta) + sampleAt(p - delta)) * weight;
                weight *= ratio;
                ratio *= stepRatio;
            }
            blurred = float4(total.rgb * (center.a / max(total.a, 0.0001)), center.a);
        }
        ${if (finalPass) """
            float opacity = 1.0 - smoothstep(0.23, 1.0, y);
            float4 glass = mix(center, blurred, amount) * opacity;
            float fill = tint.a * opacity;
            return half4(float4(tint.rgb * fill, fill) + glass * (1.0 - fill));
        """ else "return half4(blurred);"}
    }
""".trimIndent()
