// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

/** what whisper hears: 16 kHz mono floats in -1..1 */
object VoiceAudio {
    const val WHISPER_RATE = 16000
    /** recordings stop by themselves after this, whisper is slow on long audio */
    const val MAX_SECONDS = 120

    /** 16-bit PCM to floats in -1..1 */
    fun pcm16ToFloat(pcm: ShortArray, count: Int = pcm.size): FloatArray =
        FloatArray(count) { pcm[it] / 32768f }

    /** interleaved channels to one, the mean of them */
    fun downmix(samples: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return samples
        return FloatArray(samples.size / channels) { frame ->
            var sum = 0f
            for (c in 0 until channels) sum += samples[frame * channels + c]
            sum / channels
        }
    }

    /** linear resampling; phones that can't record at 16 kHz record at 44.1 or 48 kHz */
    fun resample(samples: FloatArray, fromRate: Int, toRate: Int = WHISPER_RATE): FloatArray {
        if (fromRate == toRate || samples.isEmpty()) return samples
        val outSize = (samples.size.toLong() * toRate / fromRate).toInt()
        val step = fromRate.toDouble() / toRate
        return FloatArray(outSize) { i ->
            val pos = i * step
            val index = pos.toInt()
            val frac = (pos - index).toFloat()
            val a = samples[index]
            val b = if (index + 1 < samples.size) samples[index + 1] else a
            a + (b - a) * frac
        }
    }

    /** the loudness 0..1 of a chunk, for the level shown while recording */
    fun level(pcm: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) sum += pcm[i].toDouble() * pcm[i]
        return (kotlin.math.sqrt(sum / count) / 8000).toFloat().coerceIn(0f, 1f)
    }

    /** whether no part of the recording is as loud as somebody speaking, not even quietly */
    fun isQuiet(samples: FloatArray): Boolean {
        val part = WHISPER_RATE / 10
        for (start in samples.indices step part) {
            val end = minOf(start + part, samples.size)
            var sum = 0.0
            for (i in start until end) sum += samples[i] * samples[i]
            if (kotlin.math.sqrt(sum / (end - start)) > QUIET) return false
        }
        return true
    }
    private const val QUIET = 0.006
}

/** the recording, only in memory: it never goes to a file */
class PcmBuffer(private val sampleRate: Int, private val channels: Int = 1, maxSeconds: Int = VoiceAudio.MAX_SECONDS) {
    private val max = sampleRate * channels * maxSeconds
    private var data = ShortArray(sampleRate * channels)
    var size = 0
        private set
    val isFull get() = size >= max
    val seconds get() = size.toFloat() / (sampleRate * channels)

    /** adds what fits, returns how much */
    fun append(chunk: ShortArray, count: Int = chunk.size): Int {
        val n = minOf(count, max - size)
        if (n <= 0) return 0
        if (size + n > data.size) data = data.copyOf(minOf(max, maxOf(size + n, data.size * 2)))
        System.arraycopy(chunk, 0, data, size, n)
        size += n
        return n
    }

    /** for whisper: 16 kHz mono floats */
    fun toWhisper(): FloatArray =
        VoiceAudio.resample(VoiceAudio.downmix(VoiceAudio.pcm16ToFloat(data, size), channels), sampleRate)

    /** forgets the audio */
    fun clear() {
        data.fill(0)
        size = 0
    }
}
