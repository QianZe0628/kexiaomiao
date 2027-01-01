package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.sin

enum class CircadianPhase { DAWN, DAY, DUSK, NIGHT }

enum class CampusSeason { SPRING, SUMMER, AUTUMN, WINTER }

enum class TrustedWeatherKind { CLEAR, CLOUDY, RAIN, SNOW }

/**
 * 仅在接入可信天气数据源时传入；当前项目尚未接入天气服务，默认传入 `null` 且绝不伪造天气。
 */
data class TrustedAmbientWeather(
    val kind: TrustedWeatherKind,
    val trusted: Boolean = true,
)

data class AmbientSkyPalette(
    val skyTop: Color,
    val skyBottom: Color,
    val horizonGlow: Color,
    val topReadabilityScrim: Color,
    val midReadabilityScrim: Color,
    val particleColor: Color,
    val showStars: Boolean,
    val showSunBeam: Boolean,
)

fun resolveCircadianPhase(time: LocalTime): CircadianPhase {
    val minutes = time.hour * 60 + time.minute
    return when {
        minutes in (5 * 60)..(7 * 60 + 29) -> CircadianPhase.DAWN
        minutes in (7 * 60 + 30)..(16 * 60 + 29) -> CircadianPhase.DAY
        minutes in (16 * 60 + 30)..(18 * 60 + 59) -> CircadianPhase.DUSK
        else -> CircadianPhase.NIGHT
    }
}

fun resolveCampusSeason(date: LocalDate): CampusSeason = when (date.monthValue) {
    in 3..5 -> CampusSeason.SPRING
    in 6..8 -> CampusSeason.SUMMER
    in 9..10 -> CampusSeason.AUTUMN
    else -> CampusSeason.WINTER
}

fun resolveAmbientSkyPalette(
    phase: CircadianPhase,
    season: CampusSeason,
    darkTheme: Boolean,
    weather: TrustedAmbientWeather? = null,
): AmbientSkyPalette {
    val base = when (phase) {
        CircadianPhase.DAWN -> AmbientSkyPalette(
            skyTop = Color(0xFF1A2854),
            skyBottom = Color(0xFF5D4B7A),
            horizonGlow = Color(0x55FFBE91),
            topReadabilityScrim = Color(0xBF0B193E),
            midReadabilityScrim = Color(0x5C192A56),
            particleColor = Color(0xAAFFE6D2),
            showStars = false,
            showSunBeam = true,
        )
        CircadianPhase.DAY -> AmbientSkyPalette(
            skyTop = if (darkTheme) Color(0xFF122C5A) else Color(0xFF1B4584),
            skyBottom = if (darkTheme) Color(0xFF284B7D) else Color(0xFF4F7AB5),
            horizonGlow = if (season == CampusSeason.WINTER) Color(0x40D7EAFF) else Color(0x45FFF1CE),
            topReadabilityScrim = Color(0xBC081A44),
            midReadabilityScrim = Color(0x5E0E2654),
            particleColor = when (season) {
                CampusSeason.WINTER -> Color(0xBAFFFFFF)
                CampusSeason.SPRING -> Color(0x99FFDCE8)
                CampusSeason.AUTUMN -> Color(0x99FFD39A)
                CampusSeason.SUMMER -> Color(0x66FFF8D8)
            },
            showStars = false,
            showSunBeam = true,
        )
        CircadianPhase.DUSK -> AmbientSkyPalette(
            skyTop = Color(0xFF161D46),
            skyBottom = Color(0xFF5B3B6E),
            horizonGlow = Color(0x66FF9D72),
            topReadabilityScrim = Color(0xC60A1538),
            midReadabilityScrim = Color(0x601F204E),
            particleColor = Color(0x99FFE0CB),
            showStars = true,
            showSunBeam = true,
        )
        CircadianPhase.NIGHT -> AmbientSkyPalette(
            skyTop = Color(0xFF071539),
            skyBottom = Color(0xFF132559),
            horizonGlow = Color(0x3885A6FF),
            topReadabilityScrim = Color(0xCC071539),
            midReadabilityScrim = Color(0x660B1E4E),
            particleColor = Color(0xB8DCE8FF),
            showStars = true,
            showSunBeam = false,
        )
    }

    val trustedWeather = weather?.takeIf { it.trusted } ?: return base
    return when (trustedWeather.kind) {
        TrustedWeatherKind.CLEAR -> base.copy(
            horizonGlow = base.horizonGlow.copy(alpha = (base.horizonGlow.alpha + 0.12f).coerceAtMost(0.75f)),
            showSunBeam = phase != CircadianPhase.NIGHT,
        )
        TrustedWeatherKind.CLOUDY -> base.copy(
            skyTop = Color(0xFF28344B),
            skyBottom = Color(0xFF47556F),
            horizonGlow = Color(0x28CBD5E8),
            showStars = false,
            showSunBeam = false,
            particleColor = Color(0x55DCE5F5),
        )
        TrustedWeatherKind.RAIN -> base.copy(
            skyTop = Color(0xFF1B273B),
            skyBottom = Color(0xFF33435E),
            horizonGlow = Color(0x2299B6E0),
            topReadabilityScrim = Color(0xCC0B1629),
            showStars = false,
            showSunBeam = false,
            particleColor = Color(0x88BFD6FF),
        )
        TrustedWeatherKind.SNOW -> base.copy(
            skyTop = Color(0xFF1A2949),
            skyBottom = Color(0xFF3A4E75),
            horizonGlow = Color(0x3EE5F0FF),
            particleColor = Color(0xCCFFFFFF),
            showSunBeam = false,
        )
    }
}

private data class AmbientParticleSeed(
    val xFrac: Float,
    val yOffset: Float,
    val speed: Float,
    val sizeDp: Float,
    val drift: Float,
    val phaseOffset: Float,
)

private val ambientParticleSeeds = Array(26) { idx ->
    val f = (idx + 1).toFloat()
    AmbientParticleSeed(
        xFrac = ((f * 0.6180339f) % 1f),
        yOffset = ((f * 0.381966f) % 1f),
        speed = 0.045f + (idx % 5) * 0.015f,
        sizeDp = 1.4f + (idx % 4) * 0.7f,
        drift = 0.018f + (idx % 3) * 0.01f,
        phaseOffset = (idx * 0.73f),
    )
}

@Composable
private fun rememberLifecycleResumed(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return resumed
}

@Composable
private fun rememberAmbientCyclePhase(active: Boolean, label: String): State<Float>? {
    if (!active) return null
    val infinite = rememberInfiniteTransition(label = label)
    return infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "${label}Cycle",
    )
}

/**
 * 动态环境背景天空与氛围粒子（基础天空层）：
 * - 默认严格按昼夜（`CircadianPhase`）与季节（`CampusSeason`）平滑过渡；
 * - 仅在传入 `weather?.trusted == true` 时联动晴/阴/雨/雪效果，绝不伪造天气；
 * - 不可见、进入后台、低功耗模式或动画缩放为 0 时彻底停止动画。
 */
@Composable
fun DynamicAmbientSkyBackdrop(
    today: LocalDate,
    nowTime: LocalTime,
    darkTheme: Boolean,
    isVisible: Boolean,
    weather: TrustedAmbientWeather? = null,
    modifier: Modifier = Modifier,
) {
    val isResumed = rememberLifecycleResumed()
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    val phase = remember(nowTime) { resolveCircadianPhase(nowTime) }
    val season = remember(today) { resolveCampusSeason(today) }
    val targetPalette = remember(phase, season, darkTheme, weather) {
        resolveAmbientSkyPalette(phase, season, darkTheme, weather)
    }

    val skyTop by animateColorAsState(targetPalette.skyTop, tween(600), label = "ambientSkyTop")
    val skyBottom by animateColorAsState(targetPalette.skyBottom, tween(600), label = "ambientSkyBottom")
    val horizonGlow by animateColorAsState(targetPalette.horizonGlow, tween(600), label = "ambientHorizonGlow")
    val cycle = rememberAmbientCyclePhase(
        active = isVisible && !lowPower && isResumed && targetPalette.showStars,
        label = "ambientSkyStars",
    )

    val activeWeatherKind = weather?.takeIf { it.trusted }?.kind

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to skyTop,
                0.78f to skyBottom,
                1f to skyBottom,
            ),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(horizonGlow, Color.Transparent),
                center = Offset(size.width * 0.78f, size.height * 0.34f),
                radius = size.width * 0.68f,
            ),
            radius = size.width * 0.68f,
            center = Offset(size.width * 0.78f, size.height * 0.34f),
        )
        if (targetPalette.showStars && !lowPower) {
            for (i in 0 until 14) {
                val seed = ambientParticleSeeds[i]
                val twinkleCycles = 3 + (i % 3)
                val twinkle = 0.35f + 0.65f * ((sin((cycle?.value ?: 0f) * PI.toFloat() * 2f * twinkleCycles + seed.phaseOffset) + 1f) * 0.5f)
                drawCircle(
                    color = Color.White.copy(alpha = twinkle * 0.52f),
                    radius = (seed.sizeDp * 0.55f).dp.toPx(),
                    center = Offset(size.width * seed.xFrac, size.height * (0.06f + seed.yOffset * 0.38f)),
                )
            }
        }
        if (targetPalette.showSunBeam && activeWeatherKind != TrustedWeatherKind.CLOUDY) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.84f, size.height * 0.18f),
                    radius = size.width * 0.42f,
                ),
                radius = size.width * 0.42f,
                center = Offset(size.width * 0.84f, size.height * 0.18f),
            )
        }
    }
}

/**
 * 校园图上方的轻量氛围粒子叠加层（默认冬季微雪 / 春季花瓣 / 秋季落叶微粒；
 * 仅在传入可信天气时切换到雨丝/雪花）。
 */
@Composable
fun DynamicAmbientAtmosphereOverlay(
    today: LocalDate,
    nowTime: LocalTime,
    darkTheme: Boolean,
    isVisible: Boolean,
    weather: TrustedAmbientWeather? = null,
    modifier: Modifier = Modifier,
) {
    val isResumed = rememberLifecycleResumed()
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    if (lowPower) return
    val phase = remember(nowTime) { resolveCircadianPhase(nowTime) }
    val season = remember(today) { resolveCampusSeason(today) }
    val palette = remember(phase, season, darkTheme, weather) {
        resolveAmbientSkyPalette(phase, season, darkTheme, weather)
    }
    val trustedWeather = weather?.takeIf { it.trusted }?.kind

    val isRain = trustedWeather == TrustedWeatherKind.RAIN
    val isSnow = trustedWeather == TrustedWeatherKind.SNOW || (trustedWeather == null && season == CampusSeason.WINTER)
    val particleCount = when {
        isRain -> 26
        isSnow -> 18
        trustedWeather == TrustedWeatherKind.CLOUDY -> 0
        else -> 8
    }
    if (particleCount == 0) return

    val cycle = rememberAmbientCyclePhase(
        active = isVisible && isResumed,
        label = "ambientAtmosphere",
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        for (i in 0 until particleCount) {
            val seed = ambientParticleSeeds[i]
            if (isRain) {
                val rainCycles = 7 + (i % 4)
                val yFrac = (seed.yOffset + (cycle?.value ?: 0f) * rainCycles) % 1f
                val x = size.width * ((seed.xFrac + yFrac * -0.08f + 1f) % 1f)
                val y = size.height * yFrac
                drawLine(
                    color = palette.particleColor.copy(alpha = 0.42f),
                    start = Offset(x, y),
                    end = Offset(x - 4.dp.toPx(), y + 14.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                val snowCycles = 1 + (i % 2)
                val phase = cycle?.value ?: 0f
                val yFrac = (seed.yOffset + phase * snowCycles) % 1f
                val sway = sin(phase * PI.toFloat() * 4f + seed.phaseOffset + yFrac * PI.toFloat() * 2f) * seed.drift
                val x = size.width * ((seed.xFrac + sway + 1f) % 1f)
                val y = size.height * (yFrac * 0.85f)
                drawCircle(
                    color = palette.particleColor.copy(alpha = 0.48f),
                    radius = seed.sizeDp.dp.toPx(),
                    center = Offset(x, y),
                )
            }
        }
    }
}
