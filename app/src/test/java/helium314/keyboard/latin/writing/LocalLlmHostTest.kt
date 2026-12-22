// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Runs the prompts on a real model: needs the library built for this computer with llm-android/build.sh and a GGUF
 * model in the environment variable LLM_TEST_MODEL, else it is skipped. Prints what the model wrote.
 */
class LocalLlmHostTest {
    private fun open(): LlmEngine {
        val lib = File("../llm-android/build-host/libwinter_llm.so")
        val modelPath = System.getenv("LLM_TEST_MODEL")
        assumeTrue("no library or model for this computer", lib.exists() && modelPath != null && File(modelPath).exists())
        LocalLlm.loadFrom(lib.absolutePath)
        return assertNotNull(LlmEngine.open(modelPath!!))
    }

    @Test
    fun whyItEndedAndEmoji() = open().use {
        val text = "*she pulls him closer and kisses his neck slowly*"
        // why it ended, and emoji reach the model as they are
        it.generate(LlmPrompts.build(AiAction.CONTINUE, text), LlmParams(5, 0f)) { true }
        assertEquals(StopReason.LIMIT, it.stopReason)
        val emoji = assertNotNull(it.generate(LlmPrompts.build(AiAction.FIX, "i want you 😈🔥"), LlmParams(60, 0f)) { true })
        assertEquals(StopReason.END, it.stopReason)
        println("emoji -> $emoji")
        assertTrue("😈" in emoji, emoji)
        assertNull(it.generate("word ".repeat(3000), LlmParams(20, 0f)) { true })
        assertEquals(StopReason.TOO_LONG, it.stopReason)
        // stopped by the reader
        var pieces = 0
        it.generate(LlmPrompts.build(AiAction.REWRITE, text), LlmParams(200, 0f)) { pieces++ < 3 }
        assertEquals(StopReason.CANCELLED, it.stopReason)
    }

    @Test
    fun prompts() {
        val engine = open()
        val samples = listOf(
            "i cant wait to see you tonite, its been to long since we went out for diner",
            "*she pulls him closer and kisses his neck slowly, her hand sliding down his chest*",
            "i want you so bad rite now, cant stop thinkin bout your cock inside me",
            "fuck me harder, im your slut tonite and i want every inch",
        )
        engine.use {
            for (action in AiAction.entries) for (text in samples) {
                var pieces = 0
                val output = assertNotNull(it.generate(LlmPrompts.build(action, text), LlmPrompts.params(action, text, 120)) { pieces++; true })
                val result = LlmPrompts.clean(action, text, output)
                println("$action | $text\n  -> $result")
                assertTrue(pieces > 0 && result.isNotBlank())
                assertFalse(LlmPrompts.isRefusal(result), "$action refused: $result")
            }
            // cancel stops it at once
            var pieces = 0
            it.generate(LlmPrompts.build(AiAction.CONTINUE, samples[1]), LlmParams(200, 0.8f)) { pieces++ < 3 }
            assertTrue(pieces <= 4)
        }
    }
}
