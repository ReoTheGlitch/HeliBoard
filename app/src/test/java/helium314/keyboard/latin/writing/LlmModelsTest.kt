// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the download, list and delete of models, with a server that is not real */
@RunWith(RobolectricTestRunner::class)
class LlmModelsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(context.cacheDir, "llm-test").apply { deleteRecursively(); mkdirs() }
    private val data = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val model = LlmModel("test", "Test", "https://example.com/test.gguf", "test.gguf", data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }, 100, "Apache-2.0", false)

    /** answers like a server, and remembers what was asked */
    private inner class FakeServer(var code: Int = 200, var body: ByteArray = data, var ranges: Boolean = true, var failAfter: Int = -1) : HttpFetcher {
        val requests = mutableListOf<Pair<String, Long>>()
        override fun open(url: String, from: Long): HttpReply {
            requests += url to from
            if (code != 200) return HttpReply(code, -1, ByteArrayInputStream(ByteArray(0)))
            val partial = ranges && from > 0
            val bytes = if (partial) body.copyOfRange(from.toInt(), body.size) else body
            var stream: InputStream = ByteArrayInputStream(bytes)
            if (failAfter >= 0) stream = object : InputStream() {
                var read = 0
                val inner = ByteArrayInputStream(bytes)
                override fun read(): Int {
                    if (read++ >= failAfter) throw IOException("connection lost")
                    return inner.read()
                }
            }
            return HttpReply(if (partial) 206 else 200, bytes.size.toLong(), stream)
        }
    }

    private fun download(server: HttpFetcher, cancelled: () -> Boolean = { false }, progress: MutableList<Long> = mutableListOf()) =
        LlmDownloader(server).download(model, dir, { done, _ -> progress += done }, cancelled)

    @Test
    fun downloadsAndChecks() {
        val server = FakeServer()
        val progress = mutableListOf<Long>()
        assertEquals(LlmDownloader.Result.DONE, download(server, progress = progress))
        assertEquals(listOf(model.url to 0L), server.requests)
        assertTrue(data.contentEquals(LlmModels.file(dir, model).readBytes()))
        assertFalse(LlmModels.partFile(dir, model).exists())
        assertEquals(data.size.toLong(), progress.last())
        assertTrue(LlmModels.isDownloaded(dir, model))
        // already there: nothing is downloaded again
        assertEquals(LlmDownloader.Result.DONE, download(server))
        assertEquals(1, server.requests.size)
    }

    @Test
    fun goesOnWhereItStopped() {
        val server = FakeServer(failAfter = 100_000)
        assertEquals(LlmDownloader.Result.FAILED, download(server))
        assertEquals(100_000L, LlmModels.partFile(dir, model).length())
        assertFalse(LlmModels.isDownloaded(dir, model))
        server.failAfter = -1
        assertEquals(LlmDownloader.Result.DONE, download(server))
        assertEquals(100_000L, server.requests.last().second)
        assertTrue(data.contentEquals(LlmModels.file(dir, model).readBytes()))
    }

    @Test
    fun serverWithoutRangesSendsAll() {
        val server = FakeServer(failAfter = 50_000, ranges = false)
        download(server)
        server.failAfter = -1
        assertEquals(LlmDownloader.Result.DONE, download(server))
        assertTrue(data.contentEquals(LlmModels.file(dir, model).readBytes()))
    }

    @Test
    fun damagedFileIsNotUsed() {
        val bad = data.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        assertEquals(LlmDownloader.Result.BAD_FILE, download(FakeServer(body = bad)))
        assertFalse(LlmModels.file(dir, model).exists())
        assertFalse(LlmModels.partFile(dir, model).exists())
    }

    @Test
    fun httpError() {
        assertEquals(LlmDownloader.Result.FAILED, download(FakeServer(code = 404)))
        assertFalse(LlmModels.file(dir, model).exists())
    }

    @Test
    fun errorPageIsNotAppended() {
        LlmModels.partFile(dir, model).writeBytes(data.copyOf(1000))
        val server = HttpFetcher { _, _ -> HttpReply(416, 5, ByteArrayInputStream("error".toByteArray())) }
        assertEquals(LlmDownloader.Result.FAILED, download(server))
        assertFalse(LlmModels.partFile(dir, model).exists()) // starts again
    }

    @Test
    fun startedAgainWhileTheOldOneStops() {
        LlmModels.dir(context).deleteRecursively()
        val open = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        val reading = java.util.concurrent.CountDownLatch(1)
        val goOn = java.util.concurrent.CountDownLatch(1)
        LlmDownloads.fetcher = HttpFetcher { _, from ->
            most.accumulateAndGet(open.incrementAndGet(), ::maxOf)
            HttpReply(if (from > 0) 206 else 200, -1, object : InputStream() {
                val inner = ByteArrayInputStream(data.copyOfRange(from.toInt(), data.size))
                override fun read() = inner.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    reading.countDown()
                    goOn.await() // a slow server
                    return inner.read(b, off, len)
                }
                override fun close() { open.decrementAndGet() }
            })
        }
        try {
            LlmDownloads.start(context, model)
            reading.await()
            LlmDownloads.cancel(model)
            assertFalse(LlmDownloads.isRunning(model))
            assertEquals(LlmDownloader.Result.CANCELLED, LlmDownloads.states.value[model.id]?.result)
            LlmDownloads.start(context, model)
            LlmDownloads.cancel(model)
            LlmDownloads.start(context, model)
            assertTrue(LlmDownloads.isRunning(model))
            Thread.sleep(100)
            goOn.countDown()
            repeat(500) { if (LlmDownloads.states.value[model.id]?.result == null) Thread.sleep(10) }
            assertEquals(LlmDownloader.Result.DONE, LlmDownloads.states.value[model.id]?.result)
            assertEquals(1, most.get()) // never two at a time
            assertTrue(data.contentEquals(LlmModels.file(LlmModels.dir(context), model).readBytes()))
        } finally {
            LlmDownloads.fetcher = UrlFetcher
        }
    }

    @Test
    fun processorsThatCanRunIt() {
        val old = "Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 cpuid" // Cortex-A53, A73
        val new = "Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp"
        assertEquals(false, LocalLlm.canRun(listOf("processor\t: 0", old)))
        assertEquals(true, LocalLlm.canRun(listOf("processor\t: 0", new, "processor\t: 1", new)))
        assertEquals(false, LocalLlm.canRun(listOf(new, old)))
        assertNull(LocalLlm.canRun(emptyList()))
    }

    @Test
    fun freeSpace() {
        assertEquals(0, LlmModels.missingSpace(File(dir, "not/there"), model))
        assertTrue(LlmModels.missingSpace(dir, model.copy(size = Long.MAX_VALUE / 2)) > 0)
    }

    @Test
    fun cancel() {
        var reads = 0
        assertEquals(LlmDownloader.Result.CANCELLED, download(FakeServer(), cancelled = { reads++ > 2 }))
        assertFalse(LlmModels.isDownloaded(dir, model))
        assertTrue(LlmModels.partFile(dir, model).length() in 1 until data.size)
    }

    @Test
    fun listSelectAndDelete() {
        val dir = LlmModels.dir(context).apply { deleteRecursively(); mkdirs() }
        assertTrue(dir.path.startsWith(context.noBackupFilesDir.path)) // not in the backup
        assertNull(LlmModels.selected(context))
        val (small, big) = LlmModels.ALL[0] to LlmModels.ALL[1]
        // files of the right size count as downloaded (sparse, so the test is fast)
        fun fake(m: LlmModel) = RandomAccessFile(LlmModels.file(dir, m), "rw").use { it.setLength(m.size) }
        fake(big)
        RandomAccessFile(LlmModels.partFile(dir, small), "rw").use { it.setLength(10) }
        assertEquals(listOf(big), LlmModels.downloaded(dir))
        assertEquals(big, LlmModels.selected(context))
        fake(small)
        assertEquals(listOf(small, big), LlmModels.downloaded(dir))
        LlmModels.select(context, big)
        assertEquals(big, LlmModels.selected(context))
        LlmModels.delete(dir, big)
        assertEquals(small, LlmModels.selected(context))
        LlmModels.delete(dir, small)
        assertFalse(LlmModels.partFile(dir, small).exists())
        assertTrue(LlmModels.downloaded(dir).isEmpty())
    }

    @Test
    fun catalog() {
        assertEquals(LlmModels.ALL.size, LlmModels.ALL.map { it.id }.toSet().size)
        LlmModels.ALL.forEach {
            assertTrue(it.url.startsWith("https://huggingface.co/") && it.url.endsWith(".gguf"), it.url)
            assertEquals(64, it.sha256.length)
            assertEquals("Apache-2.0", it.licence)
            assertTrue(it.ramMb * 1_000_000L > it.size)
        }
    }
}
