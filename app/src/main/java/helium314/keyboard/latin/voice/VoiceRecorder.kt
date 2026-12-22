// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.utils.Log

/**
 * Records the microphone into memory on its own thread, at 16 kHz mono when the phone can (else 48 or 44.1 kHz,
 * resampled later). Nothing is written to a file, so incognito mode needs nothing extra.
 */
class VoiceRecorder(
    /** loudness 0..1, from the recording thread */
    private val onLevel: (Float) -> Unit = {},
    /** the buffer is full ([VoiceAudio.MAX_SECONDS]), from the recording thread */
    private val onFull: () -> Unit = {},
    /** the microphone stopped working, from the recording thread */
    private val onError: () -> Unit = {},
) {
    /** the current recording; a thread that did not stop in time must not go on with the next one */
    @Volatile private var current: Any? = null
    private var thread: Thread? = null
    private var buffer: PcmBuffer? = null

    val isRecording get() = current != null

    /** false when there is no permission or the microphone is busy */
    @SuppressLint("MissingPermission") // checked with hasPermission
    fun start(context: Context): Boolean {
        if (current != null) return true
        if (!hasPermission(context)) return false
        val record = RATES.firstNotNullOfOrNull { rate -> open(rate) } ?: return false
        // another app can have the microphone
        val started = runCatching { record.startRecording(); record.recordingState == AudioRecord.RECORDSTATE_RECORDING }.getOrDefault(false)
        if (!started) {
            record.release()
            return false
        }
        val pcm = PcmBuffer(record.sampleRate)
        buffer = pcm
        val recording = Any()
        current = recording
        thread = Thread({
            val chunk = ShortArray(record.sampleRate / 10)
            try {
                while (current === recording) {
                    val read = record.read(chunk, 0, chunk.size)
                    if (read < 0) throw java.io.IOException("error $read")
                    synchronized(pcm) { pcm.append(chunk, read) }
                    onLevel(VoiceAudio.level(chunk, read))
                    if (pcm.isFull) { onFull(); break }
                }
            } catch (e: Exception) {
                Log.w(TAG, "recording failed", e)
                if (current === recording) onError()
            } finally {
                chunk.fill(0)
                runCatching { record.stop() }
                record.release()
            }
        }, "voice-recorder").apply { start() }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun open(rate: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        return runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate / 2 * 2))
        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED || run { it.release(); false } }
    }

    /** stops and gives the audio for whisper (16 kHz mono floats); the recording is cleared from memory */
    fun stop(): FloatArray {
        current = null
        thread?.join(1000)
        thread = null
        val pcm = buffer ?: return FloatArray(0)
        buffer = null
        return synchronized(pcm) { pcm.toWhisper().also { pcm.clear() } }
    }

    /** stops and throws the audio away */
    fun cancel() {
        current = null
        thread?.join(1000)
        thread = null
        buffer?.let { synchronized(it) { it.clear() } }
        buffer = null
    }

    companion object {
        private const val TAG = "VoiceRecorder"
        private val RATES = listOf(VoiceAudio.WHISPER_RATE, 48000, 44100)

        fun hasPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
