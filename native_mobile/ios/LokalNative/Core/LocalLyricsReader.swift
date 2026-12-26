import Foundation
import AVFoundation

/// Local lyrics loader for iOS matching Flutter's sidecar + embedded tag resolution order:
/// 1. Sibling sidecar files (`.ttml`, `.elrc`, `.lrc`, `.txt`, `.xml`, `.LRC`, `.TXT`, `.XML`) with UTF-8 / UTF-16LE / UTF-16BE / Latin1 BOM decoding
/// 2. Embedded metadata via AVURLAsset.lyrics + full FLAC VORBIS_COMMENT, ID3v2.3/2.4 USLT/SYLT/TXXX (with UTF-16 BOM inheritance, unsync, Data Length Indicator), and MP4 head+tail `©lyr` readers
enum LocalLyricsReader {
    private static let sidecarExts = ["ttml", "elrc", "lrc", "txt", "xml", "LRC", "TXT", "XML"]
    private static let vorbisKeys = [
        "LOKAL_LYRICS", "SYNCEDLYRICS", "SYNCED_LYRICS", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED_LYRICS"
    ]
    private static let maxScanBytes = 2 * 1024 * 1024

    static func readLocalLyrics(uri: String) -> (raw: String, provider: String)? {
        guard !uri.isEmpty, !uri.hasPrefix("http://"), !uri.hasPrefix("https://") else {
            return nil
        }
        let fileUrl: URL
        if uri.hasPrefix("file://"), let u = URL(string: uri) {
            fileUrl = u
        } else if uri.hasPrefix("/") {
            fileUrl = URL(fileURLWithPath: uri)
        } else {
            return nil
        }

        // 1. Sibling sidecar files
        let dir = fileUrl.deletingLastPathComponent()
        let base = fileUrl.deletingPathExtension().lastPathComponent
        for ext in sidecarExts {
            let candidate = dir.appendingPathComponent("\(base).\(ext)")
            if FileManager.default.fileExists(atPath: candidate.path),
               let data = try? Data(contentsOf: candidate),
               let text = decodeText(data) {
                let clean = sanitize(text)
                if !clean.isEmpty {
                    return (clean, "local:sidecar")
                }
            }
        }

        // 2. AVURLAsset native lyrics (works cleanly for M4A / MP3 / ALAC)
        let asset = AVURLAsset(url: fileUrl)
        if let native = asset.lyrics {
            let clean = sanitize(native)
            if !clean.isEmpty {
                return (extractLokalJson(clean) ?? clean, "local:embedded")
            }
        }

        // 3. Direct tag header/tail reader for FLAC (stream-seeks past >2 MB PICTURE blocks!), ID3v2, MP4 (head + tail moov), Ogg/Opus
        if let handle = try? FileHandle(forReadingFrom: fileUrl) {
            defer { try? handle.close() }
            if let flac = parseFlacVorbisStreaming(handle: handle) {
                return (sanitize(flac), "local:embedded")
            }
            handle.seek(toFileOffset: 0)
            let head = handle.readData(ofLength: maxScanBytes)
            if let id3 = parseId3v2(head) {
                return (sanitize(id3), "local:embedded")
            }
            if head.count > 12 && head[4] == 0x66 && head[5] == 0x74 && head[6] == 0x79 && head[7] == 0x70 {
                if let mp4 = parseMp4Lyrics(head) {
                    return (sanitize(mp4), "local:embedded")
                }
                let endOffset = handle.seekToEndOfFile()
                if endOffset > UInt64(maxScanBytes) {
                    handle.seek(toFileOffset: endOffset - UInt64(maxScanBytes))
                    let tail = handle.readData(ofLength: maxScanBytes)
                    if let mp4Tail = parseMp4Lyrics(tail) {
                        return (sanitize(mp4Tail), "local:embedded")
                    }
                }
            }
        }

        return nil
    }

    private static func decodeText(_ data: Data) -> String? {
        if data.count >= 3 && data[0] == 0xEF && data[1] == 0xBB && data[2] == 0xBF {
            return String(data: data.dropFirst(3), encoding: .utf8)
        }
        if data.count >= 2 && data[0] == 0xFF && data[1] == 0xFE {
            return String(data: data.dropFirst(2), encoding: .utf16LittleEndian)
        }
        if data.count >= 2 && data[0] == 0xFE && data[1] == 0xFF {
            return String(data: data.dropFirst(2), encoding: .utf16BigEndian)
        }
        if let utf8 = String(data: data, encoding: .utf8) { return utf8 }
        return String(data: data, encoding: .isoLatin1)
    }

    private static func sanitize(_ raw: String) -> String {
        var out = String()
        out.reserveCapacity(raw.count)
        for ch in raw {
            if ch == "\u{FEFF}" || ch == "\0" { continue }
            if ch == "\r\n" || ch == "\r" {
                out.append("\n")
            } else if ch == "\n" || ch == "\t" || (ch.unicodeScalars.first?.value ?? 0) >= 32 {
                out.append(ch)
            }
        }
        return out.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func extractLokalJson(_ raw: String) -> String? {
        guard raw.trimmingCharacters(in: .whitespaces).hasPrefix("{"),
              let d = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return nil }
        for key in ["ttml", "lrc", "syncedLyrics", "plainLyrics"] {
            if let s = obj[key] as? String, !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return s
            }
        }
        return nil
    }

    private static func parseFlacVorbisStreaming(handle: FileHandle) -> String? {
        handle.seek(toFileOffset: 0)
        let magic = handle.readData(ofLength: 4)
        guard magic.count == 4,
              magic[0] == 0x66, magic[1] == 0x4C, magic[2] == 0x61, magic[3] == 0x43 else {
            return nil
        }
        var offset: UInt64 = 4
        while true {
            handle.seek(toFileOffset: offset)
            let hdrData = handle.readData(ofLength: 4)
            guard hdrData.count == 4 else { return nil }
            let hdr = hdrData[0]
            let isLast = (hdr & 0x80) != 0
            let blockType = hdr & 0x7F
            let len = (Int(hdrData[1]) << 16) | (Int(hdrData[2]) << 8) | Int(hdrData[3])
            offset += 4
            if blockType == 4 && len >= 8 && len <= 1_048_576 {
                let body = handle.readData(ofLength: len)
                if body.count == len, let hit = extractVorbisComments(data: body, start: 0, length: len) {
                    return hit
                }
            }
            offset += UInt64(len)
            if isLast { break }
        }
        return nil
    }

    private static func parseFlacVorbis(_ data: Data) -> String? {
        guard data.count > 12,
              data[0] == 0x66, data[1] == 0x4C, data[2] == 0x61, data[3] == 0x43 else {
            return nil
        }
        var offset = 4
        while offset + 4 <= data.count {
            let hdr = data[offset]
            let isLast = (hdr & 0x80) != 0
            let blockType = hdr & 0x7F
            let len = (Int(data[offset + 1]) << 16) | (Int(data[offset + 2]) << 8) | Int(data[offset + 3])
            offset += 4
            guard offset + len <= data.count else { break }
            if blockType == 4 {
                if let hit = extractVorbisComments(data: data, start: offset, length: len) {
                    return hit
                }
            }
            offset += len
            if isLast { break }
        }
        return nil
    }

    private static func readUInt32LE(_ data: Data, _ off: Int) -> Int {
        guard off + 4 <= data.count else { return 0 }
        return Int(data[off]) |
            (Int(data[off + 1]) << 8) |
            (Int(data[off + 2]) << 16) |
            (Int(data[off + 3]) << 24)
    }

    private static func extractVorbisComments(data: Data, start: Int, length: Int) -> String? {
        var pos = start
        let end = start + length
        guard length >= 8 else { return nil }
        let vendorLen = readUInt32LE(data, pos)
        pos += 4 + vendorLen
        guard pos + 4 <= end else { return nil }
        let count = readUInt32LE(data, pos)
        pos += 4
        guard count >= 0 && count < 10_000 else { return nil }

        var found: [String: String] = [:]
        for _ in 0..<count {
            guard pos + 4 <= end else { break }
            let entryLen = readUInt32LE(data, pos)
            pos += 4
            guard entryLen >= 0 && pos + entryLen <= end else { break }
            let slice = data.subdata(in: pos..<(pos + entryLen))
            pos += entryLen
            if let str = decodeText(slice), let eq = str.firstIndex(of: "=") {
                let key = String(str[..<eq]).uppercased()
                if vorbisKeys.contains(key) {
                    let val = String(str[str.index(after: eq)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !val.isEmpty { found[key] = val }
                }
            }
        }
        if let rawJson = found["LOKAL_LYRICS"], let hit = extractLokalJson(rawJson) {
            return hit
        }
        for k in vorbisKeys {
            if let v = found[k], !v.isEmpty { return v }
        }
        return nil
    }

    private static func removeUnsync(_ data: Data) -> Data {
        var out = Data()
        out.reserveCapacity(data.count)
        let bytes = [UInt8](data)
        var i = 0
        while i < bytes.count {
            out.append(bytes[i])
            if bytes[i] == 0xFF && i + 1 < bytes.count && bytes[i + 1] == 0x00 {
                i += 2
            } else {
                i += 1
            }
        }
        return out
    }

    private static func decodeId3String(_ data: Data, enc: UInt8, fallbackUtf16: String.Encoding? = nil) -> String {
        guard !data.isEmpty else { return "" }
        switch enc {
        case 0:
            return String(data: data, encoding: .isoLatin1) ?? ""
        case 1:
            if data.count >= 2 && data[data.startIndex] == 0xFF && data[data.startIndex + 1] == 0xFE {
                return String(data: data.dropFirst(2), encoding: .utf16LittleEndian) ?? ""
            } else if data.count >= 2 && data[data.startIndex] == 0xFE && data[data.startIndex + 1] == 0xFF {
                return String(data: data.dropFirst(2), encoding: .utf16BigEndian) ?? ""
            } else {
                return String(data: data, encoding: fallbackUtf16 ?? .utf16LittleEndian) ?? ""
            }
        case 2:
            return String(data: data, encoding: .utf16BigEndian) ?? ""
        case 3:
            return String(data: data, encoding: .utf8) ?? ""
        default:
            return decodeText(data) ?? ""
        }
    }

    private static func parseId3v2(_ data: Data) -> String? {
        guard data.count >= 10,
              data[0] == 0x49, data[1] == 0x44, data[2] == 0x33 else {
            return nil
        }
        let major = data[3]
        let tagFlags = data[5]
        let tagSize = syncsafeInt(data, 6)
        let rawEnd = min(data.count, 10 + tagSize)
        let tagUnsync = (tagFlags & 0x80) != 0
        let slice = data.subdata(in: 10..<rawEnd)
        let body = (major == 3 && tagUnsync) ? removeUnsync(slice) : slice

        var pos = 0
        if (tagFlags & 0x40) != 0 && pos + 4 <= body.count {
            pos += (major == 4) ? syncsafeInt(body, pos) : (4 + beInt(body, pos))
        }
        var usltBest: String? = nil
        var syltBest: String? = nil
        var txxxBest: String? = nil

        while pos + 10 <= body.count {
            if body[pos] == 0 { break }
            let fid = String(data: body.subdata(in: pos..<(pos + 4)), encoding: .isoLatin1) ?? ""
            let fsize = (major == 4) ? syncsafeInt(body, pos + 4) : beInt(body, pos + 4)
            let fflags2 = body[pos + 9]
            pos += 10
            guard fsize > 0 && pos + fsize <= body.count else { break }

            if fid == "USLT" || fid == "SYLT" || fid == "TXXX" {
                var frame = body.subdata(in: pos..<(pos + fsize))
                if major == 4 && (tagUnsync || (fflags2 & 0x02) != 0) {
                    frame = removeUnsync(frame)
                }
                if major == 4 && (fflags2 & 0x01) != 0 && frame.count > 4 {
                    frame = frame.subdata(in: 4..<frame.count)
                }
                if fid == "SYLT", let hit = parseSylt(frame), syltBest == nil {
                    syltBest = hit
                } else if fid == "USLT", let hit = parseUslt(frame) {
                    if usltBest == nil || (hit.contains("[0") && !(usltBest?.contains("[0") ?? false)) {
                        usltBest = hit
                    }
                } else if fid == "TXXX", let hit = parseTxxx(frame) {
                    if txxxBest == nil || (hit.contains("[0") && !(txxxBest?.contains("[0") ?? false)) {
                        txxxBest = hit
                    }
                }
            }
            pos += fsize
        }
        return syltBest ?? usltBest ?? txxxBest
    }

    private static func parseUslt(_ frame: Data) -> String? {
        guard frame.count > 5 else { return nil }
        let enc = frame[0]
        let termLen = (enc == 1 || enc == 2) ? 2 : 1
        var p = 4
        var descEndian: String.Encoding? = nil
        if enc == 1 && p + 2 <= frame.count {
            if frame[p] == 0xFF && frame[p + 1] == 0xFE { descEndian = .utf16LittleEndian }
            else if frame[p] == 0xFE && frame[p + 1] == 0xFF { descEndian = .utf16BigEndian }
        }
        while p + termLen <= frame.count {
            let isNull = termLen == 2 ? (frame[p] == 0 && frame[p + 1] == 0) : (frame[p] == 0)
            p += termLen
            if isNull { break }
        }
        guard p < frame.count else { return nil }
        let txt = decodeId3String(frame.subdata(in: p..<frame.count), enc: enc, fallbackUtf16: descEndian)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return extractLokalJson(txt) ?? (txt.isEmpty ? nil : txt)
    }

    private static func parseTxxx(_ frame: Data) -> String? {
        guard frame.count > 3 else { return nil }
        let enc = frame[0]
        let termLen = (enc == 1 || enc == 2) ? 2 : 1
        var p = 1
        let start = p
        while p + termLen <= frame.count {
            let isNull = termLen == 2 ? (frame[p] == 0 && frame[p + 1] == 0) : (frame[p] == 0)
            if isNull { break }
            p += termLen
        }
        let desc = decodeId3String(frame.subdata(in: start..<p), enc: enc).trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard vorbisKeys.contains(desc) else { return nil }
        let valStart = p + termLen
        guard valStart < frame.count else { return nil }
        let val = decodeId3String(frame.subdata(in: valStart..<frame.count), enc: enc).trimmingCharacters(in: .whitespacesAndNewlines)
        return extractLokalJson(val) ?? (val.isEmpty ? nil : val)
    }

    private static func parseSylt(_ frame: Data) -> String? {
        guard frame.count > 8, frame[4] == 2 else { return nil }
        let enc = frame[0]
        let termLen = (enc == 1 || enc == 2) ? 2 : 1
        var p = 6
        while p + termLen <= frame.count {
            let isNull = termLen == 2 ? (frame[p] == 0 && frame[p + 1] == 0) : (frame[p] == 0)
            p += termLen
            if isNull { break }
        }
        var lines: [String] = []
        while p + termLen + 4 <= frame.count {
            let ts = p
            while p + termLen <= frame.count {
                let isNull = termLen == 2 ? (frame[p] == 0 && frame[p + 1] == 0) : (frame[p] == 0)
                if isNull { break }
                p += termLen
            }
            let text = decodeId3String(frame.subdata(in: ts..<p), enc: enc)
                .replacingOccurrences(of: "\r", with: "")
                .replacingOccurrences(of: "\n", with: " ")
                .trimmingCharacters(in: .whitespaces)
            p += termLen
            guard p + 4 <= frame.count else { break }
            let ms = UInt32(beInt(frame, p))
            p += 4
            if !text.isEmpty {
                let mins = ms / 60_000
                let secs = (ms % 60_000) / 1000
                let cs = (ms % 1000) / 10
                lines.append(String(format: "[%02d:%02d.%02d]%@", mins, secs, cs, text))
            }
        }
        return lines.isEmpty ? nil : lines.joined(separator: "\n")
    }

    private static func parseMp4Lyrics(_ data: Data) -> String? {
        let bytes = [UInt8](data)
        var i = 4
        while i + 24 < bytes.count {
            if bytes[i] == 0xA9 && bytes[i + 1] == 0x6C && bytes[i + 2] == 0x79 && bytes[i + 3] == 0x72 {
                let dStart = i + 4
                if dStart + 16 < bytes.count &&
                    bytes[dStart + 4] == 0x64 && bytes[dStart + 5] == 0x61 &&
                    bytes[dStart + 6] == 0x74 && bytes[dStart + 7] == 0x61 {
                    let dLen = beInt(data, dStart)
                    let pStart = dStart + 16
                    let pLen = dLen - 16
                    if pLen > 0 && pStart + pLen <= bytes.count,
                       let txt = decodeText(data.subdata(in: pStart..<(pStart + pLen)))?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !txt.isEmpty {
                        return extractLokalJson(txt) ?? txt
                    }
                }
            }
            i += 1
        }
        return nil
    }

    private static func syncsafeInt(_ d: Data, _ o: Int) -> Int {
        (Int(d[o] & 0x7F) << 21) | (Int(d[o + 1] & 0x7F) << 14) | (Int(d[o + 2] & 0x7F) << 7) | Int(d[o + 3] & 0x7F)
    }

    private static func beInt(_ d: Data, _ o: Int) -> Int {
        (Int(d[o]) << 24) | (Int(d[o + 1]) << 16) | (Int(d[o + 2]) << 8) | Int(d[o + 3])
    }
}
