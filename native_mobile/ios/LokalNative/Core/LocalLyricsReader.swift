import Foundation
import AVFoundation

/// Local lyrics loader for iOS matching Flutter's sidecar + embedded tag resolution order:
/// 1. Sibling sidecar files (`.ttml`, `.elrc`, `.lrc`, `.txt`, `.xml`, `.LRC`, `.TXT`, `.XML`)
/// 2. Embedded metadata via AVURLAsset.lyrics + lightweight FLAC VORBIS_COMMENT & ID3v2 USLT readers
enum LocalLyricsReader {
    private static let sidecarExts = ["ttml", "elrc", "lrc", "txt", "xml", "LRC", "TXT", "XML"]
    private static let vorbisKeys = [
        "LOKAL_LYRICS", "SYNCEDLYRICS", "SYNCED_LYRICS", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED_LYRICS"
    ]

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
               let text = decodeText(data),
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return (text.trimmingCharacters(in: .whitespacesAndNewlines), "local:sidecar")
            }
        }

        // 2. AVURLAsset native lyrics (works cleanly for M4A / MP3 / ALAC)
        let asset = AVURLAsset(url: fileUrl)
        if let native = asset.lyrics?.trimmingCharacters(in: .whitespacesAndNewlines), !native.isEmpty {
            return (native, "local:embedded")
        }

        // 3. Lightweight header read for FLAC VORBIS_COMMENT or ID3v2 USLT
        if let handle = try? FileHandle(forReadingFrom: fileUrl) {
            let data = handle.readData(ofLength: 2 * 1024 * 1024)
            try? handle.close()
            if let flac = parseFlacVorbis(data) {
                return (flac, "local:embedded")
            }
            if let id3 = parseId3v2Uslt(data) {
                return (id3, "local:embedded")
            }
        }

        return nil
    }

    private static func decodeText(_ data: Data) -> String? {
        if let utf8 = String(data: data, encoding: .utf8) { return utf8 }
        return String(data: data, encoding: .isoLatin1)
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
            if let str = String(data: slice, encoding: .utf8), let eq = str.firstIndex(of: "=") {
                let key = String(str[..<eq]).uppercased()
                if vorbisKeys.contains(key) {
                    let val = String(str[str.index(after: eq)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !val.isEmpty { found[key] = val }
                }
            }
        }
        if let rawJson = found["LOKAL_LYRICS"],
           let jd = rawJson.data(using: .utf8),
           let obj = try? JSONSerialization.jsonObject(with: jd) as? [String: Any] {
            if let lrc = obj["lrc"] as? String, !lrc.isEmpty { return lrc }
            if let ttml = obj["ttml"] as? String, !ttml.isEmpty { return ttml }
        }
        for k in vorbisKeys {
            if let v = found[k], !v.isEmpty { return v }
        }
        return nil
    }

    private static func parseId3v2Uslt(_ data: Data) -> String? {
        guard data.count >= 10,
              data[0] == 0x49, data[1] == 0x44, data[2] == 0x33 else {
            return nil
        }
        let major = data[3]
        let flags = data[5]
        let tagSize = syncsafeInt(data, 6)
        let end = min(data.count, 10 + tagSize)
        var pos = 10
        if (flags & 0x40) != 0 && pos + 4 <= end {
            pos += (major == 4) ? syncsafeInt(data, pos) : beInt(data, pos)
        }
        while pos + 10 <= end {
            if data[pos] == 0 { break }
            let fid = String(data: data.subdata(in: pos..<(pos + 4)), encoding: .isoLatin1) ?? ""
            let fsize = (major == 4) ? syncsafeInt(data, pos + 4) : beInt(data, pos + 4)
            pos += 10
            guard fsize > 0 && pos + fsize <= end else { break }
            if fid == "USLT" {
                let enc = data[pos]
                var bp = pos + 4
                let termLen = (enc == 1 || enc == 2) ? 2 : 1
                while bp + termLen <= pos + fsize {
                    let isNull = termLen == 2 ? (data[bp] == 0 && data[bp + 1] == 0) : (data[bp] == 0)
                    bp += termLen
                    if isNull { break }
                }
                if bp < pos + fsize {
                    let sub = data.subdata(in: bp..<(pos + fsize))
                    let encoding: String.Encoding = enc == 3 ? .utf8 : (enc == 1 || enc == 2 ? .utf16 : .isoLatin1)
                    if let txt = String(data: sub, encoding: encoding)?
                        .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\0"))),
                       !txt.isEmpty {
                        return txt
                    }
                }
            }
            pos += fsize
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
