package cn.edu.haust.campusassistant.alarm

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmToneSynthesizerTest {
    @Test
    fun synthesizeAlarmPcm_keepsLoopDurationAt48kHz() {
        val pcm = AlarmToneSynthesizer.synthesizeAlarmPcm(sampleRate = 48_000)
        assertEquals(115_200, pcm.size)
        assertEquals(0, pcm.first().toInt())
        assertTrue(abs(pcm.last().toInt()) < 16)
    }

    @Test
    fun synthesizeAlarmPcm_producesClearAudibleNonClippingWaveform() {
        val pcm = AlarmToneSynthesizer.synthesizeAlarmPcm()
        assertTrue("expected ~2.4s PCM loop", pcm.size in 100_000..110_000)

        var maxAbs = 0
        var sumSq = 0.0
        for (s in pcm) {
            val a = abs(s.toInt())
            if (a > maxAbs) maxAbs = a
            val norm = s.toDouble() / Short.MAX_VALUE.toDouble()
            sumSq += norm * norm
        }
        val rms = sqrt(sumSq / pcm.size.toDouble())

        assertTrue("peak amplitude must be clearly audible, got $maxAbs", maxAbs > 20_000)
        assertTrue("peak amplitude must avoid clipping, got $maxAbs", maxAbs < 31_000)
        assertTrue("RMS loudness must be clearly audible, got $rms", rms > 0.05)
    }
}
