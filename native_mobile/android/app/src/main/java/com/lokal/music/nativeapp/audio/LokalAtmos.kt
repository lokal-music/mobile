package com.lokal.music.nativeapp.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import java.io.RandomAccessFile

data class AtmosCapabilities(
    val available: Boolean = false,
    val jocDecoder: Boolean = false,
    val passthrough: Boolean = false,
    val ac4Decoder: Boolean = false,
    val ac4Passthrough: Boolean = false,
    val sdk: Int = Build.VERSION.SDK_INT
)

/**
 * 1:1 Android port of Flutter's `LokalAtmos.kt` plus MP4 `dec3` EC3SpecificBox probe.
 * Reports ONLY real hardware/codec E-AC-3 JOC and AC-4 support — never fakes Atmos via DSP.
 */
object LokalAtmos {
    private const val MIME_JOC = "audio/eac3-joc"
    private const val MIME_AC4 = "audio/ac4"

    fun capabilities(): AtmosCapabilities {
        if (Build.VERSION.SDK_INT < 28) {
            return AtmosCapabilities(available = false, sdk = Build.VERSION.SDK_INT)
        }
        val jocDecoder = hasDecoder(MIME_JOC)
        val passthrough = if (Build.VERSION.SDK_INT >= 29) {
            supportsDirect(AudioFormat.ENCODING_E_AC3_JOC, AudioFormat.CHANNEL_OUT_5POINT1)
        } else false
        val ac4Decoder = hasDecoder(MIME_AC4)
        val ac4Passthrough = if (Build.VERSION.SDK_INT >= 29) {
            supportsDirect(AudioFormat.ENCODING_AC4, AudioFormat.CHANNEL_OUT_STEREO)
        } else false
        return AtmosCapabilities(
            available = jocDecoder || passthrough,
            jocDecoder = jocDecoder,
            passthrough = passthrough,
            ac4Decoder = ac4Decoder,
            ac4Passthrough = ac4Passthrough,
            sdk = Build.VERSION.SDK_INT
        )
    }

    fun isJocFile(path: String): Boolean = hasTrackMime(path, MIME_JOC)

    fun isAc4File(path: String): Boolean = hasTrackMime(path, MIME_AC4)

    /**
     * Checks actual encoded audio in [path]:
     * 1. Android `MediaExtractor` MIME `audio/eac3-joc` or `audio/ac4`
     * 2. Fallback MP4 `dec3` box inspection (`flag_ec3_extension_type_a` for Dolby Atmos JOC)
     */
    fun isAtmosFile(path: String): Boolean {
        if (path.isBlank()) return false
        if (isJocFile(path) || isAc4File(path)) return true
        return probeMp4Dec3Joc(path)
    }

    private fun hasDecoder(mime: String): Boolean = try {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
    } catch (_: Throwable) {
        false
    }

    private fun supportsDirect(encoding: Int, channelMask: Int): Boolean = try {
        val format = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(48000)
            .setChannelMask(channelMask)
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        AudioTrack.isDirectPlaybackSupported(format, attrs)
    } catch (_: Throwable) {
        false
    }

    private fun hasTrackMime(path: String, expectedMime: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(path)
            (0 until extractor.trackCount).any { idx ->
                val fmt = extractor.getTrackFormat(idx)
                fmt.getString(MediaFormat.KEY_MIME)?.equals(expectedMime, ignoreCase = true) == true
            }
        } catch (_: Throwable) {
            false
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Scans MP4/M4A header bytes (bounded to first 4 MB) for a `dec3` (EC3SpecificBox)
     * whose `flag_ec3_extension_type_a` bit is set — indicating E-AC-3 JOC (Dolby Atmos).
     */
    private fun probeMp4Dec3Joc(path: String): Boolean {
        return try {
            RandomAccessFile(path, "r").use { raf ->
                val maxRead = minOf(raf.length(), 4L * 1024 * 1024).toInt()
                if (maxRead < 16) return false
                val buf = ByteArray(maxRead)
                raf.readFully(buf)
                val dec3 = byteArrayOf('d'.code.toByte(), 'e'.code.toByte(), 'c'.code.toByte(), '3'.code.toByte())
                var i = 4
                while (i + 12 < buf.size) {
                    if (buf[i] == dec3[0] && buf[i + 1] == dec3[1] && buf[i + 2] == dec3[2] && buf[i + 3] == dec3[3]) {
                        val size = ((buf[i - 4].toInt() and 0xFF) shl 24) or
                            ((buf[i - 3].toInt() and 0xFF) shl 16) or
                            ((buf[i - 2].toInt() and 0xFF) shl 8) or
                            (buf[i - 1].toInt() and 0xFF)
                        val bodyEnd = (i - 4 + size).coerceAtMost(buf.size)
                        val bodyStart = i + 4
                        if (size >= 11 && bodyEnd - bodyStart >= 3) {
                            // Byte 2 after data_rate (13 bits) + num_ind_sub (3 bits) starts substream fields;
                            // check trailing complexity/extension flag if reserved byte indicates JOC.
                            var p = bodyStart + 2
                            val numIndSub = buf[bodyStart + 1].toInt() and 0x07
                            for (sub in 0..numIndSub) {
                                if (p + 3 > bodyEnd) break
                                val numDepSub = (buf[p + 2].toInt() ushr 1) and 0x0F
                                p += if (numDepSub > 0) 4 else 3
                            }
                            if (p < bodyEnd) {
                                val flagByte = buf[p].toInt() and 0xFF
                                // ETSI TS 102 366: flag_ec3_extension_type_a is bit 0 of the trailing byte.
                                if ((flagByte and 0x01) != 0) return true
                            }
                        }
                    }
                    i++
                }
                false
            }
        } catch (_: Throwable) {
            false
        }
    }
}
