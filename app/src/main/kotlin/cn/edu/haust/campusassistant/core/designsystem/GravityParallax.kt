package cn.edu.haust.campusassistant.core.designsystem

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs

/**
 * 归一化后的重力/加速度视差偏移（范围 `[-1f, 1f]`）。
 */
data class GravityTiltOffset(
    val x: Float = 0f,
    val y: Float = 0f,
)

/**
 * 将原始重力/加速度向量（m/s²）平滑映射为柔和的视差偏移：
 * - `y` 轴以自然手持倾角约 `4.5 m/s²` 为中性基准，避免正常看手机时画面一直偏到边缘；
 * - 使用一阶低通滤波消除手抖，并严格限制在 `[-1f, 1f]`。
 */
fun computeClampedGravityTilt(
    ax: Float,
    ay: Float,
    prevX: Float,
    prevY: Float,
    alpha: Float = 0.14f,
): GravityTiltOffset {
    val safeAlpha = alpha.coerceIn(0.01f, 1f)
    val targetX = (ax / 4.2f).coerceIn(-1f, 1f)
    val targetY = ((ay - 4.5f) / 4.2f).coerceIn(-1f, 1f)
    return GravityTiltOffset(
        x = lerp(prevX, targetX, safeAlpha),
        y = lerp(prevY, targetY, safeAlpha),
    )
}

/**
 * 生命周期与低功耗感知的重力视差状态：
 * - 优先使用 `Sensor.TYPE_GRAVITY`，缺失时回退 `Sensor.TYPE_ACCELEROMETER`；
 * - 在后台、页面不可见或 `LOW_POWER` 模式下不注册监听器并归零。
 */
@Composable
fun rememberGravityParallax(enabled: Boolean): State<GravityTiltOffset> {
    val state = remember { mutableStateOf(GravityTiltOffset()) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER

    val resumedState = remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumedState.value = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val active = enabled && !lowPower && resumedState.value
    DisposableEffect(active, context) {
        if (!active) {
            state.value = GravityTiltOffset()
            return@DisposableEffect onDispose {}
        }
        val manager = context.getSystemService(SensorManager::class.java)
            ?: return@DisposableEffect onDispose {}
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return@DisposableEffect onDispose {}

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val values = event?.values ?: return
                if (values.size < 2) return
                val cur = state.value
                val next = computeClampedGravityTilt(
                    ax = values[0],
                    ay = values[1],
                    prevX = cur.x,
                    prevY = cur.y,
                )
                if (abs(next.x - cur.x) > 0.008f || abs(next.y - cur.y) > 0.008f) {
                    state.value = next
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            manager.unregisterListener(listener)
        }
    }
    return state
}
