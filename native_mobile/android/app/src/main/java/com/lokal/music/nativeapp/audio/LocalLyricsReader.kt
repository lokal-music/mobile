package com.lokal.music.nativeapp.audio

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Local lyrics loader matching Flutter's sidecar + embedded tag resolution order:
 * 1. Sibling sidecar files (`.ttml`, `.elrc`, `.lrc`, `.txt`, `.xml`, `.LRC`, `.TXT`, `.XML`)
 * 2. Embedded metadata tags: FLAC VORBIS_COMMENT, ID3v2 USLT/TXXX, MP4 ©lyr, Ogg comment packet
 */
object LocalLyricsReader {
    private val SIDECAR_EXTS = listOf("ttml", "elrc", "lrc", "txt", "xml", "LRC", "TXT", "XML")
    private val VORBIS_LYRIC_KEYS = listOf(
        "LOKAL_LYRICS",
        "SYNCEDLYRICS",
        "SYNCED_LYRICS",
        "LYRICS",
        "UNSYNCEDLYRICS",
        "UNSYNCED_LYRICS"
    )
    private const val MAX_HEADER_READ = 2 * 1024 * 1024 // 2 MB cap per metadata scan

    fun readLocalLyrics(context: Context, trackUri: String): Pair<String, String>? {
        if (trackUri.isBlank() || trackUri.startsWith("http://") || trackUri.startsWith("https://")) {
            return null
        }

        val fsPath = resolveFilePath(context, trackUri)
        if (!fsPath.isNullOrBlank()) {
            readSidecarLyrics(fsPath)?.let { return it to "local:sidecar" }
        }

        // Embedded tag extraction from stream (works for content://, file://, and absolute paths)
        val embedded = runCatching {
            openTrackStream(context, trackUri)?.use { stream ->
                readEmbeddedFromStream(stream)
            }
        }.getOrNull()
        if (!embedded.isNullOrBlank()) {
            return embedded to "local:embedded"
        }

        return null
    }

    private fun resolveFilePath(context: Context, uriStr: String): String? {
        if (uriStr.startsWith("/")) return uriStr
        if (uriStr.startsWith("file://")) return runCatching { Uri.parse(uriStr).path }.getOrNull()
        if (uriStr.startsWith("content://")) {
            return runCatching {
                @Suppress("DEPRECATION")
                context.contentResolver.query(
                    Uri.parse(uriStr),
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        @Suppress("DEPRECATION")
                        val col = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                        if (col >= 0) cursor.getString(col) else null
                    } else null
                }
            }.getOrNull()
        }
        return null
    }

    private fun readSidecarLyrics(audioPath: String): String? {
        val file = File(audioPath)
        val dot = file.name.lastIndexOf('.')
        val baseName = if (dot > 0) file.name.substring(0, dot) else file.name
        val parent = file.parentFile ?: return null
        for (ext in SIDECAR_EXTS) {
            val candidate = File(parent, "$baseName.$ext")
            if (candidate.exists() && candidate.isFile && candidate.length() in 1L..1_048_576L) {
                val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: continue
                val text = decodeUtf8OrLatin1(bytes).trim()
                if (text.isNotEmpty()) return text
            }
        }
        return null
    }

    private fun openTrackStream(context: Context, uriStr: String): InputStream? {
        return when {
            uriStr.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(uriStr))
            uriStr.startsWith("file://") -> Uri.parse(uriStr).path?.let { File(it).inputStream() }
            uriStr.startsWith("/") -> File(uriStr).takeIf { it.exists() }?.inputStream()
            else -> null
        }
    }

    private fun decodeUtf8OrLatin1(bytes: ByteArray): String {
        val cleaned = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            bytes.copyOfRange(3, bytes.size)
        } else bytes
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(cleaned)).toString()
        } catch (_: Throwable) {
            String(cleaned, Charsets.ISO_8859_1)
        }
    }

    private fun readEmbeddedFromStream(stream: InputStream): String? {
        val buf = readUpTo(stream, MAX_HEADER_READ)
        if (buf.size < 12) return null

        // 1. FLAC ("fLaC")
        if (buf[0] == 'f'.code.toByte() && buf[1] == 'L'.code.toByte() &&
            buf[2] == 'a'.code.toByte() && buf[3] == 'C'.code.toByte()
        ) {
            parseFlacVorbisLyrics(buf)?.let { return it }
        }

        // 2. ID3v2 ("ID3")
        if (buf[0] == 'I'.code.toByte() && buf[1] == 'D'.code.toByte() && buf[2] == '3'.code.toByte()) {
            parseId3v2Lyrics(buf)?.let { return it }
        }

        // 3. MP4 / M4A ("ftyp")
        if (buf.size > 12 &&
            buf[4] == 'f'.code.toByte() && buf[5] == 't'.code.toByte() &&
            buf[6] == 'y'.code.toByte() && buf[7] == 'p'.code.toByte()
        ) {
            parseMp4Lyrics(buf)?.let { return it }
        }

        // 4. Ogg ("OggS")
        if (buf[0] == 'O'.code.toByte() && buf[1] == 'g'.code.toByte() &&
            buf[2] == 'g'.code.toByte() && buf[3] == 'S'.code.toByte()
        ) {
            parseOggVorbisCommentLyrics(buf)?.let { return it }
        }

        return null
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 65536))
        val tmp = ByteArray(16384)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(tmp, 0, minOf(tmp.size, maxBytes - total))
            if (n <= 0) break
            out.write(tmp, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    private fun parseFlacVorbisLyrics(data: ByteArray): String? {
        var offset = 4
        while (offset + 4 <= data.size) {
            val header = data[offset].toInt() and 0xFF
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val length = ((data[offset + 1].toInt() and 0xFF) shl 16) or
                ((data[offset + 2].toInt() and 0xFF) shl 8) or
                (data[offset + 3].toInt() and 0xFF)
            offset += 4
            if (offset + length > data.size) break
            if (blockType == 4) { // VORBIS_COMMENT
                extractVorbisCommentLyrics(data, offset, length)?.let { return it }
            }
            offset += length
            if (isLast) break
        }
        return null
    }

    private fun extractVorbisCommentLyrics(data: ByteArray, start: Int, length: Int): String? {
        if (length < 8) return null
        val bb = ByteBuffer.wrap(data, start, length).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = bb.int
        if (vendorLen < 0 || bb.remaining() < vendorLen + 4) return null
        bb.position(bb.position() + vendorLen)
        val count = bb.int
        if (count < 0 || count > 10_000) return null

        val found = HashMap<String, String>()
        for (i in 0 until count) {
            if (bb.remaining() < 4) break
            val entryLen = bb.int
            if (entryLen < 0 || bb.remaining() < entryLen) break
            val entryBytes = ByteArray(entryLen)
            bb.get(entryBytes)
            val entry = String(entryBytes, Charsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                if (key in VORBIS_LYRIC_KEYS) {
                    val v = entry.substring(eq + 1).trim()
                    if (v.isNotEmpty()) found[key] = v
                }
            }
        }
        // Prefer private LOKAL_LYRICS JSON or best synced tag
        found["LOKAL_LYRICS"]?.let { rawJson ->
            runCatching {
                val obj = org.json.JSONObject(rawJson)
                val lrc = obj.optString("lrc").ifBlank { obj.optString("ttml") }
                if (lrc.isNotBlank()) return lrc
            }
        }
        for (key in VORBIS_LYRIC_KEYS) {
            val v = found[key]
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun parseId3v2Lyrics(data: ByteArray): String? {
        if (data.size < 10) return null
        val major = data[3].toInt() and 0xFF
        val flags = data[5].toInt() and 0xFF
        val tagSize = syncsafeInt(data, 6)
        val end = minOf(data.size, 10 + tagSize)
        var pos = 10
        if ((flags and 0x40) != 0 && pos + 4 <= end) {
            val extSize = if (major == 4) syncsafeInt(data, pos) else bigEndianInt(data, pos)
            pos += extSize
        }
        while (pos + 10 <= end) {
            if (data[pos] == 0.toByte()) break
            val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
            val frameSize = if (major == 4) syncsafeInt(data, pos + 4) else bigEndianInt(data, pos + 4)
            pos += 10
            if (frameSize <= 0 || pos + frameSize > end) break
            if (frameId == "USLT") {
                val encByte = data[pos].toInt() and 0xFF
                val cs = id3Charset(encByte)
                var bodyPos = pos + 4 // skip encoding (1) + language (3)
                val termLen = if (encByte == 1 || encByte == 2) 2 else 1
                // Skip content descriptor terminated by null
                while (bodyPos + termLen <= pos + frameSize) {
                    val isNull = if (termLen == 2) data[bodyPos] == 0.toByte() && data[bodyPos + 1] == 0.toByte() else data[bodyPos] == 0.toByte()
                    if (isNull) {
                        bodyPos += termLen
                        break
                    }
                    bodyPos += termLen
                }
                if (bodyPos < pos + frameSize) {
                    val text = String(data, bodyPos, pos + frameSize - bodyPos, cs).trim().trim('\u0000')
                    if (text.isNotEmpty()) return text
                }
            }
            pos += frameSize
        }
        return null
    }

    private fun parseMp4Lyrics(data: ByteArray): String? {
        // Lightweight scan for ©lyr atom followed by `data` atom
        val target = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        var idx = 8
        while (idx + 24 < data.size) {
            if (data[idx] == target[0] && data[idx + 1] == target[1] &&
                data[idx + 2] == target[2] && data[idx + 3] == target[3]
            ) {
                val atomLen = bigEndianInt(data, idx - 4)
                val dataAtomStart = idx + 4
                if (atomLen > 16 && dataAtomStart + 16 < data.size &&
                    data[dataAtomStart + 4] == 'd'.code.toByte() &&
                    data[dataAtomStart + 5] == 'a'.code.toByte() &&
                    data[dataAtomStart + 6] == 't'.code.toByte() &&
                    data[dataAtomStart + 7] == 'a'.code.toByte()
                ) {
                    val dLen = bigEndianInt(data, dataAtomStart)
                    val payloadStart = dataAtomStart + 16
                    val payloadLen = dLen - 16
                    if (payloadLen > 0 && payloadStart + payloadLen <= data.size) {
                        val txt = String(data, payloadStart, payloadLen, Charsets.UTF_8).trim()
                        if (txt.isNotEmpty()) return txt
                    }
                }
            }
            idx++
        }
        return null
    }

    private fun parseOggVorbisCommentLyrics(data: ByteArray): String? {
        val marker = "vorbis".toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until data.size - 16) {
            if (data[i] == 3.toByte() &&
                data[i + 1] == marker[0] && data[i + 2] == marker[1] && data[i + 3] == marker[2] &&
                data[i + 4] == marker[3] && data[i + 5] == marker[4] && data[i + 6] == marker[5]
            ) {
                return extractVorbisCommentLyrics(data, i + 7, data.size - (i + 7))
            }
        }
        return null
    }

    private fun syncsafeInt(data: ByteArray, off: Int): Int =
        ((data[off].toInt() and 0x7F) shl 21) or
            ((data[off + 1].toInt() and 0x7F) shl 14) or
            ((data[off + 2].toInt() and 0x7F) shl 7) or
            (data[off + 3].toInt() and 0x7F)

    private fun bigEndianInt(data: ByteArray, off: Int): Int =
        ((data[off].toInt() and 0xFF) shl 24) or
            ((data[off + 1].toInt() and 0xFF) shl 16) or
            ((data[off + 2].toInt() and 0xFF) shl 8) or
            (data[off + 3].toInt() and 0xFF)

    private fun id3Charset(b: Int): Charset = when (b) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }
}
