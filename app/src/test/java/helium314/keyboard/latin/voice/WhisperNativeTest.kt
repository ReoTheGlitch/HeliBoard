// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * needs the library built for this computer with whisper-android/build.sh, and a model and the sample of
 * whisper.cpp: whisper-android/build/ggml-tiny-q5_1.bin and whisper-android/whisper.cpp/samples/jfk.wav
 */
class WhisperNativeTest {
    private val lib = File("../whisper-android/build/host/libwhisper_jni.so")
    private val model = File("../whisper-android/build/ggml-tiny-q5_1.bin")
    private val wav = File("../whisper-android/whisper.cpp/samples/jfk.wav")

    @Before
    fun load() {
        assumeTrue("whisper is not built for this computer", lib.exists() && model.exists() && wav.exists())
        WhisperNative.loadFrom(lib.absolutePath)
    }

    /** 16 kHz mono 16-bit wav, as the recorder gives it */
    private fun samples(): FloatArray {
        val bytes = wav.readBytes()
        val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val shorts = ShortArray(pcm.remaining()).also { pcm.get(it) }
        val buffer = PcmBuffer(VoiceAudio.WHISPER_RATE)
        buffer.append(shorts)
        return buffer.toWhisper()
    }

    @Test
    fun transcribes() {
        val engine = WhisperEngine.open(model)!!
        val text = engine.transcribe(samples(), "en", VoiceText.prompt("en"), 2)!!
        engine.close()
        assertTrue("ask not what your country can do for you" in text.lowercase(), text)
    }

    @Test
    fun autoLanguage() {
        WhisperEngine.open(model)!!.use { engine ->
            val text = engine.transcribe(samples(), "auto", "", 2)!!
            assertTrue("country" in text.lowercase(), text)
        }
    }

    @Test
    fun notAModel() {
        val file = File.createTempFile("not-a-model", ".bin").apply { writeText("nope"); deleteOnExit() }
        assertNull(WhisperEngine.open(file))
    }
}
