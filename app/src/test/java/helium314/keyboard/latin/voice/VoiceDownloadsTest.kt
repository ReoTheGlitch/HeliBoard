// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class VoiceDownloadsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue(System.currentTimeMillis() < end, "took too long")
            Thread.sleep(5)
        }
    }

    /** the stopped download still waits for the server when it is started again */
    @Test
    fun stopAndStartAgain() {
        val model = VoiceModel.entries.first()
        val requests = AtomicInteger()
        val answers = List(2) { CountDownLatch(1) }
        val store = VoiceModelStore(tmp.newFolder(), object : VoiceHttp {
            override fun get(url: String, offset: Long): VoiceHttpResponse {
                answers[requests.getAndIncrement()].await(10, TimeUnit.SECONDS)
                throw IOException("server gone")
            }
        })
        VoiceDownloads.start(store, model)
        waitUntil { requests.get() == 1 }
        VoiceDownloads.stop(model)
        assertFalse(VoiceDownloads.states.value[model]!!.running)

        VoiceDownloads.start(store, model)
        assertTrue(VoiceDownloads.isRunning(model))
        Thread.sleep(100)
        assertEquals(1, requests.get(), "not two at the same time")
        answers[0].countDown()
        waitUntil { requests.get() == 2 }
        assertTrue(VoiceDownloads.isRunning(model), "the end of the old one does not stop the new one")
        assertTrue(VoiceDownloads.states.value[model]!!.running)
        assertEquals(null, VoiceDownloads.states.value[model]!!.error)

        answers[1].countDown()
        waitUntil { !VoiceDownloads.isRunning(model) }
        assertEquals("server gone", VoiceDownloads.states.value[model]!!.error)
        VoiceDownloads.forget(model)
    }
}
