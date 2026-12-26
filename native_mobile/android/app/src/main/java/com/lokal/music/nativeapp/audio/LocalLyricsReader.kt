package com.lokal.music.nativeapp.audio

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Local lyrics loader matching Flutter's sidecar + embedded tag resolution order:
 * 1. Sibling sidecar files (`.ttml`, `.elrc`, `.lrc`, `.txt`, `.xml` — filesystem + MediaStore Scoped Storage fallback)
 * 2. Embedded metadata tags:
 *    - FLAC VORBIS_COMMENT (`LOKAL_LYRICS`, `SYNCEDLYRICS`, `SYNCED_LYRICS`, `LYRICS`, `UNSYNCEDLYRICS`, `UNSYNCED_LYRICS`)
 *    - ID3v2.3 / ID3v2.4 `USLT`, `SYLT`, and `TXXX` (with proper UTF-16LE/BE BOM inheritance, unsynchronisation, and Data Length Indicator handling)
 *    - MP4 / M4A `©lyr` atom (scans BOTH head 2 MB AND tail 2 MB so end-of-file `moov` boxes are always found)
 *    - Ogg Vorbis / Opus comment packets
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
    private const val MAX_HEADER_READ = 2 * 1024 * 1024 // 2 MB cap per head/tail scan

    fun readLocalLyrics(context: Context, trackUri: String): Pair<String, String>? {
        if (trackUri.isBlank() || trackUri.startsWith("http://") || trackUri.startsWith("https://")) {
            return null
        }

        // 1. Fast sibling sidecar check on filesystem path (sub-millisecond)
        val info = resolveTrackFileInfo(context, trackUri)
        if (!info.fsPath.isNullOrBlank()) {
            readSidecarLyricsFs(info.fsPath)?.let { return sanitizeText(it) to "local:sidecar" }
        }

        // 2. Fast streaming embedded tag extraction (stream-skips large FLAC PICTURE / ID3 APIC blocks!)
        val embedded = runCatching {
            readEmbeddedFromUri(context, trackUri)
        }.getOrNull()
        if (!embedded.isNullOrBlank()) {
            return sanitizeText(embedded) to "local:embedded"
        }

        // 3. Scoped Storage MediaStore sidecar fallback ONLY when (1) and (2) both missed (avoids 1-3s query on every track!)
        if (!info.displayName.isNullOrBlank()) {
            readSidecarLyricsMediaStore(context, info.displayName, info.relativePath)?.let {
                return sanitizeText(it) to "local:sidecar"
            }
        }

        return null
    }

    private data class TrackFileInfo(
        val fsPath: String? = null,
        val displayName: String? = null,
        val relativePath: String? = null
    )

    private fun resolveTrackFileInfo(context: Context, uriStr: String): TrackFileInfo {
        if (uriStr.startsWith("/")) {
            val f = File(uriStr)
            return TrackFileInfo(fsPath = uriStr, displayName = f.name)
        }
        if (uriStr.startsWith("file://")) {
            val p = runCatching { Uri.parse(uriStr).path }.getOrNull()
            return TrackFileInfo(fsPath = p, displayName = p?.let { File(it).name })
        }
        if (uriStr.startsWith("content://")) {
            return runCatching {
                val cols = mutableListOf(
                    @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.DISPLAY_NAME
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cols.add(MediaStore.Audio.Media.RELATIVE_PATH)
                }
                context.contentResolver.query(
                    Uri.parse(uriStr),
                    cols.toTypedArray(),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        @Suppress("DEPRECATION")
                        val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                        val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                        } else -1
                        TrackFileInfo(
                            fsPath = if (dataCol >= 0) cursor.getString(dataCol) else null,
                            displayName = if (nameCol >= 0) cursor.getString(nameCol) else null,
                            relativePath = if (relCol >= 0) cursor.getString(relCol) else null
                        )
                    } else TrackFileInfo()
                } ?: TrackFileInfo()
            }.getOrDefault(TrackFileInfo())
        }
        return TrackFileInfo()
    }

    private fun readSidecarLyricsFs(audioPath: String): String? {
        val file = File(audioPath)
        val dot = file.name.lastIndexOf('.')
        val baseName = if (dot > 0) file.name.substring(0, dot) else file.name
        val parent = file.parentFile ?: return null
        for (ext in SIDECAR_EXTS) {
            val candidate = File(parent, "$baseName.$ext")
            if (candidate.exists() && candidate.isFile && candidate.length() in 1L..1_048_576L) {
                val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: continue
                val text = decodeTextBytes(bytes).trim()
                if (text.isNotEmpty()) return text
            }
        }
        return null
    }

    private fun readSidecarLyricsMediaStore(context: Context, displayName: String, relativePath: String?): String? {
        val dot = displayName.lastIndexOf('.')
        val baseName = if (dot > 0) displayName.substring(0, dot) else displayName
        if (baseName.isBlank()) return null
        val filesUri = MediaStore.Files.getContentUri("external")
        val names = SIDECAR_EXTS.map { "$baseName.$it" }
        val placeholders = names.joinToString(",") { "?" }
        val selection = if (!relativePath.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} IN ($placeholders) AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} = ?"
        } else {
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} IN ($placeholders)"
        }
        val args = if (!relativePath.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (names + relativePath).toTypedArray()
        } else {
            names.toTypedArray()
        }
        return runCatching {
            val hits = HashMap<String, Long>()
            context.contentResolver.query(
                filesUri,
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME),
                selection,
                args,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idCol >= 0 && nameCol >= 0) {
                        val name = cursor.getString(nameCol) ?: continue
                        hits[name] = cursor.getLong(idCol)
                    }
                }
            }
            for (wanted in names) {
                val id = hits[wanted] ?: continue
                val uri = ContentUris.withAppendedId(filesUri, id)
                val bytes = context.contentResolver.openInputStream(uri)?.use { readUpTo(it, 1_048_576) }
                if (bytes != null && bytes.isNotEmpty()) {
                    val txt = decodeTextBytes(bytes).trim()
                    if (txt.isNotEmpty()) return@runCatching txt
                }
            }
            null
        }.getOrNull()
    }

    private fun skipFully(stream: InputStream, count: Long): Boolean {
        var remaining = count
        val scratch = ByteArray(16384)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n <= 0) return false
                remaining -= n
            }
        }
        return true
    }

    private fun readExactly(stream: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = stream.read(out, off, count - off)
            if (n <= 0) return null
            off += n
        }
        return out
    }

    private fun readFlacVorbisStreaming(context: Context, uriStr: String): String? {
        openTrackStream(context, uriStr)?.use { stream ->
            val magic = readExactly(stream, 4) ?: return null
            if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
                magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
            ) return null
            while (true) {
                val hdr = readExactly(stream, 4) ?: return null
                val b0 = hdr[0].toInt() and 0xFF
                val isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val length = ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
                if (blockType == 4 && length in 8..1_048_576) {
                    val body = readExactly(stream, length) ?: return null
                    extractVorbisCommentLyrics(body, 0, length)?.let { return it }
                } else {
                    if (!skipFully(stream, length.toLong())) return null
                }
                if (isLast) return null
            }
        }
        return null
    }

    private fun readId3v2Streaming(context: Context, uriStr: String, tagSize: Int, major: Int, tagFlags: Int): String? {
        // Unsynchronised v2.3 tags must be decoded as a whole buffer; otherwise stream frames directly past APIC!
        if (major == 3 && (tagFlags and 0x80) != 0) return null
        val tagUnsync = (tagFlags and 0x80) != 0
        openTrackStream(context, uriStr)?.use { stream ->
            if (!skipFully(stream, 10L)) return null
            var remaining = tagSize
            if ((tagFlags and 0x40) != 0 && remaining >= 4) {
                val extHdr = readExactly(stream, 4) ?: return null
                remaining -= 4
                val extSize = if (major == 4) syncsafeInt(extHdr, 0) else bigEndianInt(extHdr, 0)
                val skipExt = if (major == 4) (extSize - 4).coerceAtLeast(0) else extSize.coerceAtLeast(0)
                if (skipExt > remaining || !skipFully(stream, skipExt.toLong())) return null
                remaining -= skipExt
            }

            var usltBest: String? = null
            var syltBest: String? = null
            var txxxBest: String? = null

            while (remaining >= 10) {
                val fhdr = readExactly(stream, 10) ?: break
                remaining -= 10
                if (fhdr[0] == 0.toByte()) break
                val frameId = String(fhdr, 0, 4, Charsets.ISO_8859_1)
                val rawFrameSize = if (major == 4) syncsafeInt(fhdr, 4) else bigEndianInt(fhdr, 4)
                val frameFlags2 = fhdr[9].toInt() and 0xFF
                if (rawFrameSize <= 0 || rawFrameSize > remaining) break
                remaining -= rawFrameSize

                if ((frameId == "USLT" || frameId == "SYLT" || frameId == "TXXX") && rawFrameSize <= 1_048_576) {
                    val rawFrame = readExactly(stream, rawFrameSize) ?: break
                    val isFrameUnsync = major == 4 && (tagUnsync || (frameFlags2 and 0x02) != 0)
                    val hasDataLenInd = major == 4 && (frameFlags2 and 0x01) != 0
                    var frameBytes = if (isFrameUnsync) removeUnsync(rawFrame, 0, rawFrame.size) else rawFrame
                    if (hasDataLenInd && frameBytes.size > 4) {
                        frameBytes = frameBytes.copyOfRange(4, frameBytes.size)
                    }
                    when (frameId) {
                        "SYLT" -> parseSyltFrame(frameBytes)?.let { if (syltBest == null) syltBest = it }
                        "USLT" -> parseUsltFrame(frameBytes)?.let { candidate ->
                            if (usltBest == null || (candidate.contains("[0") && !usltBest!!.contains("[0"))) {
                                usltBest = candidate
                            }
                        }
                        "TXXX" -> parseTxxxLyricsFrame(frameBytes)?.let { candidate ->
                            if (txxxBest == null || (candidate.contains("[0") && !txxxBest!!.contains("[0"))) {
                                txxxBest = candidate
                            }
                        }
                    }
                } else {
                    if (!skipFully(stream, rawFrameSize.toLong())) break
                }
            }
            return syltBest ?: usltBest ?: txxxBest
        }
        return null
    }

    private fun readEmbeddedFromUri(context: Context, uriStr: String): String? {
        val probe = openTrackStream(context, uriStr)?.use { readExactly(it, 12) } ?: return null

        // 1. FLAC ("fLaC") — stream metadata blocks directly so >2 MB PICTURE blocks never hide lyrics!
        if (probe[0] == 'f'.code.toByte() && probe[1] == 'L'.code.toByte() &&
            probe[2] == 'a'.code.toByte() && probe[3] == 'C'.code.toByte()
        ) {
            return readFlacVorbisStreaming(context, uriStr)
        }

        // 2. ID3v2 ("ID3") — stream-skip APIC frames when tag > 2 MB!
        if (probe[0] == 'I'.code.toByte() && probe[1] == 'D'.code.toByte() && probe[2] == '3'.code.toByte()) {
            val major = probe[3].toInt() and 0xFF
            val tagFlags = probe[5].toInt() and 0xFF
            val tagSize = syncsafeInt(probe, 6)
            if (tagSize > MAX_HEADER_READ - 10) {
                readId3v2Streaming(context, uriStr, tagSize, major, tagFlags)?.let { return it }
            }
            val head = openTrackStream(context, uriStr)?.use { readUpTo(it, minOf(tagSize + 10, MAX_HEADER_READ)) } ?: return null
            return parseId3v2Lyrics(head)
        }

        val head = openTrackStream(context, uriStr)?.use { readUpTo(it, MAX_HEADER_READ) } ?: return null
        if (head.size < 12) return null

        // 3. MP4 / M4A ("ftyp") — check head first, then tail 2 MB for end-of-file moov atoms!
        if (head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        ) {
            parseMp4Lyrics(head)?.let { return it }
            readTailBytes(context, uriStr, MAX_HEADER_READ)?.let { tail ->
                parseMp4Lyrics(tail)?.let { return it }
            }
        }

        // 4. Ogg ("OggS")
        if (head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
            head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
        ) {
            parseOggVorbisCommentLyrics(head)?.let { return it }
        }

        return null
    }

    private fun readTailBytes(context: Context, uriStr: String, maxBytes: Int): ByteArray? {
        return runCatching {
            when {
                uriStr.startsWith("content://") -> {
                    context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")?.use { pfd ->
                        FileInputStream(pfd.fileDescriptor).use { fis ->
                            val ch = fis.channel
                            val size = ch.size()
                            if (size <= maxBytes) return@use null
                            ch.position((size - maxBytes).coerceAtLeast(0L))
                            readUpTo(fis, maxBytes)
                        }
                    }
                }
                uriStr.startsWith("file://") || uriStr.startsWith("/") -> {
                    val path = if (uriStr.startsWith("file://")) Uri.parse(uriStr).path else uriStr
                    val f = path?.let { File(it) }?.takeIf { it.isFile } ?: return@runCatching null
                    val size = f.length()
                    if (size <= maxBytes) return@runCatching null
                    FileInputStream(f).use { fis ->
                        fis.channel.position((size - maxBytes).coerceAtLeast(0L))
                        readUpTo(fis, maxBytes)
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun openTrackStream(context: Context, uriStr: String): InputStream? {
        return when {
            uriStr.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(uriStr))
            uriStr.startsWith("file://") -> Uri.parse(uriStr).path?.let { File(it).inputStream() }
            uriStr.startsWith("/") -> File(uriStr).takeIf { it.exists() }?.inputStream()
            else -> null
        }
    }

    private fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Throwable) {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun sanitizeText(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\uFEFF' || c == '\u0000' -> {}
                c == '\r' -> {
                    sb.append('\n')
                    if (i + 1 < raw.length && raw[i + 1] == '\n') i++
                }
                c == '\n' || c == '\t' || c >= ' ' -> sb.append(c)
            }
            i++
        }
        return sb.toString().trim()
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
            val entry = decodeTextBytes(entryBytes)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                if (key in VORBIS_LYRIC_KEYS) {
                    val v = entry.substring(eq + 1).trim()
                    if (v.isNotEmpty()) found[key] = v
                }
            }
        }
        found["LOKAL_LYRICS"]?.let { rawJson ->
            extractLokalJsonLyrics(rawJson)?.let { return it }
        }
        for (key in VORBIS_LYRIC_KEYS) {
            val v = found[key]
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun extractLokalJsonLyrics(raw: String): String? {
        if (!raw.trimStart().startsWith("{")) return null
        return runCatching {
            val obj = org.json.JSONObject(raw)
            obj.optString("ttml").ifBlank {
                obj.optString("lrc").ifBlank { obj.optString("syncedLyrics").ifBlank { obj.optString("plainLyrics") } }
            }.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun removeUnsync(src: ByteArray, start: Int, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        var i = start
        val end = start + length
        while (i < end) {
            val b = src[i]
            out.write(b.toInt() and 0xFF)
            if (b == 0xFF.toByte() && i + 1 < end && src[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i += 1
            }
        }
        return out.toByteArray()
    }

    private fun decodeId3String(bytes: ByteArray, off: Int, len: Int, encByte: Int, fallbackUtf16: Charset? = null): String {
        if (len <= 0 || off >= bytes.size) return ""
        val safeLen = minOf(len, bytes.size - off)
        return when (encByte) {
            0 -> String(bytes, off, safeLen, Charsets.ISO_8859_1)
            1 -> {
                if (safeLen >= 2 && bytes[off] == 0xFF.toByte() && bytes[off + 1] == 0xFE.toByte()) {
                    String(bytes, off + 2, safeLen - 2, Charsets.UTF_16LE)
                } else if (safeLen >= 2 && bytes[off] == 0xFE.toByte() && bytes[off + 1] == 0xFF.toByte()) {
                    String(bytes, off + 2, safeLen - 2, Charsets.UTF_16BE)
                } else {
                    // Inherit descriptor BOM endianness (or default UTF-16LE which 99% of taggers emit)
                    String(bytes, off, safeLen, fallbackUtf16 ?: Charsets.UTF_16LE)
                }
            }
            2 -> String(bytes, off, safeLen, Charsets.UTF_16BE)
            3 -> String(bytes, off, safeLen, Charsets.UTF_8)
            else -> decodeTextBytes(bytes.copyOfRange(off, off + safeLen))
        }
    }

    private fun parseId3v2Lyrics(rawData: ByteArray): String? {
        if (rawData.size < 10) return null
        val major = rawData[3].toInt() and 0xFF
        val tagFlags = rawData[5].toInt() and 0xFF
        val tagSize = syncsafeInt(rawData, 6)
        val rawEnd = minOf(rawData.size, 10 + tagSize)
        val tagUnsync = (tagFlags and 0x80) != 0

        val body: ByteArray = if (major == 3 && tagUnsync) {
            removeUnsync(rawData, 10, rawEnd - 10)
        } else {
            rawData.copyOfRange(10, rawEnd)
        }

        var pos = 0
        if ((tagFlags and 0x40) != 0 && pos + 4 <= body.size) {
            pos += if (major == 4) syncsafeInt(body, pos) else (4 + bigEndianInt(body, pos))
        }

        var usltBest: String? = null
        var syltBest: String? = null
        var txxxBest: String? = null

        while (pos + 10 <= body.size) {
            if (body[pos] == 0.toByte()) break
            val frameId = String(body, pos, 4, Charsets.ISO_8859_1)
            val rawFrameSize = if (major == 4) syncsafeInt(body, pos + 4) else bigEndianInt(body, pos + 4)
            val frameFlags2 = body[pos + 9].toInt() and 0xFF
            pos += 10
            if (rawFrameSize <= 0 || pos + rawFrameSize > body.size) break

            val frameEnd = pos + rawFrameSize
            if (frameId == "USLT" || frameId == "SYLT" || frameId == "TXXX") {
                val isFrameUnsync = major == 4 && (tagUnsync || (frameFlags2 and 0x02) != 0)
                val hasDataLenInd = major == 4 && (frameFlags2 and 0x01) != 0
                var frameBytes = if (isFrameUnsync) {
                    removeUnsync(body, pos, rawFrameSize)
                } else {
                    body.copyOfRange(pos, frameEnd)
                }
                if (hasDataLenInd && frameBytes.size > 4) {
                    frameBytes = frameBytes.copyOfRange(4, frameBytes.size)
                }

                when (frameId) {
                    "SYLT" -> parseSyltFrame(frameBytes)?.let { if (syltBest == null) syltBest = it }
                    "USLT" -> parseUsltFrame(frameBytes)?.let { candidate ->
                        if (usltBest == null || (candidate.contains("[0") && !usltBest!!.contains("[0"))) {
                            usltBest = candidate
                        }
                    }
                    "TXXX" -> parseTxxxLyricsFrame(frameBytes)?.let { candidate ->
                        if (txxxBest == null || (candidate.contains("[0") && !txxxBest!!.contains("[0"))) {
                            txxxBest = candidate
                        }
                    }
                }
            }
            pos = frameEnd
        }

        return syltBest ?: usltBest ?: txxxBest
    }

    private fun parseUsltFrame(frame: ByteArray): String? {
        if (frame.size <= 5) return null
        val encByte = frame[0].toInt() and 0xFF
        val termLen = if (encByte == 1 || encByte == 2) 2 else 1
        var p = 4 // skip encoding(1) + lang(3)
        // Inspect descriptor BOM so we inherit its endianness if body omits BOM
        val descEndian: Charset? = if (encByte == 1 && p + 2 <= frame.size) {
            when {
                frame[p] == 0xFF.toByte() && frame[p + 1] == 0xFE.toByte() -> Charsets.UTF_16LE
                frame[p] == 0xFE.toByte() && frame[p + 1] == 0xFF.toByte() -> Charsets.UTF_16BE
                else -> null
            }
        } else null

        while (p + termLen <= frame.size) {
            val isNull = if (termLen == 2) frame[p] == 0.toByte() && frame[p + 1] == 0.toByte() else frame[p] == 0.toByte()
            p += termLen
            if (isNull) break
        }
        if (p >= frame.size) return null
        val decoded = decodeId3String(frame, p, frame.size - p, encByte, descEndian).trim()
        return extractLokalJsonLyrics(decoded) ?: decoded.takeIf { it.isNotEmpty() }
    }

    private fun parseTxxxLyricsFrame(frame: ByteArray): String? {
        if (frame.size <= 3) return null
        val encByte = frame[0].toInt() and 0xFF
        val termLen = if (encByte == 1 || encByte == 2) 2 else 1
        var p = 1
        val descStart = p
        while (p + termLen <= frame.size) {
            val isNull = if (termLen == 2) frame[p] == 0.toByte() && frame[p + 1] == 0.toByte() else frame[p] == 0.toByte()
            if (isNull) break
            p += termLen
        }
        val desc = decodeId3String(frame, descStart, p - descStart, encByte).trim().uppercase()
        if (desc !in VORBIS_LYRIC_KEYS) return null
        val valStart = p + termLen
        if (valStart >= frame.size) return null
        val value = decodeId3String(frame, valStart, frame.size - valStart, encByte).trim()
        return extractLokalJsonLyrics(value) ?: value.takeIf { it.isNotEmpty() }
    }

    private fun parseSyltFrame(frame: ByteArray): String? {
        if (frame.size <= 8) return null
        val encByte = frame[0].toInt() and 0xFF
        val timestampFormat = frame[4].toInt() and 0xFF // 2 = milliseconds
        if (timestampFormat != 2) return null
        val termLen = if (encByte == 1 || encByte == 2) 2 else 1
        var p = 6 // encoding(1) + lang(3) + tsFormat(1) + contentType(1)
        // Skip descriptor
        while (p + termLen <= frame.size) {
            val isNull = if (termLen == 2) frame[p] == 0.toByte() && frame[p + 1] == 0.toByte() else frame[p] == 0.toByte()
            p += termLen
            if (isNull) break
        }
        val sb = StringBuilder()
        while (p + termLen + 4 <= frame.size) {
            val textStart = p
            while (p + termLen <= frame.size) {
                val isNull = if (termLen == 2) frame[p] == 0.toByte() && frame[p + 1] == 0.toByte() else frame[p] == 0.toByte()
                if (isNull) break
                p += termLen
            }
            val text = decodeId3String(frame, textStart, p - textStart, encByte).replace("\r", "").replace("\n", " ").trim()
            p += termLen
            if (p + 4 > frame.size) break
            val ms = bigEndianInt(frame, p).toLong() and 0xFFFFFFFFL
            p += 4
            if (text.isNotEmpty()) {
                val mins = ms / 60_000L
                val secs = (ms % 60_000L) / 1000L
                val cs = (ms % 1000L) / 10L
                sb.append("[%02d:%02d.%02d]%s\n".format(mins, secs, cs, text))
            }
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun parseMp4Lyrics(data: ByteArray): String? {
        val target = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        var idx = 4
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
                        val txt = decodeTextBytes(data.copyOfRange(payloadStart, payloadStart + payloadLen)).trim()
                        if (txt.isNotEmpty()) return extractLokalJsonLyrics(txt) ?: txt
                    }
                }
            }
            idx++
        }
        return null
    }

    private fun parseOggVorbisCommentLyrics(data: ByteArray): String? {
        val vorbisMarker = "vorbis".toByteArray(Charsets.ISO_8859_1)
        val opusMarker = "OpusTags".toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until data.size - 16) {
            if (data[i] == 3.toByte() &&
                data[i + 1] == vorbisMarker[0] && data[i + 2] == vorbisMarker[1] && data[i + 3] == vorbisMarker[2] &&
                data[i + 4] == vorbisMarker[3] && data[i + 5] == vorbisMarker[4] && data[i + 6] == vorbisMarker[5]
            ) {
                return extractVorbisCommentLyrics(data, i + 7, data.size - (i + 7))
            }
            if (data[i] == opusMarker[0] && data[i + 1] == opusMarker[1] &&
                data[i + 2] == opusMarker[2] && data[i + 3] == opusMarker[3] &&
                data[i + 4] == opusMarker[4] && data[i + 5] == opusMarker[5] &&
                data[i + 6] == opusMarker[6] && data[i + 7] == opusMarker[7]
            ) {
                return extractVorbisCommentLyrics(data, i + 8, data.size - (i + 8))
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
}
