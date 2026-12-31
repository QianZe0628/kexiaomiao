package cn.edu.haust.campusassistant.feature.focus

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class AmbientNoiseKind(val label: String, val subtitle: String) {
    OFF("静音", "纯安静专注"),
    WINTER_RAIN("冬夜细雨", "柔和雨幕与细微滴答"),
    SNOW_WIND("落雪微风", "低频雪夜微风呼吸"),
    LIBRARY("图书馆", "温暖轻柔自习底噪"),
}

/**
 * 纯内存合成白噪音与自然声场引擎（零外链、零音频资源文件、零 APK 体积增加）：
 * - 生成 4 秒 44.1kHz 16-bit PCM 无缝循环缓冲（首尾 0.35 秒余弦交叉淡化消除接缝咔嗒声）；
 * - 使用 `AudioTrack.MODE_STATIC` 硬件循环播放，几乎零 CPU 占用。
 */
object AmbientNoiseSynthesizer {
    const val SAMPLE_RATE = 44_100
    const val LOOP_SECONDS = 4
    private const val CROSSFADE_SAMPLES = SAMPLE_RATE * 35 / 100 // 0.35s

    fun synthesizeLoop(kind: AmbientNoiseKind): ShortArray {
        if (kind == AmbientNoiseKind.OFF) return ShortArray(0)
        val total = SAMPLE_RATE * LOOP_SECONDS
        val rawLen = total + CROSSFADE_SAMPLES
        val raw = DoubleArray(rawLen)
        val rng = Random(kind.ordinal * 7919 + 2026)

        when (kind) {
            AmbientNoiseKind.WINTER_RAIN -> {
                // Paul Kellet 粉红噪声 + 低通平滑 + 偶发细微雨珠滴答
                var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
                var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
                var lp = 0.0
                var dropEnv = 0.0
                for (i in 0 until rawLen) {
                    val white = rng.nextDouble(-1.0, 1.0)
                    b0 = 0.99886 * b0 + white * 0.0555179
                    b1 = 0.99332 * b1 + white * 0.0750759
                    b2 = 0.96900 * b2 + white * 0.1538520
                    b3 = 0.86650 * b3 + white * 0.3104856
                    b4 = 0.55000 * b4 + white * 0.5329522
                    b5 = -0.7616 * b5 - white * 0.0168980
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.06
                    b6 = white * 0.115926
                    lp += 0.24 * (pink - lp)
                    if (rng.nextDouble() < 0.00045) dropEnv = 0.22
                    val drop = if (dropEnv > 0.001) {
                        dropEnv *= 0.988
                        dropEnv * sin(i * 0.28)
                    } else 0.0
                    raw[i] = (lp * 1.15 + drop * 0.35).coerceIn(-0.92, 0.92)
                }
            }
            AmbientNoiseKind.SNOW_WIND -> {
                // 深沉棕噪声 + 极缓正弦风息包络（整周期对齐 4 秒）
                var brown = 0.0
                var smooth = 0.0
                for (i in 0 until rawLen) {
                    val white = rng.nextDouble(-1.0, 1.0)
                    brown = (brown + 0.025 * white) * 0.995
                    smooth += 0.08 * (brown - smooth)
                    val breath = 0.65 + 0.35 * sin(2.0 * PI * i.toDouble() / total.toDouble())
                    raw[i] = (smooth * 2.4 * breath).coerceIn(-0.9, 0.9)
                }
            }
            AmbientNoiseKind.LIBRARY -> {
                // 温暖超低频空间底噪（模拟空调微风 + 柔和室声）
                var lp1 = 0.0
                var lp2 = 0.0
                for (i in 0 until rawLen) {
                    val white = rng.nextDouble(-1.0, 1.0)
                    lp1 += 0.06 * (white - lp1)
                    lp2 += 0.04 * (lp1 - lp2)
                    val warmth = 0.018 * sin(2.0 * PI * 110.0 * i / SAMPLE_RATE)
                    raw[i] = (lp2 * 2.8 + warmth).coerceIn(-0.85, 0.85)
                }
            }
            AmbientNoiseKind.OFF -> Unit
        }

        // 首尾无缝交叉淡化（Equal-power cosine fade），保证循环点零爆音
        val out = ShortArray(total)
        for (i in 0 until total) {
            val sample = if (i < CROSSFADE_SAMPLES) {
                val t = i.toDouble() / CROSSFADE_SAMPLES.toDouble()
                val fadeIn = sin(t * PI * 0.5)
                val fadeOut = sin((1.0 - t) * PI * 0.5)
                raw[i] * fadeIn + raw[total + i] * fadeOut
            } else {
                raw[i]
            }
            out[i] = (sample.coerceIn(-1.0, 1.0) * 18_000.0).roundToInt().toShort()
        }
        return out
    }
}

internal class AmbientNoisePlayer {
    private var track: AudioTrack? = null
    private var activeKind: AmbientNoiseKind = AmbientNoiseKind.OFF
    private var volume: Float = 0.45f

    fun start(kind: AmbientNoiseKind, vol: Float = volume) {
        volume = vol.coerceIn(0f, 1f)
        if (kind == AmbientNoiseKind.OFF) {
            stop()
            return
        }
        if (activeKind == kind && track?.playState == AudioTrack.PLAYSTATE_PLAYING) {
            setVolume(volume)
            return
        }
        stop()
        val pcm = AmbientNoiseSynthesizer.synthesizeLoop(kind)
        if (pcm.isEmpty()) return
        runCatching {
            val bytes = pcm.size * 2
            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AmbientNoiseSynthesizer.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            audioTrack.write(pcm, 0, pcm.size)
            audioTrack.setLoopPoints(0, pcm.size, -1)
            audioTrack.setVolume(volume)
            audioTrack.play()
            track = audioTrack
            activeKind = kind
        }.onFailure {
            stop()
        }
    }

    fun setVolume(vol: Float) {
        volume = vol.coerceIn(0f, 1f)
        runCatching { track?.setVolume(volume) }
    }

    fun stop() {
        val current = track
        track = null
        activeKind = AmbientNoiseKind.OFF
        runCatching { current?.stop() }
        runCatching { current?.release() }
    }
}
