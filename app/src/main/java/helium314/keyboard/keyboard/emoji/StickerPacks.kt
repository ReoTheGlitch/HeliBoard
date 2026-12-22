// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** an installed sticker pack, its stickers are the image files in [dir] */
internal class StickerPack(val dir: File, val title: String, val author: String) {
    val stickers: List<File> get() = dir.listFiles()?.filter { SavedGifs.mimeType(it) != null }?.sortedBy { it.name }.orEmpty()
}

/**
 * Sticker packs: installed from a Signal sticker pack link (signal.art/addstickers/#pack_id=…&pack_key=…, packs can be
 * found on signalstickers.org), or from a zip / .wastickers file with the images.
 * Each pack is a folder in files/sticker_packs, and is only removed by the user.
 */
internal object StickerPacks {
    private const val INFO_FILE = "pack.txt"
    private const val MAX_STICKERS = 1000
    /** "tray.png", "tray_icon.webp", but not "betrayal.png" or "iconic.png" */
    private val PACK_ICON = Regex("(?<![a-z])tray(?![a-z])|^icon(?![a-z])|^trayicon")
    private const val MAX_STICKER_SIZE = 5 * 1024 * 1024
    // Signal's CDN with a certificate from a public CA
    private const val SIGNAL_CDN = "https://cdn-ca.signal.org/stickers/"
    const val SIGNAL_CATALOG = "https://signalstickers.org"

    fun dir(context: Context) = File(context.filesDir, "sticker_packs").apply { mkdirs() }

    /** newest first */
    fun list(context: Context): List<StickerPack> = dir(context).listFiles()?.filter { !it.name.endsWith(".part") && !it.name.endsWith(".old") }?.mapNotNull { packDir ->
        val info = File(packDir, INFO_FILE).takeIf { it.isFile }?.readLines() ?: return@mapNotNull null
        StickerPack(packDir, info.getOrNull(0).orEmpty(), info.getOrNull(1).orEmpty())
    }?.sortedByDescending { File(it.dir, INFO_FILE).lastModified() }.orEmpty()

    fun remove(pack: StickerPack) = pack.dir.deleteRecursively()

    /** pack id and key from a Signal link, also from text with a link in it */
    fun parseSignalLink(text: String): Pair<String, String>? {
        val id = Regex("pack_id=([0-9a-fA-F]{32})").find(text)?.groupValues?.get(1) ?: return null
        val key = Regex("pack_key=([0-9a-fA-F]{64})").find(text)?.groupValues?.get(1) ?: return null
        return id.lowercase() to key.lowercase()
    }

    /** downloads a Signal sticker pack, [progress] is called with the number of stickers loaded and the total */
    fun installSignal(context: Context, packId: String, packKey: String, progress: (Int, Int) -> Unit = { _, _ -> }): StickerPack {
        val keys = signalKeys(hex(packKey))
        val manifest = SignalManifest.parse(signalDecrypt(GifHttp.get("$SIGNAL_CDN$packId/manifest.proto"), keys))
        if (manifest.stickerIds.isEmpty()) throw IOException("empty pack")
        val temp = File(dir(context), "signal-$packId.part").apply { deleteRecursively(); mkdirs() }
        try {
            manifest.stickerIds.distinct().take(MAX_STICKERS).forEachIndexed { i, id ->
                val bytes = signalDecrypt(GifHttp.get("$SIGNAL_CDN$packId/full/$id"), keys)
                val extension = imageExtension(bytes) ?: return@forEachIndexed
                File(temp, "%03d.%s".format(i, extension)).writeBytes(bytes)
                progress(i + 1, manifest.stickerIds.size)
            }
            return finish(context, temp, "signal-$packId", manifest.title, manifest.author)
        } finally {
            temp.deleteRecursively()
        }
    }

    /** a zip or .wastickers file with images, and maybe title.txt and author.txt */
    fun importZip(context: Context, input: InputStream, fallbackTitle: String): StickerPack {
        val temp = File(dir(context), "zip-${System.currentTimeMillis()}.part").apply { mkdirs() }
        try {
            var title = ""
            var author = ""
            var count = 0
            val digest = MessageDigest.getInstance("SHA-256")
            ZipInputStream(input).use { zip ->
                while (count < MAX_STICKERS) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name.substringAfterLast('/').lowercase()
                    val bytes = readLimited(zip, MAX_STICKER_SIZE) ?: continue
                    when {
                        name == "title.txt" -> title = String(bytes).trim().take(100)
                        name == "author.txt" -> author = String(bytes).trim().take(100)
                        // the icon of a WhatsApp pack is not a sticker
                        PACK_ICON.containsMatchIn(name) -> Unit
                        else -> {
                            val extension = imageExtension(bytes) ?: continue
                            digest.update(bytes)
                            // own names, nothing from the zip is used as a path
                            File(temp, "%03d.%s".format(count++, extension)).writeBytes(bytes)
                        }
                    }
                }
            }
            if (count == 0) throw IOException("no images")
            val id = digest.digest().take(8).joinToString("") { "%02x".format(it) }
            return finish(context, temp, "zip-$id", title.ifEmpty { fallbackTitle }, author)
        } finally {
            temp.deleteRecursively()
        }
    }

    fun titleFromUri(uri: Uri) = uri.lastPathSegment.orEmpty().substringAfterLast('/').substringAfterLast(':')
        .substringBeforeLast('.').ifBlank { "Stickers" }

    /** moves the loaded pack into place, a pack that is installed again replaces the old one */
    private fun finish(context: Context, temp: File, name: String, title: String, author: String): StickerPack {
        File(temp, INFO_FILE).writeText(title.replace('\n', ' ') + "\n" + author.replace('\n', ' ') + "\n")
        val target = File(dir(context), name)
        // the pack that was there stays until the new one is in place
        val old = File(dir(context), "$name.old")
        old.deleteRecursively()
        if (target.exists() && !target.renameTo(old)) throw IOException("can't replace the pack")
        try {
            if (!temp.renameTo(target)) {
                target.mkdirs()
                temp.listFiles()?.forEach { it.copyTo(File(target, it.name), true) }
            }
        } catch (e: Exception) {
            target.deleteRecursively()
            old.renameTo(target)
            throw e
        }
        old.deleteRecursively()
        File(target, INFO_FILE).setLastModified(System.currentTimeMillis())
        return StickerPack(target, title, author)
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }

    /** the file type from the first bytes, null if it's not an image that can be sent */
    fun imageExtension(bytes: ByteArray): String? {
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            bytes.size >= 12 && starts(0x52, 0x49, 0x46, 0x46) && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
            starts(0x89, 0x50, 0x4E, 0x47) -> "png"
            starts(0x47, 0x49, 0x46, 0x38) -> "gif"
            starts(0xFF, 0xD8, 0xFF) -> "jpg"
            else -> null
        }
    }

    // Signal: the pack key gives an AES key and a MAC key with HKDF, each file is iv + AES-CBC data + HMAC-SHA256
    private class SignalKeys(val aes: ByteArray, val mac: ByteArray)

    private fun signalKeys(packKey: ByteArray): SignalKeys {
        val prk = hmac(ByteArray(32), packKey)
        val first = hmac(prk, "Sticker Pack".toByteArray() + 1)
        val second = hmac(prk, first + "Sticker Pack".toByteArray() + 2)
        return SignalKeys(first, second)
    }

    private fun signalDecrypt(data: ByteArray, keys: SignalKeys): ByteArray {
        if (data.size < 16 + 16 + 32) throw IOException("too short")
        val body = data.copyOfRange(0, data.size - 32)
        val mac = data.copyOfRange(data.size - 32, data.size)
        if (!MessageDigest.isEqual(hmac(keys.mac, body), mac)) throw IOException("wrong pack key")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.aes, "AES"), IvParameterSpec(body, 0, 16))
        return cipher.doFinal(body, 16, body.size - 16)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    private operator fun ByteArray.plus(b: Int) = this + byteArrayOf(b.toByte())

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** the few fields of Signal's pack manifest (protobuf) that are needed: title = 1, author = 2, stickers = 4 { id = 1 } */
internal class SignalManifest(val title: String, val author: String, val stickerIds: List<Int>) {
    companion object {
        fun parse(bytes: ByteArray): SignalManifest {
            var title = ""
            var author = ""
            val ids = mutableListOf<Int>()
            ProtoReader(bytes).forEachField { field, reader, value ->
                when (field) {
                    1 -> title = String(reader.bytes(value!!))
                    2 -> author = String(reader.bytes(value!!))
                    4 -> ProtoReader(reader.bytes(value!!)).forEachField { f, r, v -> if (f == 1 && v == null) ids.add(r.lastVarint.toInt()) }
                }
            }
            return SignalManifest(title, author, ids)
        }
    }
}

/** reads protobuf fields; length-delimited fields come with their range, varints with null and the value in [lastVarint] */
internal class ProtoReader(private val data: ByteArray) {
    private var pos = 0
    var lastVarint = 0L
        private set

    fun bytes(range: IntRange) = data.copyOfRange(range.first, range.last + 1)

    fun forEachField(block: (Int, ProtoReader, IntRange?) -> Unit) {
        while (pos < data.size) {
            val tag = varint()
            val field = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> { lastVarint = varint(); block(field, this, null) }
                1 -> pos += 8
                2 -> {
                    val length = varint().toInt()
                    if (length < 0 || pos + length > data.size) throw IOException("bad manifest")
                    val range = pos until pos + length
                    pos += length
                    block(field, this, range)
                }
                5 -> pos += 4
                else -> throw IOException("bad manifest")
            }
        }
    }

    private fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= data.size || shift > 63) throw IOException("bad manifest")
            val b = data[pos++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }
}
