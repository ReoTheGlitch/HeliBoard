// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the recording becomes 16 kHz mono floats for whisper */
class VoiceAudioTest {
    @Test
    fun pcmToFloat() {
        val floats = VoiceAudio.pcm16ToFloat(shortArrayOf(0, 16384, -16384, Short.MAX_VALUE, Short.MIN_VALUE))
        assertContentEquals(floatArrayOf(0f, 0.5f, -0.5f, 32767 / 32768f, -1f), floats)
        assertEquals(2, VoiceAudio.pcm16ToFloat(shortArrayOf(1, 2, 3), 2).size)
    }

    @Test
    fun downmix() {
        assertContentEquals(floatArrayOf(0.5f, 0f), VoiceAudio.downmix(floatArrayOf(1f, 0f, 0.5f, -0.5f), 2))
        val mono = floatArrayOf(0.1f)
        assertTrue(mono === VoiceAudio.downmix(mono, 1))
    }

    @Test
    fun resample() {
        val rate = 48000
        val tone = FloatArray(rate) { sin(2 * PI * 440 * it / rate).toFloat() }
        val out = VoiceAudio.resample(tone, rate)
        assertEquals(16000, out.size)
        for (i in out.indices step 97)
            assertTrue(abs(out[i] - sin(2 * PI * 440 * i / 16000).toFloat()) < 0.01f, "sample $i")
        assertEquals(16000, VoiceAudio.resample(FloatArray(44100), 44100).size)
        val same = floatArrayOf(0.2f)
        assertTrue(same === VoiceAudio.resample(same, 16000))
    }

    @Test
    fun bufferKeepsWhatFits() {
        val buffer = PcmBuffer(16000, maxSeconds = 1)
        val chunk = ShortArray(6000) { 1000 }
        assertEquals(6000, buffer.append(chunk))
        assertEquals(6000, buffer.append(chunk))
        assertEquals(4000, buffer.append(chunk))
        assertTrue(buffer.isFull)
        assertEquals(0, buffer.append(chunk))
        assertEquals(1f, buffer.seconds)
        val whisper = buffer.toWhisper()
        assertEquals(16000, whisper.size)
        assertEquals(1000 / 32768f, whisper[15999])
        buffer.clear()
        assertEquals(0, buffer.size)
        assertEquals(0, buffer.toWhisper().size)
    }

    @Test
    fun bufferAt44kStereo() {
        val buffer = PcmBuffer(44100, channels = 2)
        buffer.append(ShortArray(44100 * 2) { if (it % 2 == 0) 8192 else -8192 }) // one second, opposite channels
        val whisper = buffer.toWhisper()
        assertEquals(16000, whisper.size)
        assertTrue(whisper.all { it == 0f })
    }

    @Test
    fun level() {
        assertEquals(0f, VoiceAudio.level(ShortArray(10), 10))
        assertEquals(0f, VoiceAudio.level(ShortArray(0), 0))
        assertEquals(1f, VoiceAudio.level(ShortArray(10) { 20000 }, 10))
    }
}
