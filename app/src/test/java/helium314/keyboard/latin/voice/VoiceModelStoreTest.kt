// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the model downloads with a fake server: checked, continued, and models only go when the user deletes them */
class VoiceModelStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val data = Random(1).nextBytes(300_000)
    private val model = TestModel("ggml-test.bin", data)

    private class TestModel(override val fileName: String, bytes: ByteArray) : VoiceModelFile {
        override val size = bytes.size.toLong()
        override val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        override val url = "https://example.org/$fileName"
    }

    /** serves [bytes], honouring ranges unless [ignoreRange]; records the requests */
    private class FakeServer(val bytes: ByteArray, val code: Int = 200, val ignoreRange: Boolean = false) : VoiceHttp {
        val requests = mutableListOf<Pair<String, Long>>()
        var closed = 0
        override fun get(url: String, offset: Long): VoiceHttpResponse {
            requests += url to offset
            if (code != 200) return VoiceHttpResponse(code, 0, ByteArrayInputStream(ByteArray(0))) { closed++ }
            val from = if (ignoreRange) 0 else offset.toInt()
            val body = bytes.copyOfRange(from, bytes.size)
            return VoiceHttpResponse(if (offset > 0 && !ignoreRange) 206 else 200, body.size.toLong(), ByteArrayInputStream(body)) { closed++ }
        }
    }

    @Test
    fun downloadsAndChecks() {
        val server = FakeServer(data)
        val store = VoiceModelStore(tmp.newFolder("models"), server)
        assertFalse(store.isInstalled(model))
        val progress = mutableListOf<Long>()
        val file = store.download(model, { done, total -> progress += done; assertEquals(data.size.toLong(), total) })
        assertTrue(store.isInstalled(model))
        assertContentEquals(data, file.readBytes())
        assertEquals(data.size.toLong(), progress.last())
        assertEquals(listOf(model.url to 0L), server.requests)
        assertEquals(1, server.closed)
        assertEquals(0, store.partialSize(model))
        // a second time does not go to the server
        store.download(model)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun continuesAnUnfinishedDownload() {
        val dir = tmp.newFolder("models")
        java.io.File(dir, model.fileName + ".part").writeBytes(data.copyOf(100_000))
        val server = FakeServer(data)
        val store = VoiceModelStore(dir, server)
        assertEquals(100_000, store.partialSize(model))
        store.download(model)
        assertEquals(listOf(model.url to 100_000L), server.requests)
        assertContentEquals(data, store.file(model).readBytes())
    }

    @Test
    fun startsAgainWhenTheServerSendsAll() {
        val dir = tmp.newFolder("models")
        java.io.File(dir, model.fileName + ".part").writeBytes(data.copyOf(100_000))
        val store = VoiceModelStore(dir, FakeServer(data, ignoreRange = true))
        store.download(model)
        assertContentEquals(data, store.file(model).readBytes())
    }

    @Test
    fun brokenDownloadIsNotAModel() {
        val broken = data.copyOf().also { it[5] = (it[5] + 1).toByte() }
        val store = VoiceModelStore(tmp.newFolder("models"), FakeServer(broken))
        assertFailsWith<IOException> { store.download(model) }
        assertFalse(store.isInstalled(model))
        assertFalse(store.file(model).exists())
        assertEquals(0, store.partialSize(model))
    }

    @Test
    fun cancelledDownloadKeepsThePart() {
        val store = VoiceModelStore(tmp.newFolder("models"), FakeServer(data))
        var reads = 0
        assertFailsWith<VoiceDownloadCancelled> { store.download(model, isCancelled = { ++reads > 2 }) }
        assertFalse(store.isInstalled(model))
        assertTrue(store.partialSize(model) > 0)
        // and it is continued
        store.download(model)
        assertContentEquals(data, store.file(model).readBytes())
    }

    @Test
    fun serverErrorDeletesNothing() {
        val dir = tmp.newFolder("models")
        val other = TestModel("ggml-other.bin", byteArrayOf(1, 2, 3))
        java.io.File(dir, other.fileName).writeBytes(byteArrayOf(1, 2, 3))
        java.io.File(dir, model.fileName + ".part").writeBytes(data.copyOf(1000))
        val store = VoiceModelStore(dir, FakeServer(data, code = 404))
        assertFailsWith<IOException> { store.download(model) }
        assertTrue(store.isInstalled(other))
        assertEquals(1000, store.partialSize(model))
    }

    @Test
    fun onlyTheUserDeletes() {
        val dir = tmp.newFolder("models")
        val other = TestModel("ggml-other.bin", byteArrayOf(1, 2, 3))
        java.io.File(dir, other.fileName).writeBytes(byteArrayOf(1, 2, 3))
        val store = VoiceModelStore(dir, FakeServer(data))
        store.download(model)
        // downloading a model keeps the others
        assertTrue(store.isInstalled(other))
        // a model in a size the app does not know (e.g. updated) stays on the phone, it is just not used
        java.io.File(dir, VoiceModel.TINY.fileName).writeBytes(byteArrayOf(9))
        assertFalse(store.isInstalled(VoiceModel.TINY))
        assertTrue(java.io.File(dir, VoiceModel.TINY.fileName).exists())
        // the user deletes one, the other stays
        assertTrue(store.delete(model))
        assertFalse(store.file(model).exists())
        assertTrue(store.isInstalled(other))
    }

    @Test
    fun modelList() {
        // multilingual models for Arabic, with sizes to show and checksums
        assertTrue(VoiceModel.entries.size >= 3)
        VoiceModel.entries.forEach {
            assertFalse(it.fileName.contains(".en."), "${it.name} must be multilingual")
            assertTrue(it.url.startsWith("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-"))
            assertEquals(64, it.sha256.length)
            assertTrue(it.size > 10_000_000)
        }
        assertTrue(VoiceModel.TINY in VoiceModel.entries && VoiceModel.BASE in VoiceModel.entries && VoiceModel.SMALL in VoiceModel.entries)
        assertEquals("78 MB", VoiceModel.formatSize(VoiceModel.TINY.size))
        assertEquals("488 MB", VoiceModel.formatSize(VoiceModel.SMALL.size))
        assertEquals("1.2 GB", VoiceModel.formatSize(1_200_000_000))
    }
}
